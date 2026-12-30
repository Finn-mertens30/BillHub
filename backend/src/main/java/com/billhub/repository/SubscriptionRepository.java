package com.billhub.repository;

import com.billhub.domain.Subscription;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SubscriptionRepository extends JpaRepository<Subscription, Long> {

    Optional<Subscription> findByUserIdAndMerchantKeyAndAmountCents(long userId, String merchantKey, int amountCents);

    List<Subscription> findAllByUserIdOrderByIdAsc(long userId);

    Optional<Subscription> findByIdAndUserId(long id, long userId);
}
