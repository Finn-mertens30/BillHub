package com.billhub.auth;

import com.billhub.auth.dto.ChangePasswordRequest;
import com.billhub.auth.dto.LoginRequest;
import com.billhub.auth.dto.RegisterRequest;
import com.billhub.auth.dto.UserDto;
import com.billhub.category.SeedService;
import com.billhub.common.ApiException;
import com.billhub.config.BillHubProperties;
import com.billhub.domain.User;
import com.billhub.domain.UserSession;
import com.billhub.repository.UserRepository;
import com.billhub.repository.UserSessionRepository;
import java.time.LocalDateTime;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 用户注册 / 登录 / 会话校验 / 改密码。
 */
@Service
public class AuthService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[A-Za-z0-9_\\u4e00-\\u9fa5]{2,32}$");

    private final UserRepository userRepository;
    private final UserSessionRepository sessionRepository;
    private final PasswordEncoder passwordEncoder;
    private final SeedService seedService;
    private final SessionTokens tokens;
    private final BillHubProperties properties;

    public AuthService(UserRepository userRepository,
                       UserSessionRepository sessionRepository,
                       PasswordEncoder passwordEncoder,
                       SeedService seedService,
                       SessionTokens tokens,
                       BillHubProperties properties) {
        this.userRepository = userRepository;
        this.sessionRepository = sessionRepository;
        this.passwordEncoder = passwordEncoder;
        this.seedService = seedService;
        this.tokens = tokens;
        this.properties = properties;
    }

    /** 注册新用户：校验用户名 / 密码，建用户并灌入该用户自己的种子分类与规则，随即创建会话。 */
    @Transactional
    public AuthResult register(RegisterRequest req) {
        if (req == null) {
            throw new ApiException(400, "INVALID_PARAM", "请求体不能为空");
        }
        String username = normalizeUsername(req.username());
        String password = requirePassword(req.password());
        String displayName = req.displayName() == null || req.displayName().isBlank()
                ? username
                : cut(req.displayName().strip(), 64);
        if (userRepository.existsByUsernameIgnoreCase(username)) {
            throw new ApiException(409, "USERNAME_EXISTS", "用户名「" + username + "」已被占用");
        }
        User user = new User();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setDisplayName(displayName);
        user.setCreatedAt(LocalDateTime.now());
        try {
            user = userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            throw new ApiException(409, "USERNAME_EXISTS", "用户名「" + username + "」已被占用");
        }
        // 每个用户一份独立的账本：预置分类 + 种子规则
        seedService.seedForUser(user.getId());
        String token = createSession(user.getId());
        return new AuthResult(token, toDto(user));
    }

    @Transactional
    public AuthResult login(LoginRequest req) {
        if (req == null || req.username() == null || req.password() == null) {
            throw new ApiException(400, "INVALID_PARAM", "请输入用户名和密码");
        }
        String username = req.username().strip();
        User user = userRepository.findByUsernameIgnoreCase(username).orElse(null);
        if (user == null || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new ApiException(401, "BAD_CREDENTIALS", "用户名或密码不正确");
        }
        String token = createSession(user.getId());
        return new AuthResult(token, toDto(user));
    }

    @Transactional
    public void logout(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        String hash = tokens.hash(token);
        sessionRepository.findById(hash).ifPresent(sessionRepository::delete);
    }

    @Transactional(readOnly = true)
    public UserDto me(long userId) {
        return userRepository.findById(userId)
                .map(AuthService::toDto)
                .orElseThrow(() -> new ApiException(401, "UNAUTHORIZED", "用户不存在"));
    }

    @Transactional
    public void changePassword(long userId, ChangePasswordRequest req) {
        if (req == null || req.oldPassword() == null) {
            throw new ApiException(400, "INVALID_PARAM", "请输入当前密码");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(401, "UNAUTHORIZED", "用户不存在"));
        if (!passwordEncoder.matches(req.oldPassword(), user.getPasswordHash())) {
            throw new ApiException(400, "OLD_PASSWORD_INCORRECT", "当前密码不正确");
        }
        user.setPasswordHash(passwordEncoder.encode(requirePassword(req.newPassword())));
        userRepository.saveAndFlush(user);
    }

    /** 校验会话 token：返回用户 id；不存在或已过期返回 null（过期会话顺手删掉）。 */
    @Transactional
    public Long resolveSession(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String hash = tokens.hash(token);
        UserSession session = sessionRepository.findById(hash).orElse(null);
        if (session == null) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now();
        if (session.getExpiresAt().isBefore(now)) {
            sessionRepository.delete(session);
            return null;
        }
        session.setLastUsedAt(now);
        return session.getUserId();
    }

    /** 静态 BILLHUB_TOKEN 对应的内置 admin 用户（供脚本 / curl 使用）。 */
    @Transactional(readOnly = true)
    public Long adminUserId() {
        return userRepository.findByUsernameIgnoreCase("admin").map(User::getId).orElse(null);
    }

    private String createSession(long userId) {
        String token = tokens.newToken();
        LocalDateTime now = LocalDateTime.now();
        UserSession session = new UserSession();
        session.setTokenHash(tokens.hash(token));
        session.setUserId(userId);
        session.setCreatedAt(now);
        session.setExpiresAt(now.plusDays(properties.sessionDays()));
        session.setLastUsedAt(now);
        sessionRepository.saveAndFlush(session);
        return token;
    }

    private static UserDto toDto(User user) {
        return new UserDto(user.getId(), user.getUsername(), user.getDisplayName());
    }

    private static String normalizeUsername(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiException(400, "INVALID_PARAM", "用户名不能为空");
        }
        String username = raw.strip();
        if (!USERNAME_PATTERN.matcher(username).matches()) {
            throw new ApiException(400, "INVALID_PARAM", "用户名需为 2~32 位字母、数字、下划线或中文");
        }
        return username;
    }

    private static String requirePassword(String raw) {
        if (raw == null || raw.length() < 6) {
            throw new ApiException(400, "INVALID_PARAM", "密码至少 6 位");
        }
        if (raw.length() > 64) {
            throw new ApiException(400, "INVALID_PARAM", "密码不能超过 64 位");
        }
        return raw;
    }

    private static String cut(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
