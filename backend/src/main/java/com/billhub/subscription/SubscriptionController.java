package com.billhub.subscription;

import com.billhub.auth.CurrentUser;
import com.billhub.subscription.dto.DetectResult;
import com.billhub.subscription.dto.SubscriptionDto;
import com.billhub.subscription.dto.SubscriptionListResponse;
import com.billhub.subscription.dto.SubscriptionPatchRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/subscriptions")
public class SubscriptionController {

    private final SubscriptionService subscriptionService;

    public SubscriptionController(SubscriptionService subscriptionService) {
        this.subscriptionService = subscriptionService;
    }

    /** 当前用户的订阅列表（可传 status 过滤）：每项含周期、上次/下次扣款日、置信度、状态；summary 为各状态数量与月均开销。 */
    @GetMapping
    public SubscriptionListResponse list(@RequestParam(required = false) String status) {
        return subscriptionService.list(CurrentUser.id(), status);
    }

    /** 重新检测当前用户的周期扣款（幂等：不覆盖用户设置的确认/忽略状态）。 */
    @PostMapping("/detect")
    public DetectResult detect() {
        return subscriptionService.detect(CurrentUser.id());
    }

    /** 修改订阅状态：active / ignored / ended / candidate。 */
    @PatchMapping("/{id}")
    public SubscriptionDto patch(@PathVariable long id, @RequestBody SubscriptionPatchRequest req) {
        return subscriptionService.patch(CurrentUser.id(), id, req);
    }
}
