package com.billhub.category;

import com.billhub.auth.CurrentUser;
import com.billhub.category.dto.RuleCreateRequest;
import com.billhub.category.dto.RuleDto;
import com.billhub.category.dto.RuleUpdateRequest;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/rules")
public class RuleController {

    private final RuleService ruleService;

    public RuleController(RuleService ruleService) {
        this.ruleService = ruleService;
    }

    @GetMapping
    public List<RuleDto> list() {
        return ruleService.list(CurrentUser.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RuleDto create(@RequestBody RuleCreateRequest req) {
        return ruleService.create(CurrentUser.id(), req);
    }

    @PatchMapping("/{id}")
    public RuleDto update(@PathVariable long id, @RequestBody RuleUpdateRequest req) {
        return ruleService.update(CurrentUser.id(), id, req);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        ruleService.delete(CurrentUser.id(), id);
    }
}
