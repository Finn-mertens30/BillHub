package com.billhub.repository;

import com.billhub.domain.CategoryRule;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRuleRepository extends JpaRepository<CategoryRule, Long> {

    /** 优先级数值越小越优先，同优先级按创建顺序（id 升序） */
    List<CategoryRule> findAllByUserIdOrderByPriorityAscIdAsc(long userId);

    Optional<CategoryRule> findByIdAndUserId(long id, long userId);

    boolean existsByCategoryId(Long categoryId);

    boolean existsByUserIdAndKeywordIgnoreCaseAndFieldAndCategoryId(long userId, String keyword, String field, Long categoryId);

    boolean existsByUserIdAndKeywordIgnoreCaseAndFieldAndCategoryIdAndIdNot(long userId, String keyword, String field, Long categoryId, Long id);
}
