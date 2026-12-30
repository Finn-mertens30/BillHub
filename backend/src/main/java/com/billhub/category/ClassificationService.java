package com.billhub.category;

import com.billhub.domain.Category;
import com.billhub.domain.CategoryRule;
import com.billhub.domain.Transaction;
import com.billhub.repository.CategoryRepository;
import com.billhub.repository.CategoryRuleRepository;
import com.billhub.repository.TransactionRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 规则引擎的加载与重算（按用户）。
 */
@Service
public class ClassificationService {

    private final CategoryRuleRepository ruleRepository;
    private final CategoryRepository categoryRepository;
    private final TransactionRepository transactionRepository;

    public ClassificationService(CategoryRuleRepository ruleRepository,
                                 CategoryRepository categoryRepository,
                                 TransactionRepository transactionRepository) {
        this.ruleRepository = ruleRepository;
        this.categoryRepository = categoryRepository;
        this.transactionRepository = transactionRepository;
    }

    /** 加载某用户的全部规则并编译（按 priority 升序、id 升序）。 */
    @Transactional(readOnly = true)
    public CompiledRules loadCompiled(long userId) {
        Map<Long, Category> categories = categoryRepository.findAllByUserId(userId).stream()
                .collect(Collectors.toMap(Category::getId, Function.identity()));
        List<CompiledRules.Rule> compiled = new ArrayList<>();
        for (CategoryRule rule : ruleRepository.findAllByUserIdOrderByPriorityAscIdAsc(userId)) {
            Category category = categories.get(rule.getCategoryId());
            if (category == null) {
                continue;
            }
            compiled.add(new CompiledRules.Rule(
                    rule.getId(),
                    rule.getKeyword().toLowerCase(java.util.Locale.ROOT),
                    rule.getField(),
                    category.getId(),
                    category.getKind(),
                    rule.getPriority()));
        }
        return new CompiledRules(compiled);
    }

    /**
     * 对该用户全部「未锁定」交易按当前规则重算分类（包括从有分类变成无分类）。
     *
     * @return 分类发生变化的交易数量
     */
    @Transactional
    public int reclassifyAllUnlocked(long userId) {
        CompiledRules rules = loadCompiled(userId);
        List<Transaction> unlocked = transactionRepository.findByUserIdAndCategoryLockedFalse(userId);
        int changed = 0;
        for (Transaction tx : unlocked) {
            Long expected = rules.match(tx.getDirection(), tx.getMerchant(), tx.getProduct(), tx.getNote(), tx.getStatusRaw());
            if (!Objects.equals(expected, tx.getCategoryId())) {
                tx.setCategoryId(expected);
                changed++;
            }
        }
        return changed;
    }
}
