package com.billhub.repository;

import com.billhub.domain.Category;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRepository extends JpaRepository<Category, Long> {

    List<Category> findAllByUserIdOrderByKindAscSortAscIdAsc(long userId);

    List<Category> findAllByUserId(long userId);

    Optional<Category> findByIdAndUserId(long id, long userId);

    boolean existsByUserIdAndName(long userId, String name);

    boolean existsByParentId(Long parentId);

    long countByUserId(long userId);
}
