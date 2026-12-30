package com.billhub.category;

import com.billhub.category.dto.LearnRuleRequest;
import com.billhub.category.dto.LearnRuleResponse;
import com.billhub.category.dto.RuleCreateRequest;
import com.billhub.category.dto.RuleDto;
import com.billhub.category.dto.RuleUpdateRequest;
import com.billhub.common.ApiException;
import com.billhub.domain.Category;
import com.billhub.domain.CategoryRule;
import com.billhub.domain.Transaction;
import com.billhub.repository.CategoryRepository;
import com.billhub.repository.CategoryRuleRepository;
import com.billhub.repository.TransactionRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 分类规则维护（按用户）：任何增删改都会触发该用户「未锁定交易」的重新分类，保证历史数据与新规则一致。
 */
@Service
public class RuleService {

    private static final Set<String> FIELDS = Set.of("any", "merchant", "product", "note", "status");
    private static final int DEFAULT_USER_PRIORITY = 10;

    private final CategoryRuleRepository ruleRepository;
    private final CategoryRepository categoryRepository;
    private final TransactionRepository transactionRepository;
    private final ClassificationService classificationService;

    public RuleService(CategoryRuleRepository ruleRepository,
                       CategoryRepository categoryRepository,
                       TransactionRepository transactionRepository,
                       ClassificationService classificationService) {
        this.ruleRepository = ruleRepository;
        this.categoryRepository = categoryRepository;
        this.transactionRepository = transactionRepository;
        this.classificationService = classificationService;
    }

    @Transactional(readOnly = true)
    public List<RuleDto> list(long userId) {
        Map<Long, Category> categories = categoriesById(userId);
        return ruleRepository.findAllByUserIdOrderByPriorityAscIdAsc(userId).stream()
                .map(rule -> toDto(rule, categories.get(rule.getCategoryId())))
                .toList();
    }

    @Transactional
    public RuleDto create(long userId, RuleCreateRequest req) {
        String keyword = requireKeyword(req.keyword());
        String field = normalizeField(req.field());
        Category category = requireCategory(userId, req.categoryId());
        if (ruleRepository.existsByUserIdAndKeywordIgnoreCaseAndFieldAndCategoryId(userId, keyword, field, category.getId())) {
            throw new ApiException(409, "RULE_EXISTS", "同样的规则已经存在（关键词 + 字段 + 分类相同）");
        }
        CategoryRule rule = new CategoryRule();
        rule.setUserId(userId);
        rule.setKeyword(keyword);
        rule.setField(field);
        rule.setCategoryId(category.getId());
        rule.setPriority(req.priority() == null ? DEFAULT_USER_PRIORITY : req.priority());
        rule.setOrigin("user");
        ruleRepository.saveAndFlush(rule);
        classificationService.reclassifyAllUnlocked(userId);
        return toDto(rule, category);
    }

    @Transactional
    public RuleDto update(long userId, long id, RuleUpdateRequest req) {
        CategoryRule rule = get(userId, id);
        if (req.keyword() != null) {
            rule.setKeyword(requireKeyword(req.keyword()));
        }
        if (req.field() != null) {
            rule.setField(normalizeField(req.field()));
        }
        if (req.categoryId() != null) {
            rule.setCategoryId(requireCategory(userId, req.categoryId()).getId());
        }
        if (req.priority() != null) {
            rule.setPriority(req.priority());
        }
        if (ruleRepository.existsByUserIdAndKeywordIgnoreCaseAndFieldAndCategoryIdAndIdNot(
                userId, rule.getKeyword(), rule.getField(), rule.getCategoryId(), id)) {
            throw new ApiException(409, "RULE_EXISTS", "同样的规则已经存在（关键词 + 字段 + 分类相同）");
        }
        ruleRepository.saveAndFlush(rule);
        classificationService.reclassifyAllUnlocked(userId);
        return toDto(rule, requireCategory(userId, rule.getCategoryId()));
    }

    @Transactional
    public void delete(long userId, long id) {
        CategoryRule rule = get(userId, id);
        ruleRepository.delete(rule);
        ruleRepository.flush();
        classificationService.reclassifyAllUnlocked(userId);
    }

    /**
     * 从一笔交易学成规则：关键词默认取商户名（商户为空则取商品名），分类默认取这笔交易当前分类，
     * priority 默认 10（高于种子规则的 100），随后对该用户全部未锁定交易重算。
     */
    @Transactional
    public LearnRuleResponse learn(long userId, long transactionId, LearnRuleRequest req) {
        Transaction tx = transactionRepository.findByIdAndUserId(transactionId, userId)
                .orElseThrow(() -> new ApiException(404, "TX_NOT_FOUND", "交易 " + transactionId + " 不存在"));
        if ("neutral".equals(tx.getDirection())) {
            throw new ApiException(422, "NEUTRAL_TRANSACTION", "不计收支的交易不参与分类，无需学成规则");
        }
        Long categoryId = req != null && req.categoryId() != null ? req.categoryId() : tx.getCategoryId();
        if (categoryId == null) {
            throw new ApiException(422, "CATEGORY_REQUIRED", "请先给这笔交易设置分类，再学成规则");
        }
        Category category = requireCategory(userId, categoryId);
        if (!category.getKind().equals(tx.getDirection())) {
            throw new ApiException(422, "CATEGORY_KIND_MISMATCH", "分类类型与交易收支方向不一致（支出只能选支出类分类，收入只能选收入类分类）");
        }

        String keyword = req == null ? null : req.keyword();
        String field = req == null ? null : req.field();
        if (keyword == null || keyword.isBlank()) {
            if (tx.getMerchant() != null && !tx.getMerchant().isBlank()) {
                keyword = tx.getMerchant();
                if (field == null) {
                    field = "merchant";
                }
            } else if (tx.getProduct() != null && !tx.getProduct().isBlank()) {
                keyword = tx.getProduct();
                if (field == null) {
                    field = "product";
                }
            }
        }
        if (keyword == null || keyword.isBlank()) {
            throw new ApiException(422, "KEYWORD_REQUIRED", "这笔交易没有可用的商户或商品名，请手动指定 keyword");
        }
        keyword = requireKeyword(keyword);
        field = normalizeField(field);
        if (ruleRepository.existsByUserIdAndKeywordIgnoreCaseAndFieldAndCategoryId(userId, keyword, field, category.getId())) {
            throw new ApiException(409, "RULE_EXISTS", "同样的规则已经存在（关键词 + 字段 + 分类相同）");
        }

        CategoryRule rule = new CategoryRule();
        rule.setUserId(userId);
        rule.setKeyword(keyword);
        rule.setField(field);
        rule.setCategoryId(category.getId());
        rule.setPriority(req != null && req.priority() != null ? req.priority() : DEFAULT_USER_PRIORITY);
        rule.setOrigin("user");
        ruleRepository.saveAndFlush(rule);
        int reclassified = classificationService.reclassifyAllUnlocked(userId);
        return new LearnRuleResponse(toDto(rule, category), reclassified);
    }

    private CategoryRule get(long userId, long id) {
        return ruleRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ApiException(404, "RULE_NOT_FOUND", "规则 " + id + " 不存在"));
    }

    private Category requireCategory(long userId, Long categoryId) {
        if (categoryId == null) {
            throw new ApiException(400, "INVALID_PARAM", "categoryId 不能为空");
        }
        return categoryRepository.findByIdAndUserId(categoryId, userId)
                .orElseThrow(() -> new ApiException(404, "CATEGORY_NOT_FOUND", "分类 " + categoryId + " 不存在"));
    }

    private Map<Long, Category> categoriesById(long userId) {
        return categoryRepository.findAllByUserId(userId).stream()
                .collect(Collectors.toMap(Category::getId, Function.identity()));
    }

    private static String requireKeyword(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiException(400, "INVALID_PARAM", "keyword 不能为空");
        }
        String keyword = raw.strip();
        return keyword.length() <= 64 ? keyword : keyword.substring(0, 64);
    }

    private static String normalizeField(String raw) {
        if (raw == null || raw.isBlank()) {
            return "any";
        }
        String field = raw.strip().toLowerCase();
        if (!FIELDS.contains(field)) {
            throw new ApiException(400, "INVALID_PARAM", "field 只能是 any / merchant / product / note / status");
        }
        return field;
    }

    private static RuleDto toDto(CategoryRule rule, Category category) {
        return new RuleDto(
                rule.getId(),
                rule.getKeyword(),
                rule.getField(),
                rule.getCategoryId(),
                category == null ? null : category.getName(),
                category == null ? null : category.getKind(),
                rule.getPriority(),
                rule.getOrigin());
    }
}
