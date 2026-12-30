package com.billhub.report;

import com.billhub.common.ApiException;
import com.billhub.domain.Category;
import com.billhub.domain.Transaction;
import com.billhub.report.dto.CategoryShare;
import com.billhub.report.dto.MonthSummary;
import com.billhub.report.dto.MonthlyReportResponse;
import com.billhub.report.dto.TrendPoint;
import com.billhub.report.dto.TrendResponse;
import com.billhub.repository.CategoryRepository;
import com.billhub.repository.TransactionRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 报表（W3，按用户）：月度汇总与分类占比、月度趋势。
 *
 * <p>统计口径（与 W2.5 对账一致）：
 * <ul>
 *   <li>支出毛额 = Σ(direction=expense 且 kind=normal)——已全额退款的支出是 kind=refund，天然不计入；</li>
 *   <li>退款冲减 = Σ(direction=income 且 kind=refund 且挂了原支出)，按<b>原支出</b>的月份与分类冲减；</li>
 *   <li>支出净额 = 支出毛额 − 退款冲减；收入 = Σ(direction=income 且 kind=normal)（退款入账不计收入）；</li>
 *   <li>结余 = 收入 − 支出净额；transfer / neutral 两端都不计入。</li>
 * </ul>
 */
@Service
public class ReportService {

    static final String UNCATEGORIZED = "未分类";

    private static final Comparator<CategoryShare> SHARE_ORDER = Comparator
            .comparingLong(CategoryShare::amountCents).reversed()
            .thenComparing(CategoryShare::name, Comparator.nullsLast(Comparator.naturalOrder()));

    private final TransactionRepository transactionRepository;
    private final CategoryRepository categoryRepository;

    public ReportService(TransactionRepository transactionRepository, CategoryRepository categoryRepository) {
        this.transactionRepository = transactionRepository;
        this.categoryRepository = categoryRepository;
    }

    @Transactional(readOnly = true)
    public MonthlyReportResponse monthly(long userId, String month) {
        YearMonth ym = (month == null || month.isBlank()) ? defaultEndMonth(userId) : parseMonth(month);
        LocalDateTime start = ym.atDay(1).atStartOfDay();
        LocalDateTime end = ym.plusMonths(1).atDay(1).atStartOfDay();

        long expenseGross = 0;
        long income = 0;
        Map<Long, Long> expenseByCategory = new HashMap<>();
        Map<Long, Long> incomeByCategory = new HashMap<>();

        for (Transaction tx : transactionRepository
                .findByUserIdAndOccurredAtGreaterThanEqualAndOccurredAtLessThan(userId, start, end)) {
            if (!"normal".equals(tx.getKind())) {
                continue;
            }
            if ("expense".equals(tx.getDirection())) {
                expenseGross += tx.getAmountCents();
                expenseByCategory.merge(tx.getCategoryId(), (long) tx.getAmountCents(), Long::sum);
            } else if ("income".equals(tx.getDirection())) {
                income += tx.getAmountCents();
                incomeByCategory.merge(tx.getCategoryId(), (long) tx.getAmountCents(), Long::sum);
            }
        }

        long refundOffset = 0;
        for (Object[] pair : transactionRepository.findRefundOffsetsByOriginalRange(userId, start, end)) {
            Transaction refund = (Transaction) pair[0];
            Transaction original = (Transaction) pair[1];
            refundOffset += refund.getAmountCents();
            expenseByCategory.merge(original.getCategoryId(), -(long) refund.getAmountCents(), Long::sum);
        }

        long expenseNet = expenseGross - refundOffset;
        long balance = income - expenseNet;

        Map<Long, Category> categories = categoryRepository.findAllByUserId(userId).stream()
                .collect(Collectors.toMap(Category::getId, Function.identity()));

        return new MonthlyReportResponse(
                ym.toString(),
                new MonthSummary(expenseGross, refundOffset, expenseNet, income, balance),
                buildShares(expenseByCategory, categories, expenseNet),
                buildShares(incomeByCategory, categories, income));
    }

    @Transactional(readOnly = true)
    public TrendResponse trend(long userId, Integer months, String endMonth) {
        int n = months == null ? 12 : months;
        if (n < 1 || n > 36) {
            throw new ApiException(400, "INVALID_PARAM", "months 需在 1~36 之间");
        }
        YearMonth end = (endMonth == null || endMonth.isBlank()) ? defaultEndMonth(userId) : parseMonth(endMonth);
        YearMonth startMonth = end.minusMonths(n - 1L);
        LocalDateTime from = startMonth.atDay(1).atStartOfDay();
        LocalDateTime to = end.plusMonths(1).atDay(1).atStartOfDay();

        Map<YearMonth, long[]> agg = new HashMap<>();
        for (int i = 0; i < n; i++) {
            agg.put(startMonth.plusMonths(i), new long[3]); // [0]=gross, [1]=refundOffset, [2]=income
        }
        for (Transaction tx : transactionRepository
                .findByUserIdAndOccurredAtGreaterThanEqualAndOccurredAtLessThan(userId, from, to)) {
            long[] slot = agg.get(YearMonth.from(tx.getOccurredAt()));
            if (slot == null || !"normal".equals(tx.getKind())) {
                continue;
            }
            if ("expense".equals(tx.getDirection())) {
                slot[0] += tx.getAmountCents();
            } else if ("income".equals(tx.getDirection())) {
                slot[2] += tx.getAmountCents();
            }
        }
        for (Object[] pair : transactionRepository.findRefundOffsetsByOriginalRange(userId, from, to)) {
            Transaction refund = (Transaction) pair[0];
            Transaction original = (Transaction) pair[1];
            long[] slot = agg.get(YearMonth.from(original.getOccurredAt()));
            if (slot != null) {
                slot[1] += refund.getAmountCents();
            }
        }

        List<TrendPoint> points = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            YearMonth ym = startMonth.plusMonths(i);
            long[] slot = agg.get(ym);
            long gross = slot[0];
            long offset = slot[1];
            long income = slot[2];
            long net = gross - offset;
            points.add(new TrendPoint(ym.toString(), gross, offset, net, income, income - net));
        }
        return new TrendResponse(points);
    }

    /**
     * 把「分类 id → 金额」聚合成两级占比：子分类并入所属一级分类，children 里保留子项；
     * categoryId 为 null 归入「未分类」桶。金额为 0 的项不展示。
     */
    private static List<CategoryShare> buildShares(Map<Long, Long> amounts, Map<Long, Category> categories, long total) {
        Map<Long, Bucket> buckets = new HashMap<>();
        for (Map.Entry<Long, Long> entry : amounts.entrySet()) {
            long amount = entry.getValue();
            if (amount == 0) {
                continue;
            }
            Long categoryId = entry.getKey();
            Category category = categoryId == null ? null : categories.get(categoryId);
            if (category == null) {
                Bucket bucket = buckets.computeIfAbsent(null, k -> new Bucket(null, UNCATEGORIZED));
                bucket.amount += amount;
                continue;
            }
            Category top = category;
            Category child = null;
            if (category.getParentId() != null) {
                Category parent = categories.get(category.getParentId());
                if (parent != null) {
                    top = parent;
                    child = category;
                }
            }
            final Category topCategory = top;
            Bucket bucket = buckets.computeIfAbsent(topCategory.getId(),
                    k -> new Bucket(topCategory.getId(), topCategory.getName()));
            bucket.amount += amount;
            if (child != null) {
                bucket.childAmounts.merge(child.getId(), amount, Long::sum);
                bucket.childNames.put(child.getId(), child.getName());
            }
        }

        List<CategoryShare> result = new ArrayList<>(buckets.size());
        for (Bucket bucket : buckets.values()) {
            List<CategoryShare> children = new ArrayList<>();
            for (Map.Entry<Long, Long> child : bucket.childAmounts.entrySet()) {
                long childAmount = child.getValue();
                if (childAmount != 0) {
                    children.add(new CategoryShare(child.getKey(), bucket.childNames.get(child.getKey()),
                            childAmount, percent(childAmount, total), List.of()));
                }
            }
            children.sort(SHARE_ORDER);
            result.add(new CategoryShare(bucket.categoryId, bucket.name, bucket.amount, percent(bucket.amount, total), children));
        }
        result.sort(SHARE_ORDER);
        return result;
    }

    private static BigDecimal percent(long amount, long total) {
        if (total <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(amount).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
    }

    private YearMonth defaultEndMonth(long userId) {
        LocalDateTime latest = transactionRepository.findMaxOccurredAt(userId);
        return latest == null ? YearMonth.now() : YearMonth.from(latest);
    }

    private static YearMonth parseMonth(String month) {
        try {
            return YearMonth.parse(month.strip());
        } catch (DateTimeParseException ex) {
            throw new ApiException(400, "BAD_MONTH", "month 需为 YYYY-MM");
        }
    }

    private static final class Bucket {
        private final Long categoryId;
        private final String name;
        private long amount;
        private final Map<Long, Long> childAmounts = new HashMap<>();
        private final Map<Long, String> childNames = new HashMap<>();

        private Bucket(Long categoryId, String name) {
            this.categoryId = categoryId;
            this.name = name;
        }
    }
}
