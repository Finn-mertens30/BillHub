package com.billhub.repository;

import com.billhub.domain.Account;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountRepository extends JpaRepository<Account, Long> {

    Optional<Account> findByUserIdAndName(long userId, String name);

    List<Account> findAllByUserIdOrderByIdAsc(long userId);

    Optional<Account> findByIdAndUserId(long id, long userId);
}
