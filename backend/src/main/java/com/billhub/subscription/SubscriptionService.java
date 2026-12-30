package com.billhub.subscription;

import com.billhub.common.ApiException;
import com.billhub.domain.Category;
import com.billhub.domain.Subscription;
import com.billhub.domain.Transaction;
import com.billhub.repository.CategoryRepository;
import com.billhub.repository.SubscriptionRepository;
import com.billhub.repository.TransactionRepository;
import com.billhub.subscription.dto.DetectResult;
import com.billhub.subscription.dto.SubscriptionDto;
import com.billhub.subscription.dto.SubscriptionListResponse;
import com.billhub.subscription.dto.SubscriptionPatchRequest;
import com.billhub.subscription.dto.SubscriptionSummary;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 订阅扣款识别（W3b，按用户）。
 *
 * <p>只看 direction=expense 且 kind=normal 的交易，按「商户（忽略大小写）+ 金额」分组；
 * 同一组至少 2 个不同扣款日，相邻间隔稳定落在某个周期区间才视为周期扣款：
 * <ul>
 *   <li>weekly：5~10 天；biweekly：11~19 天；monthly：25~36 天；quarterly：80~100 天；yearly：350~385 天</li>
 *   <li>置信度 = 间隔规律度 × 次数系数（2 次 0.55、3 次 0.75、4 次 0.85、5 次及以上 0.95），低于 0.35 不出候选</li>
 *   <li>状态：candidate（待确认）→ active（已确认）/ ignored（忽略）；已确认的订阅若超过「下次预计 + 宽限期」仍无扣款，自动置为 ended；
 *       已结束的订阅若又有新扣款，重新识别时恢复为 active</li>
 * </ul>
 * 检测可重复执行（幂等）：用户设置的状态不会被覆盖；不再满足周期条件的候选会被移除。
 */
@Service
public class SubscriptionService {

    private static final Set<String> STATUSES = Set.of("candidate", "active", "ignored", "ended");
    private static final double MIN_CONFIDENCE = 0.35;
    private static final int MERCHANT_MAX = 128;

    private static final Comparator<SubscriptionDto> ORDER = Comparator
            .comparingInt((SubscriptionDto s) -> statusWeight(s.status()))
            .thenComparing(SubscriptionDto::nextExpectedOn, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Comparator.comparingInt(SubscriptionDto::amountCents).reversed())
            .thenComparing(SubscriptionDto::id);

    private final TransactionRepository transactionRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final CategoryRepository categoryRepository;

    public SubscriptionService(TransactionRepository transactionRepository,
                               SubscriptionRepository subscriptionRepository,
                               CategoryRepository categoryRepository) {
        this.transactionRepository = transactionRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.categoryRepository = categoryRepository;
    }

    @Transactional(readOnly = true)
    public SubscriptionListResponse list(long userId, String status) {
        if (status != null && !status.isBlank() && !STATUSES.contains(status)) {
            throw new ApiException(400, "INVALID_PARAM", "status 只能是 candidate / active / ignored / ended");
        }
        Map<Long, String> categoryNames = categoryRepository.findAllByUserId(userId).stream()
                .collect(Collectors.toMap(Category::getId, Category::getName));
        List<Subscription> all = subscriptionRepository.findAllByUserIdOrderByIdAsc(userId);

        int active = 0;
        int candidate = 0;
        int ignored = 0;
        int ended = 0;
        double monthly = 0;
        for (Subscription sub : all) {
            switch (sub.getStatus()) {
                case "active" -> {
                    active++;
                    monthly += sub.getAmountCents() * monthlyFactor(sub.getCycle());
                }
                case "candidate" -> candidate++;
                case "ignored" -> ignored++;
                case "ended" -> ended++;
                default -> { }
            }
        }
        long monthlyCost = Math.round(monthly);
        SubscriptionSummary summary = new SubscriptionSummary(active, candidate, ignored, ended, monthlyCost, monthlyCost * 12);

        List<SubscriptionDto> items = all.stream()
                .filter(s -> status == null || status.isBlank() || status.equals(s.getStatus()))
                .map(s -> toDto(s, categoryNames))
                .sorted(ORDER)
                .toList();
        return new SubscriptionListResponse(items, summary);
    }

    @Transactional
    public SubscriptionDto patch(long userId, long id, SubscriptionPatchRequest req) {
        if (req == null || req.status() == null || !STATUSES.contains(req.status())) {
            throw new ApiException(400, "INVALID_PARAM", "status 只能是 candidate / active / ignored / ended");
        }
        Subscription sub = subscriptionRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ApiException(404, "SUBSCRIPTION_NOT_FOUND", "订阅 " + id + " 不存在"));
        sub.setStatus(req.status());
        subscriptionRepository.saveAndFlush(sub);
        Map<Long, String> categoryNames = categoryRepository.findAllByUserId(userId).stream()
                .collect(Collectors.toMap(Category::getId, Category::getName));
        return toDto(sub, categoryNames);
    }

    /**
     * 对某用户全量重新识别：从当前所有正常支出里推导周期扣款，并刷新该用户的 subscriptions。
     */
    @Transactional
    public DetectResult detect(long userId) {
        List<Transaction> expenses = transactionRepository
                .findByUserIdAndDirectionAndKindOrderByOccurredAtAscIdAsc(userId, "expense", "normal");
        List<Detection> detections = detectCandidates(expenses);
        LocalDate baseline = baselineDate(userId);

        List<Subscription> existing = subscriptionRepository.findAllByUserIdOrderByIdAsc(userId);
        Map<String, Subscription> existingByKey = new HashMap<>();
        for (Subscription s : existing) {
            existingByKey.put(groupKey(s.getMerchantKey(), s.getAmountCents()), s);
        }

        int created = 0;
        int updated = 0;
        int removed = 0;
        int ended = 0;
        Set<Long> touched = new HashSet<>();

        for (Detection d : detections) {
            Subscription sub = existingByKey.get(groupKey(d.merchantKey(), d.amountCents()));
            boolean isNew = sub == null;
            if (isNew) {
                sub = new Subscription();
                sub.setUserId(userId);
                sub.setMerchantKey(d.merchantKey());
                sub.setAmountCents(d.amountCents());
                sub.setStatus("candidate");
                created++;
            }
            boolean hadNewCharge = sub.getLastChargedOn() == null || d.lastChargedOn().isAfter(sub.getLastChargedOn());
            boolean changed = isNew
                    || !d.merchantKey().equals(sub.getMerchantKey())
                    || !d.cycle().equals(sub.getCycle())
                    || !d.firstChargedOn().equals(sub.getFirstChargedOn())
                    || !d.lastChargedOn().equals(sub.getLastChargedOn())
                    || !d.nextExpectedOn().equals(sub.getNextExpectedOn())
                    || d.chargeCount() != sub.getChargeCount()
                    || Double.compare(d.confidence(), sub.getConfidence()) != 0
                    || !Objects.equals(d.categoryId(), sub.getCategoryId());
            if (changed && !isNew) {
                updated++;
            }
            sub.setMerchantKey(d.merchantKey());
            sub.setCycle(d.cycle());
            sub.setFirstChargedOn(d.firstChargedOn());
            sub.setLastChargedOn(d.lastChargedOn());
            sub.setNextExpectedOn(d.nextExpectedOn());
            sub.setChargeCount(d.chargeCount());
            sub.setConfidence(d.confidence());
            sub.setCategoryId(d.categoryId());
            if ("ended".equals(sub.getStatus()) && hadNewCharge) {
                sub.setStatus("active");
            }
            sub = subscriptionRepository.save(sub);
            touched.add(sub.getId());
        }

        for (Subscription sub : existing) {
            if (!touched.contains(sub.getId()) && "candidate".equals(sub.getStatus())) {
                // 不再满足周期条件（例如交易被改成转账 / 退款），候选直接移除
                subscriptionRepository.delete(sub);
                removed++;
                continue;
            }
            // 已确认的订阅：超过「下次预计 + 宽限期」仍无扣款 → 自动结束（无论本次是否仍被识别）
            if ("active".equals(sub.getStatus()) && isStale(sub, baseline)) {
                sub.setStatus("ended");
                subscriptionRepository.save(sub);
                ended++;
            }
        }
        return new DetectResult(detections.size(), created, updated, removed, ended);
    }

    /** 从正常支出交易中推导周期扣款（纯计算，不落库）。 */
    static List<Detection> detectCandidates(List<Transaction> expenses) {
        Map<String, List<Transaction>> groups = new LinkedHashMap<>();
        for (Transaction tx : expenses) {
            if (tx.getAmountCents() <= 0) {
                continue;
            }
            String merchant = normalizeMerchant(tx.getMerchant());
            if (merchant.isEmpty()) {
                continue;
            }
            groups.computeIfAbsent(merchant + "|" + tx.getAmountCents(), k -> new ArrayList<>()).add(tx);
        }

        List<Detection> result = new ArrayList<>();
        for (List<Transaction> txs : groups.values()) {
            // 同一天多笔同商户同额只算一次扣款（取当天最后一笔）
            TreeMap<LocalDate, Transaction> byDate = new TreeMap<>();
            for (Transaction tx : txs) {
                byDate.put(tx.getOccurredAt().toLocalDate(), tx);
            }
            if (byDate.size() < 2) {
                continue;
            }
            List<LocalDate> dates = new ArrayList<>(byDate.keySet());
            List<Long> gaps = new ArrayList<>(dates.size() - 1);
            for (int i = 1; i < dates.size(); i++) {
                gaps.add(ChronoUnit.DAYS.between(dates.get(i - 1), dates.get(i)));
            }
            Cycle cycle = matchCycle(gaps);
            if (cycle == null) {
                continue;
            }
            double confidence = confidence(gaps, dates.size());
            if (confidence < MIN_CONFIDENCE) {
                continue;
            }
            Transaction latest = byDate.get(dates.get(dates.size() - 1));
            Long categoryId = null;
            for (int i = dates.size() - 1; i >= 0 && categoryId == null; i--) {
                categoryId = byDate.get(dates.get(i)).getCategoryId();
            }
            LocalDate last = dates.get(dates.size() - 1);
            String merchantKey = displayMerchant(latest.getMerchant());
            result.add(new Detection(
                    merchantKey,
                    latest.getAmountCents(),
                    cycle.code,
                    dates.get(0),
                    last,
                    cycle.next(last),
                    dates.size(),
                    confidence,
                    categoryId));
        }
        return result;
    }

    private static Cycle matchCycle(List<Long> gaps) {
        if (gaps.isEmpty()) {
            return null;
        }
        double median = median(gaps);
        for (Cycle cycle : Cycle.values()) {
            if (median >= cycle.minGap && median <= cycle.maxGap) {
                boolean allInRange = gaps.stream().allMatch(g -> g >= cycle.minGap && g <= cycle.maxGap);
                return allInRange ? cycle : null;
            }
        }
        return null;
    }

    private static double confidence(List<Long> gaps, int chargeCount) {
        double regularity = 1.0;
        if (gaps.size() > 1) {
            double median = median(gaps);
            double meanDeviation = gaps.stream().mapToDouble(g -> Math.abs(g - median)).average().orElse(0);
            regularity = Math.max(0.0, 1.0 - meanDeviation / median);
        }
        double countFactor = switch (Math.min(chargeCount, 5)) {
            case 2 -> 0.55;
            case 3 -> 0.75;
            case 4 -> 0.85;
            default -> 0.95;
        };
        return Math.round(regularity * countFactor * 100.0) / 100.0;
    }

    private static double median(List<Long> values) {
        List<Long> sorted = new ArrayList<>(values);
        sorted.sort(Long::compareTo);
        int n = sorted.size();
        return n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2.0;
    }

    private static boolean isStale(Subscription sub, LocalDate baseline) {
        LocalDate next = sub.getNextExpectedOn();
        if (next == null) {
            return false;
        }
        return baseline.isAfter(next.plusDays(graceDays(sub.getCycle())));
    }

    private LocalDate baselineDate(long userId) {
        LocalDateTime latest = transactionRepository.findMaxOccurredAt(userId);
        return latest == null ? LocalDate.now() : latest.toLocalDate();
    }

    private static String normalizeMerchant(String merchant) {
        if (merchant == null) {
            return "";
        }
        return merchant.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String displayMerchant(String merchant) {
        String m = merchant == null ? "" : merchant.strip().replaceAll("\\s+", " ");
        return m.length() <= MERCHANT_MAX ? m : m.substring(0, MERCHANT_MAX);
    }

    private static String groupKey(String merchantKey, int amountCents) {
        return normalizeMerchant(merchantKey) + "|" + amountCents;
    }

    private static int statusWeight(String status) {
        return switch (status) {
            case "active" -> 0;
            case "candidate" -> 1;
            case "ignored" -> 2;
            default -> 3;
        };
    }

    /** 折算到每月的系数：周付 ×52/12、双周 ×26/12、季付 ÷3、年付 ÷12、月付 ×1 */
    private static double monthlyFactor(String cycle) {
        return switch (cycle) {
            case "weekly" -> 52.0 / 12.0;
            case "biweekly" -> 26.0 / 12.0;
            case "quarterly" -> 1.0 / 3.0;
            case "yearly" -> 1.0 / 12.0;
            default -> 1.0;
        };
    }

    private static int graceDays(String cycle) {
        return switch (cycle) {
            case "weekly" -> 7;
            case "biweekly" -> 10;
            case "quarterly" -> 30;
            case "yearly" -> 60;
            default -> 14;
        };
    }

    private static SubscriptionDto toDto(Subscription s, Map<Long, String> categoryNames) {
        return new SubscriptionDto(
                s.getId(),
                s.getMerchantKey(),
                s.getAmountCents(),
                s.getCycle(),
                s.getFirstChargedOn(),
                s.getLastChargedOn(),
                s.getNextExpectedOn(),
                s.getChargeCount(),
                s.getConfidence(),
                s.getStatus(),
                s.getCategoryId(),
                s.getCategoryId() == null ? null : categoryNames.get(s.getCategoryId()));
    }

    /** 周期定义：相邻扣款间隔的允许区间 + 下次预计扣款日的推算方式。 */
    private enum Cycle {
        WEEKLY("weekly", 5, 10),
        BIWEEKLY("biweekly", 11, 19),
        MONTHLY("monthly", 25, 36),
        QUARTERLY("quarterly", 80, 100),
        YEARLY("yearly", 350, 385);

        private final String code;
        private final long minGap;
        private final long maxGap;

        Cycle(String code, long minGap, long maxGap) {
            this.code = code;
            this.minGap = minGap;
            this.maxGap = maxGap;
        }

        LocalDate next(LocalDate last) {
            return switch (this) {
                case WEEKLY -> last.plusDays(7);
                case BIWEEKLY -> last.plusDays(14);
                case MONTHLY -> last.plusMonths(1);
                case QUARTERLY -> last.plusMonths(3);
                case YEARLY -> last.plusYears(1);
            };
        }
    }

    record Detection(
            String merchantKey,
            int amountCents,
            String cycle,
            LocalDate firstChargedOn,
            LocalDate lastChargedOn,
            LocalDate nextExpectedOn,
            int chargeCount,
            double confidence,
            Long categoryId) {
    }
}
