package com.billhub.transaction;

import com.billhub.auth.CurrentUser;
import com.billhub.category.RuleService;
import com.billhub.category.dto.LearnRuleRequest;
import com.billhub.category.dto.LearnRuleResponse;
import com.billhub.transaction.dto.TransactionDto;
import com.billhub.transaction.dto.TransactionPageDto;
import com.billhub.transaction.dto.TransactionPatchRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/transactions")
public class TransactionController {

    private final TransactionService transactionService;
    private final RuleService ruleService;

    public TransactionController(TransactionService transactionService, RuleService ruleService) {
        this.transactionService = transactionService;
        this.ruleService = ruleService;
    }

    @GetMapping
    public TransactionPageDto list(
            @RequestParam(required = false) String month,
            @RequestParam(required = false) Long accountId,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String direction,
            @RequestParam(required = false) String kind,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        return transactionService.list(CurrentUser.id(), month, accountId, categoryId, direction, kind, q, cursor, limit);
    }

    @PatchMapping("/{id}")
    public TransactionDto patch(@PathVariable long id, @RequestBody TransactionPatchRequest req) {
        return transactionService.patch(CurrentUser.id(), id, req);
    }

    @PostMapping("/{id}/learn-rule")
    public LearnRuleResponse learnRule(@PathVariable long id, @RequestBody(required = false) LearnRuleRequest req) {
        return ruleService.learn(CurrentUser.id(), id, req);
    }
}
