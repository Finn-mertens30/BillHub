package com.billhub.repository;

import com.billhub.domain.Budget;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BudgetRepository extends JpaRepository<Budget, Long> {

    List<Budget> findByUserIdAndBudgetMonthOrderByIdAsc(long userId, String budgetMonth);

    boolean existsByCategoryId(Long categoryId);
}
