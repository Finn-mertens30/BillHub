package com.billhub.reconcile;

import com.billhub.auth.CurrentUser;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reconcile")
public class ReconcileController {

    private final ReconciliationService reconciliationService;

    public ReconcileController(ReconciliationService reconciliationService) {
        this.reconciliationService = reconciliationService;
    }

    /** 手动触发一次当前用户的全量对账（幂等），升级到 W2.5 后可用来给已有数据补跑。 */
    @PostMapping
    public ReconcileResult run() {
        return reconciliationService.reconcileAll(CurrentUser.id());
    }
}
