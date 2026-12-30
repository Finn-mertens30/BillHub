package com.billhub.account;

import com.billhub.auth.CurrentUser;
import com.billhub.repository.AccountRepository;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/accounts")
public class AccountController {

    private final AccountRepository accountRepository;

    public AccountController(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @GetMapping
    public List<AccountDto> list() {
        return accountRepository.findAllByUserIdOrderByIdAsc(CurrentUser.id()).stream()
                .map(a -> new AccountDto(a.getId(), a.getName(), a.getType(), a.isArchived()))
                .toList();
    }
}
