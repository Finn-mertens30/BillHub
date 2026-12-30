package com.billhub.repository;

import com.billhub.domain.UserSession;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserSessionRepository extends JpaRepository<UserSession, String> {

    void deleteByUserId(Long userId);
}
