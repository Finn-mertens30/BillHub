package com.billhub.category;

import com.billhub.category.dto.CategoryCreateRequest;
import com.billhub.category.dto.CategoryDto;
import com.billhub.category.dto.CategoryUpdateRequest;
import com.billhub.common.ApiException;
import com.billhub.domain.Category;
import com.billhub.repository.BudgetRepository;
import com.billhub.repository.CategoryRepository;
import com.billhub.repository.CategoryRuleRepository;
import com.billhub.repository.TransactionRepository;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 分类维护（按用户）：每个用户一套独立的分类，名称在用户内唯一。
 */
@Service
public class CategoryService {

    private static final Set<String> KINDS = Set.of("expense", "income");

    private final CategoryRepository categoryRepository;
    private final CategoryRuleRepository ruleRepository;
    private final TransactionRepository transactionRepository;
    private final BudgetRepository budgetRepository;

    public CategoryService(CategoryRepository categoryRepository,
                           CategoryRuleRepository ruleRepository,
                           TransactionRepository transactionRepository,
                           BudgetRepository budgetRepository) {
        this.categoryRepository = categoryRepository;
        this.ruleRepository = ruleRepository;
        this.transactionRepository = transactionRepository;
        this.budgetRepository = budgetRepository;
    }

    @Transactional(readOnly = true)
    public List<CategoryDto> list(long userId) {
        return categoryRepository.findAllByUserIdOrderByKindAscSortAscIdAsc(userId).stream()
                .map(CategoryService::toDto)
                .toList();
    }

    @Transactional
    public CategoryDto create(long userId, CategoryCreateRequest req) {
        String name = requireName(req.name());
        String kind = req.kind() == null ? "expense" : req.kind();
        if (!KINDS.contains(kind)) {
            throw new ApiException(400, "INVALID_PARAM", "kind 只能是 expense / income");
        }
        if (categoryRepository.existsByUserIdAndName(userId, name)) {
            throw new ApiException(409, "CATEGORY_EXISTS", "分类「" + name + "」已存在");
        }
        Long parentId = null;
        if (req.parentId() != null) {
            Category parent = get(userId, req.parentId());
            if (!parent.getKind().equals(kind)) {
                throw new ApiException(400, "PARENT_INVALID", "子分类的 kind 必须与父分类一致");
            }
            if (parent.getParentId() != null) {
                throw new ApiException(400, "PARENT_INVALID", "最多支持两级分类");
            }
            parentId = parent.getId();
        }
        Category category = new Category();
        category.setUserId(userId);
        category.setName(name);
        category.setKind(kind);
        category.setParentId(parentId);
        category.setSort(req.sort() == null ? 0 : req.sort());
        return toDto(categoryRepository.saveAndFlush(category));
    }

    @Transactional
    public CategoryDto update(long userId, long id, CategoryUpdateRequest req) {
        Category category = get(userId, id);
        if (req.name() != null) {
            String name = requireName(req.name());
            if (!name.equals(category.getName()) && categoryRepository.existsByUserIdAndName(userId, name)) {
                throw new ApiException(409, "CATEGORY_EXISTS", "分类「" + name + "」已存在");
            }
            category.setName(name);
        }
        if (req.sort() != null) {
            category.setSort(req.sort());
        }
        if (req.parentId() != null) {
            if (req.parentId().equals(id)) {
                throw new ApiException(400, "PARENT_INVALID", "父分类不能是自己");
            }
            Category parent = get(userId, req.parentId());
            if (!parent.getKind().equals(category.getKind())) {
                throw new ApiException(400, "PARENT_INVALID", "子分类的 kind 必须与父分类一致");
            }
            if (parent.getParentId() != null) {
                throw new ApiException(400, "PARENT_INVALID", "最多支持两级分类");
            }
            if (categoryRepository.existsByParentId(id)) {
                throw new ApiException(400, "PARENT_INVALID", "该分类下还有子分类，不能再挂到其他分类下");
            }
            category.setParentId(parent.getId());
        }
        return toDto(category);
    }

    @Transactional
    public void delete(long userId, long id) {
        Category category = get(userId, id);
        if (categoryRepository.existsByParentId(id)) {
            throw new ApiException(409, "CATEGORY_HAS_CHILDREN", "该分类下还有子分类，请先删除或调整子分类");
        }
        if (ruleRepository.existsByCategoryId(id) || transactionRepository.existsByCategoryId(id)) {
            throw new ApiException(409, "CATEGORY_IN_USE", "该分类仍被规则或交易使用，无法删除");
        }
        if (budgetRepository.existsByCategoryId(id)) {
            throw new ApiException(409, "CATEGORY_IN_USE", "该分类仍被月度预算使用，请先在预算页移除后再删除");
        }
        categoryRepository.delete(category);
    }

    /** 分类不存在或不属于当前用户 → 404。 */
    private Category get(long userId, long id) {
        return categoryRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ApiException(404, "CATEGORY_NOT_FOUND", "分类 " + id + " 不存在"));
    }

    private static String requireName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiException(400, "INVALID_PARAM", "分类名称不能为空");
        }
        String name = raw.strip();
        if (name.length() > 64) {
            throw new ApiException(400, "INVALID_PARAM", "分类名称不能超过 64 个字符");
        }
        return name;
    }

    static CategoryDto toDto(Category c) {
        return new CategoryDto(c.getId(), c.getName(), c.getKind(), c.getParentId(), c.getSort());
    }
}
