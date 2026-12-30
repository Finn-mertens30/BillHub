package com.billhub.budget;

import com.billhub.auth.CurrentUser;
import com.billhub.budget.dto.BudgetPutRequest;
import com.billhub.budget.dto.BudgetResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/budgets")
public class BudgetController {

    private final BudgetService budgetService;

    public BudgetController(BudgetService budgetService) {
        this.budgetService = budgetService;
    }

    /** 当前用户某月预算与执行情况（month 缺省取该用户最新交易所在月）。 */
    @GetMapping
    public BudgetResponse get(@RequestParam(required = false) String month) {
        return budgetService.get(CurrentUser.id(), month);
    }

    /** 整体替换某月预算：totalAmountCents 为 null 即取消总预算，categories 只传需要保留/设置的分类。 */
    @PutMapping
    public BudgetResponse put(@RequestBody BudgetPutRequest req) {
        return budgetService.put(CurrentUser.id(), req);
    }
}
