package com.billhub.category;

import com.billhub.domain.Category;
import com.billhub.domain.CategoryRule;
import com.billhub.repository.CategoryRepository;
import com.billhub.repository.CategoryRuleRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 为某个用户灌入一份预置分类（23 个，两级）与种子规则（128 条，priority=100）。
 * 新用户注册时、以及内置 admin 首次初始化时调用。
 */
@Service
public class SeedService {

    private static final int SEED_PRIORITY = 100;

    private final CategoryRepository categoryRepository;
    private final CategoryRuleRepository ruleRepository;

    public SeedService(CategoryRepository categoryRepository, CategoryRuleRepository ruleRepository) {
        this.categoryRepository = categoryRepository;
        this.ruleRepository = ruleRepository;
    }

    @Transactional
    public void seedForUser(long userId) {
        Map<String, Category> byName = new HashMap<>();
        for (SeedData.SeedCategory sc : SeedData.CATEGORIES) {
            if (sc.parent() == null) {
                byName.put(sc.name(), saveCategory(userId, sc.name(), sc.kind(), null, sc.sort()));
            }
        }
        for (SeedData.SeedCategory sc : SeedData.CATEGORIES) {
            if (sc.parent() != null) {
                Category parent = byName.get(sc.parent());
                if (parent == null) {
                    throw new IllegalStateException("种子分类的父级不存在: " + sc.parent());
                }
                byName.put(sc.name(), saveCategory(userId, sc.name(), sc.kind(), parent.getId(), sc.sort()));
            }
        }

        List<CategoryRule> rules = new ArrayList<>();
        for (SeedData.SeedRule sr : SeedData.RULES) {
            Category category = byName.get(sr.category());
            if (category == null) {
                throw new IllegalStateException("种子规则引用了不存在的分类: " + sr.category());
            }
            CategoryRule rule = new CategoryRule();
            rule.setUserId(userId);
            rule.setKeyword(sr.keyword());
            rule.setField("any");
            rule.setCategoryId(category.getId());
            rule.setPriority(SEED_PRIORITY);
            rule.setOrigin("seed");
            rules.add(rule);
        }
        ruleRepository.saveAll(rules);
    }

    private Category saveCategory(long userId, String name, String kind, Long parentId, int sort) {
        Category category = new Category();
        category.setUserId(userId);
        category.setName(name);
        category.setKind(kind);
        category.setParentId(parentId);
        category.setSort(sort);
        return categoryRepository.saveAndFlush(category);
    }
}
