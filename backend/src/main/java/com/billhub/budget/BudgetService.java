package com.billhub.budget;

import com.billhub.budget.dto.BudgetItemDto;
import com.billhub.budget.dto.BudgetItemRequest;
import com.billhub.budget.dto.BudgetPutRequest;
import com.billhub.budget.dto.BudgetResponse;
import com.billhub.common.ApiException;
import com.billhub.domain.Budget;
import com.billhub.domain.Category;
import com.billhub.report.ReportService;
import com.billhub.report.dto.CategoryShare;
import com.billhub.report.dto.MonthlyReportResponse;
import com.billhub.repository.BudgetRepository;
import com.billhub.repository.CategoryRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 月度预算（W3b，按用户）：总预算 + 一级支出分类预算。
 *
 * <p>已用金额直接复用月度报表的净额口径：
 * <ul>
 *   <li>总预算已用 = 当月支出净额（毛额 − 退款冲减）；</li>
 *   <li>分类预算已用 = 该一级分类及其子分类的净支出（退款按原支出分类冲减）；</li>
 *   <li>percent = 已用 / 预算 × 100（两位小数，HALF_UP）；已用 &gt; 预算 即超限（over=true）。</li>
 * </ul>
 */
@Service
public class BudgetService {

    /** 单项预算上限：1000 万元（1_000_000_000 分），避免超出 int 范围 */
    private static final long MAX_AMOUNT_CENTS = 1_000_000_000L;

    private final BudgetRepository budgetRepository;
    private final CategoryRepository categoryRepository;
    private final ReportService reportService;

    public BudgetService(BudgetRepository budgetRepository,
                         CategoryRepository categoryRepository,
                         ReportService reportService) {
        this.budgetRepository = budgetRepository;
        this.categoryRepository = categoryRepository;
        this.reportService = reportService;
    }

    /** 某用户某月预算与执行情况；month 缺省时取该用户最新交易所在月（与报表一致）。 */
    @Transactional(readOnly = true)
    public BudgetResponse get(long userId, String month) {
        return build(userId, reportService.monthly(userId, month));
    }

    /** 整体替换某用户某月预算：先删该月全部预算，再写入本次提交的总预算与分类预算。 */
    @Transactional
    public BudgetResponse put(long userId, BudgetPutRequest req) {
        if (req == null) {
            throw new ApiException(400, "INVALID_PARAM", "请求体不能为空");
        }
        String month = parseMonth(req.month()).toString();
        Long totalAmount = req.totalAmountCents();
        if (totalAmount != null) {
            validateAmount(totalAmount, "总预算");
        }

        List<BudgetItemRequest> items = req.categories() == null ? List.of() : req.categories();
        Map<Long, Category> categories = categoryRepository.findAllByUserId(userId).stream()
                .collect(Collectors.toMap(Category::getId, Function.identity()));
        Set<Long> seen = new HashSet<>();
        List<Budget> toSave = new ArrayList<>(items.size() + 1);

        if (totalAmount != null) {
            toSave.add(newBudget(userId, null, month, totalAmount));
        }
        for (BudgetItemRequest item : items) {
            if (item == null || item.categoryId() == null) {
                throw new ApiException(400, "INVALID_PARAM", "分类预算缺少 categoryId");
            }
            if (!seen.add(item.categoryId())) {
                throw new ApiException(400, "INVALID_PARAM", "分类 " + item.categoryId() + " 的预算重复");
            }
            Category category = categories.get(item.categoryId());
            if (category == null) {
                throw new ApiException(404, "CATEGORY_NOT_FOUND", "分类 " + item.categoryId() + " 不存在");
            }
            if (!"expense".equals(category.getKind()) || category.getParentId() != null) {
                throw new ApiException(400, "BUDGET_CATEGORY_INVALID", "预算只能按一级支出分类设置");
            }
            if (item.amountCents() == null) {
                throw new ApiException(400, "INVALID_PARAM", "分类预算金额不能为空");
            }
            validateAmount(item.amountCents(), "分类预算");
            toSave.add(newBudget(userId, category.getId(), month, item.amountCents()));
        }

        List<Budget> existing = budgetRepository.findByUserIdAndBudgetMonthOrderByIdAsc(userId, month);
        budgetRepository.deleteAll(existing);
        budgetRepository.flush();
        budgetRepository.saveAll(toSave);
        budgetRepository.flush();

        return build(userId, reportService.monthly(userId, month));
    }

    private BudgetResponse build(long userId, MonthlyReportResponse report) {
        String month = report.month();
        Long totalBudget = null;
        Map<Long, Long> categoryBudgets = new LinkedHashMap<>();
        for (Budget b : budgetRepository.findByUserIdAndBudgetMonthOrderByIdAsc(userId, month)) {
            if (b.getCategoryId() == null) {
                totalBudget = (long) b.getAmountCents();
            } else {
                categoryBudgets.put(b.getCategoryId(), (long) b.getAmountCents());
            }
        }

        BudgetItemDto total = item(null, "总预算", totalBudget, report.summary().expenseNetCents());

        Map<Long, Long> spentByCategory = new HashMap<>();
        for (CategoryShare share : report.expenseCategories()) {
            if (share.categoryId() != null) {
                spentByCategory.put(share.categoryId(), share.amountCents());
            }
        }
        Map<Long, Category> categories = categoryRepository.findAllByUserId(userId).stream()
                .collect(Collectors.toMap(Category::getId, Function.identity()));
        List<BudgetItemDto> items = new ArrayList<>(categoryBudgets.size());
        for (Map.Entry<Long, Long> entry : categoryBudgets.entrySet()) {
            Category category = categories.get(entry.getKey());
            if (category == null) {
                continue;
            }
            long spent = spentByCategory.getOrDefault(entry.getKey(), 0L);
            items.add(item(category.getId(), category.getName(), entry.getValue(), spent));
        }
        // 使用率高的在前（超限项自然排到最前）
        items.sort(Comparator
                .comparing((BudgetItemDto i) -> i.percent() == null ? BigDecimal.ZERO : i.percent(), Comparator.reverseOrder())
                .thenComparing(BudgetItemDto::name));
        return new BudgetResponse(month, total, items);
    }

    private static BudgetItemDto item(Long categoryId, String name, Long budgetCents, long spentCents) {
        if (budgetCents == null) {
            return new BudgetItemDto(categoryId, name, null, spentCents, null, null, false);
        }
        long remaining = budgetCents - spentCents;
        BigDecimal percent = BigDecimal.valueOf(spentCents).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(budgetCents), 2, RoundingMode.HALF_UP);
        return new BudgetItemDto(categoryId, name, budgetCents, spentCents, remaining, percent, spentCents > budgetCents);
    }

    private static Budget newBudget(long userId, Long categoryId, String month, long amountCents) {
        Budget budget = new Budget();
        budget.setUserId(userId);
        budget.setCategoryId(categoryId);
        budget.setBudgetMonth(month);
        budget.setAmountCents(Math.toIntExact(amountCents));
        return budget;
    }

    private static void validateAmount(long amount, String label) {
        if (amount <= 0) {
            throw new ApiException(400, "INVALID_PARAM", label + "必须大于 0");
        }
        if (amount > MAX_AMOUNT_CENTS) {
            throw new ApiException(400, "INVALID_PARAM", label + "不能超过 1000 万元");
        }
    }

    private static YearMonth parseMonth(String month) {
        if (month == null || month.isBlank()) {
            throw new ApiException(400, "BAD_MONTH", "month 必填，格式 YYYY-MM");
        }
        try {
            return YearMonth.parse(month.strip());
        } catch (DateTimeParseException ex) {
            throw new ApiException(400, "BAD_MONTH", "month 需为 YYYY-MM");
        }
    }
}
