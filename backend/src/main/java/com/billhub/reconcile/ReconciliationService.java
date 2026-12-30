package com.billhub.reconcile;

import com.billhub.domain.Transaction;
import com.billhub.repository.TransactionRepository;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * W2.5 口径对账（每次全量重算，结果幂等）：
 *
 * <ol>
 *   <li><b>全额退款</b>：支出且 statusRaw 含「已全额退款」→ kind=refund（净额即 0，不挂原交易）；</li>
 *   <li><b>退款入账挂接</b>：收入且 statusRaw 含「退款」→ 在同一账户、同一商户的原支出里找
 *       发生时间不晚于退款、且剩余可退金额足够的记录，优先最近的原支出；命中的退款入账
 *       kind=refund 并写 relatedTxId=原支出 id，原支出保持 normal，净额 = 支出 − 已挂退款；</li>
 *   <li><b>内部转账</b>：不同账户、方向相反、金额相等、时间差 ≤72 小时的未匹配收支两腿成对，
 *       共享 transferGroupId 且 kind=transfer，不进入支出/收入统计。</li>
 * </ol>
 *
 * 对账先清空所有未锁定行的自动标记（transfer/refund）再重新推导；kindLocked=true 的手动指定行不参与。
 */
@Service
public class ReconciliationService {

    static final Duration TRANSFER_WINDOW = Duration.ofHours(72);
    static final Duration REFUND_WINDOW = Duration.ofDays(180);

    private final TransactionRepository transactionRepository;

    public ReconciliationService(TransactionRepository transactionRepository) {
        this.transactionRepository = transactionRepository;
    }

    @Transactional
    public ReconcileResult reconcileAll(long userId) {
        List<Transaction> all = transactionRepository.findByUserIdOrderByOccurredAtAscIdAsc(userId);
        int resetRows = 0;
        for (Transaction tx : all) {
            if (isAutoReversible(tx)) {
                tx.setKind("normal");
                tx.setTransferGroupId(null);
                tx.setRelatedTxId(null);
                resetRows++;
            }
        }

        List<Transaction> pool = new ArrayList<>();
        for (Transaction tx : all) {
            if (!tx.isKindLocked() && !"neutral".equals(tx.getDirection())) {
                pool.add(tx);
            }
        }

        int fullRefunds = markFullyRefundedExpenses(pool);
        int linkedRefunds = linkRefundIncomes(pool);
        int[] transfers = pairInternalTransfers(pool);
        return new ReconcileResult(transfers[0], transfers[1], fullRefunds + linkedRefunds, resetRows);
    }

    private static boolean isAutoReversible(Transaction tx) {
        return !tx.isKindLocked() && ("transfer".equals(tx.getKind()) || "refund".equals(tx.getKind()));
    }

    private int markFullyRefundedExpenses(List<Transaction> pool) {
        int count = 0;
        for (Transaction tx : pool) {
            if ("expense".equals(tx.getDirection())
                    && "normal".equals(tx.getKind())
                    && statusContains(tx, "已全额退款")) {
                tx.setKind("refund");
                tx.setRelatedTxId(null);
                count++;
            }
        }
        return count;
    }

    private int linkRefundIncomes(List<Transaction> pool) {
        List<Transaction> refundIncomes = pool.stream()
                .filter(tx -> "income".equals(tx.getDirection()))
                .filter(tx -> "normal".equals(tx.getKind()))
                .filter(tx -> statusContains(tx, "退款"))
                .sorted(Comparator.comparing(Transaction::getOccurredAt).thenComparing(Transaction::getId))
                .toList();
        if (refundIncomes.isEmpty()) {
            return 0;
        }
        List<Transaction> originals = pool.stream()
                .filter(tx -> "expense".equals(tx.getDirection()) && "normal".equals(tx.getKind()))
                .sorted(Comparator.comparing(Transaction::getOccurredAt).thenComparing(Transaction::getId))
                .toList();

        Map<Long, Long> remaining = new HashMap<>();
        int linked = 0;
        for (Transaction refund : refundIncomes) {
            Transaction best = null;
            for (Transaction orig : originals) {
                if (!"normal".equals(orig.getKind())) {
                    continue;
                }
                if (!orig.getAccountId().equals(refund.getAccountId())) {
                    continue;
                }
                if (orig.getMerchant().isBlank() || !orig.getMerchant().equals(refund.getMerchant())) {
                    continue;
                }
                if (orig.getOccurredAt().isAfter(refund.getOccurredAt())) {
                    continue;
                }
                if (orig.getOccurredAt().isBefore(refund.getOccurredAt().minus(REFUND_WINDOW))) {
                    continue;
                }
                long left = remaining.getOrDefault(orig.getId(), (long) orig.getAmountCents());
                if (left < refund.getAmountCents()) {
                    continue;
                }
                if (best == null || betterOriginal(orig, best)) {
                    best = orig;
                }
            }
            if (best != null) {
                long left = remaining.getOrDefault(best.getId(), (long) best.getAmountCents());
                remaining.put(best.getId(), left - refund.getAmountCents());
                refund.setKind("refund");
                refund.setRelatedTxId(best.getId());
                linked++;
            }
        }
        return linked;
    }

    private static boolean betterOriginal(Transaction candidate, Transaction current) {
        // 更近（发生时间更晚）的原支出优先；同时间取金额更小（更贴合）的，再同则取 id 更小的
        int cmp = candidate.getOccurredAt().compareTo(current.getOccurredAt());
        if (cmp != 0) {
            return cmp > 0;
        }
        cmp = Integer.compare(candidate.getAmountCents(), current.getAmountCents());
        if (cmp != 0) {
            return cmp < 0;
        }
        return candidate.getId() < current.getId();
    }

    private int[] pairInternalTransfers(List<Transaction> pool) {
        List<Transaction> candidates = pool.stream()
                .filter(tx -> "normal".equals(tx.getKind()))
                .filter(tx -> "expense".equals(tx.getDirection()) || "income".equals(tx.getDirection()))
                .filter(tx -> !statusContains(tx, "退款"))
                .sorted(Comparator.comparing(Transaction::getOccurredAt).thenComparing(Transaction::getId))
                .toList();
        Set<Long> used = new HashSet<>();
        int groups = 0;
        int rows = 0;
        for (Transaction a : candidates) {
            if (used.contains(a.getId())) {
                continue;
            }
            Transaction partner = bestTransferPartner(a, candidates, used);
            if (partner == null) {
                continue;
            }
            String groupId = UUID.randomUUID().toString();
            a.setKind("transfer");
            a.setTransferGroupId(groupId);
            partner.setKind("transfer");
            partner.setTransferGroupId(groupId);
            used.add(a.getId());
            used.add(partner.getId());
            groups++;
            rows += 2;
        }
        return new int[]{groups, rows};
    }

    private static Transaction bestTransferPartner(Transaction a, List<Transaction> candidates, Set<Long> used) {
        Transaction best = null;
        long bestDiff = Long.MAX_VALUE;
        for (Transaction b : candidates) {
            if (b == a || used.contains(b.getId())) {
                continue;
            }
            if (b.getDirection().equals(a.getDirection())) {
                continue;
            }
            if (b.getAccountId().equals(a.getAccountId())) {
                continue;
            }
            if (b.getAmountCents() != a.getAmountCents()) {
                continue;
            }
            long diff = Math.abs(Duration.between(a.getOccurredAt(), b.getOccurredAt()).toSeconds());
            if (diff > TRANSFER_WINDOW.toSeconds()) {
                continue;
            }
            if (diff < bestDiff || (diff == bestDiff && b.getId() < best.getId())) {
                best = b;
                bestDiff = diff;
            }
        }
        return best;
    }

    private static boolean statusContains(Transaction tx, String keyword) {
        return tx.getStatusRaw() != null && tx.getStatusRaw().contains(keyword);
    }
}
