package com.billhub.transaction;

import com.billhub.category.ClassificationService;
import com.billhub.category.CompiledRules;
import com.billhub.common.ApiException;
import com.billhub.domain.Category;
import com.billhub.domain.Transaction;
import com.billhub.reconcile.ReconciliationService;
import com.billhub.repository.CategoryRepository;
import com.billhub.repository.TransactionRepository;
import com.billhub.transaction.dto.TransactionDto;
import com.billhub.transaction.dto.TransactionPageDto;
import com.billhub.transaction.dto.TransactionPatchRequest;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionService {

    private static final Set<String> DIRECTIONS = Set.of("expense", "income", "neutral");
    private static final Set<String> KINDS = Set.of("normal", "transfer", "refund", "repay", "neutral");
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private final TransactionRepository transactionRepository;
    private final CategoryRepository categoryRepository;
    private final ClassificationService classificationService;
    private final ReconciliationService reconciliationService;

    public TransactionService(TransactionRepository transactionRepository,
                              CategoryRepository categoryRepository,
                              ClassificationService classificationService,
                              ReconciliationService reconciliationService) {
        this.transactionRepository = transactionRepository;
        this.categoryRepository = categoryRepository;
        this.classificationService = classificationService;
        this.reconciliationService = reconciliationService;
    }

    /**
     * 交易分页查询（只查当前用户）：按 occurred_at DESC, id DESC 排序，游标为上一页最后一条的 (occurredAt, id)。
     */
    @Transactional(readOnly = true)
    public TransactionPageDto list(long userId, String month, Long accountId, Long categoryId, String direction, String kind,
                                   String q, String cursor, int limit) {
        if (limit < 1 || limit > 200) {
            throw new ApiException(400, "INVALID_PARAM", "limit 需在 1~200 之间");
        }
        if (direction != null && !DIRECTIONS.contains(direction)) {
            throw new ApiException(400, "INVALID_PARAM", "direction 只能是 expense / income / neutral");
        }

        List<Specification<Transaction>> specs = new ArrayList<>();
        specs.add((root, query, cb) -> cb.equal(root.get("userId"), userId));
        if (month != null) {
            YearMonth ym;
            try {
                ym = YearMonth.parse(month);
            } catch (DateTimeParseException ex) {
                throw new ApiException(400, "BAD_MONTH", "month 需为 YYYY-MM");
            }
            LocalDateTime start = ym.atDay(1).atStartOfDay();
            LocalDateTime end = ym.plusMonths(1).atDay(1).atStartOfDay();
            specs.add((root, query, cb) -> cb.and(
                    cb.greaterThanOrEqualTo(root.get("occurredAt"), start),
                    cb.lessThan(root.get("occurredAt"), end)));
        }
        if (accountId != null) {
            specs.add((root, query, cb) -> cb.equal(root.get("accountId"), accountId));
        }
        if (categoryId != null) {
            specs.add((root, query, cb) -> cb.equal(root.get("categoryId"), categoryId));
        }
        if (direction != null) {
            specs.add((root, query, cb) -> cb.equal(root.get("direction"), direction));
        }
        if (kind != null && !kind.isBlank()) {
            specs.add((root, query, cb) -> cb.equal(root.get("kind"), kind));
        }
        if (q != null && !q.isBlank()) {
            String pattern = "%" + escapeLike(q.strip().toLowerCase()) + "%";
            specs.add((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("merchant")), pattern, '\\'),
                    cb.like(cb.lower(root.get("product")), pattern, '\\'),
                    cb.like(cb.lower(root.get("note")), pattern, '\\')));
        }
        if (cursor != null && !cursor.isBlank()) {
            Cursor decoded = decodeCursor(cursor);
            specs.add((root, query, cb) -> cb.or(
                    cb.lessThan(root.get("occurredAt"), decoded.occurredAt()),
                    cb.and(cb.equal(root.get("occurredAt"), decoded.occurredAt()),
                            cb.lessThan(root.get("id"), decoded.id()))));
        }

        Specification<Transaction> spec = Specification.allOf(specs);
        Sort sort = Sort.by(Sort.Order.desc("occurredAt"), Sort.Order.desc("id"));
        List<Transaction> rows = transactionRepository.findAll(spec, PageRequest.of(0, limit + 1, sort)).getContent();

        boolean hasMore = rows.size() > limit;
        List<Transaction> page = hasMore ? rows.subList(0, limit) : rows;
        String nextCursor = hasMore ? encodeCursor(page.get(page.size() - 1)) : null;
        Map<Long, String> categoryNames = categoryNames(userId);
        List<TransactionDto> items = page.stream().map(tx -> toDto(tx, categoryNames)).toList();
        return new TransactionPageDto(items, nextCursor, limit);
    }

    /**
     * 修改当前用户的单笔交易：改分类（自动锁定）、改备注、改 kind；categoryLocked=false 时解锁并按规则重算。
     * 交易不存在或属于其他用户时返回 404。
     */
    @Transactional
    public TransactionDto patch(long userId, long id, TransactionPatchRequest req) {
        Transaction tx = transactionRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ApiException(404, "TX_NOT_FOUND", "交易 " + id + " 不存在"));

        if (req.hasNote()) {
            String note = req.note() == null ? "" : req.note().strip();
            tx.setNote(note.length() <= 1000 ? note : note.substring(0, 1000));
        }
        if (req.hasKind()) {
            if (req.kind() == null || !KINDS.contains(req.kind())) {
                throw new ApiException(400, "INVALID_PARAM", "kind 只能是 normal / transfer / refund / repay / neutral");
            }
            tx.setKind(req.kind());
            tx.setKindLocked(true);
            tx.setTransferGroupId(null);
            tx.setRelatedTxId(null);
            // 该用户其余未锁定交易重新对账（例如原配对腿会被拆开）
            reconciliationService.reconcileAll(userId);
        }
        if (req.hasCategoryId()) {
            Long categoryId = req.categoryId();
            if (categoryId != null) {
                Category category = categoryRepository.findByIdAndUserId(categoryId, userId)
                        .orElseThrow(() -> new ApiException(404, "CATEGORY_NOT_FOUND", "分类 " + categoryId + " 不存在"));
                if (!category.getKind().equals(tx.getDirection())) {
                    throw new ApiException(422, "CATEGORY_KIND_MISMATCH", "分类类型与交易收支方向不一致（支出只能选支出类分类，收入只能选收入类分类）");
                }
            }
            tx.setCategoryId(categoryId);
            tx.setCategoryLocked(true);
        }
        if (req.hasCategoryLocked()) {
            if (req.categoryLocked() == null || !req.categoryLocked()) {
                tx.setCategoryLocked(false);
                CompiledRules rules = classificationService.loadCompiled(userId);
                tx.setCategoryId(rules.match(tx.getDirection(), tx.getMerchant(), tx.getProduct(), tx.getNote(), tx.getStatusRaw()));
            } else {
                tx.setCategoryLocked(true);
            }
        }
        if (req.hasKindLocked()) {
            if (req.kindLocked() == null || !req.kindLocked()) {
                tx.setKindLocked(false);
                reconciliationService.reconcileAll(userId);
            } else {
                tx.setKindLocked(true);
            }
        }
        transactionRepository.saveAndFlush(tx);
        return toDto(tx, categoryNames(userId));
    }

    private Map<Long, String> categoryNames(long userId) {
        return categoryRepository.findAllByUserId(userId).stream()
                .collect(Collectors.toMap(Category::getId, Category::getName));
    }

    private static TransactionDto toDto(Transaction tx, Map<Long, String> categoryNames) {
        return new TransactionDto(
                tx.getId(),
                tx.getBatchId(),
                tx.getAccountId(),
                tx.getExternalId(),
                tx.getOccurredAt(),
                tx.getDirection(),
                tx.getAmountCents(),
                tx.getMerchant(),
                tx.getProduct(),
                tx.getPayMethod(),
                tx.getStatusRaw(),
                tx.getNote(),
                tx.getCategoryId(),
                tx.getKind(),
                tx.getTransferGroupId(),
                tx.getRelatedTxId(),
                tx.isKindLocked(),
                tx.getCategoryId() == null ? null : categoryNames.get(tx.getCategoryId()),
                tx.isCategoryLocked());
    }

    private static String encodeCursor(Transaction tx) {
        String raw = tx.getOccurredAt().format(ISO) + "|" + tx.getId();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static Cursor decodeCursor(String cursor) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            int sep = raw.lastIndexOf('|');
            if (sep < 0) {
                throw new IllegalArgumentException("missing separator");
            }
            LocalDateTime occurredAt = LocalDateTime.parse(raw.substring(0, sep), ISO);
            long id = Long.parseLong(raw.substring(sep + 1));
            return new Cursor(occurredAt, id);
        } catch (RuntimeException ex) {
            throw new ApiException(422, "BAD_CURSOR", "分页游标无效");
        }
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private record Cursor(LocalDateTime occurredAt, long id) {
    }
}
