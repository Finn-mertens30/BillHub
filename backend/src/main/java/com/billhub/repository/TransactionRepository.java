package com.billhub.repository;

import com.billhub.domain.Transaction;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TransactionRepository extends JpaRepository<Transaction, Long>, JpaSpecificationExecutor<Transaction> {

    @Query("select t.dedupeHash from Transaction t where t.dedupeHash in :hashes")
    List<String> findHashesIn(@Param("hashes") Collection<String> hashes);

    /** 未被用户锁定的交易（规则重算的范围，按用户） */
    List<Transaction> findByUserIdAndCategoryLockedFalse(long userId);

    boolean existsByCategoryId(Long categoryId);

    long countByUserIdAndKind(long userId, String kind);

    Optional<Transaction> findByIdAndUserId(long id, long userId);

    /** 对账用：某用户的全部交易，按发生时间升序 */
    List<Transaction> findByUserIdOrderByOccurredAtAscIdAsc(long userId);

    /** 订阅识别用：某用户某方向 + 某口径的交易，按发生时间升序 */
    List<Transaction> findByUserIdAndDirectionAndKindOrderByOccurredAtAscIdAsc(long userId, String direction, String kind);

    /** 报表用：某用户落在 [start, end) 内的全部交易（含 neutral / transfer / refund，由服务层按口径过滤） */
    List<Transaction> findByUserIdAndOccurredAtGreaterThanEqualAndOccurredAtLessThan(
            long userId, LocalDateTime start, LocalDateTime end);

    /**
     * 报表用：某用户的原支出落在 [start, end) 内的退款冲减行。
     * 返回 [退款收入行, 原支出行] 二元组——退款按原支出的月份与分类冲减。
     */
    @Query("select r, o from Transaction r, Transaction o "
            + "where r.relatedTxId = o.id and r.direction = 'income' and r.kind = 'refund' "
            + "and r.userId = :userId and o.userId = :userId "
            + "and o.occurredAt >= :start and o.occurredAt < :end")
    List<Object[]> findRefundOffsetsByOriginalRange(@Param("userId") long userId,
                                                    @Param("start") LocalDateTime start,
                                                    @Param("end") LocalDateTime end);

    @Query("select max(t.occurredAt) from Transaction t where t.userId = :userId")
    LocalDateTime findMaxOccurredAt(@Param("userId") long userId);
}
