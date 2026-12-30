package com.billhub.auth;

import com.billhub.common.ApiException;
import com.billhub.config.BillHubProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 多用户鉴权：每个请求解析出当前用户（写入 CurrentUser）。
 *
 * <p>凭据来源：
 * <ol>
 *   <li>Authorization: Bearer &lt;token&gt;：等于 billhub.token 时视为内置 admin（脚本 / curl 兼容）；否则当作登录会话 token；</li>
 *   <li>Cookie billhub_session：浏览器登录后的会话 token。</li>
 * </ol>
 * 都没有或无效 → 401 UNAUTHORIZED。
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    private static final String PREFIX = "Bearer ";

    private final BillHubProperties properties;
    private final AuthService authService;

    public AuthInterceptor(BillHubProperties properties, AuthService authService) {
        this.properties = properties;
        this.authService = authService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Long userId = null;

        String bearer = extractBearer(request);
        if (bearer != null) {
            if (MessageDigest.isEqual(bearer.getBytes(StandardCharsets.UTF_8),
                    properties.token().getBytes(StandardCharsets.UTF_8))) {
                userId = authService.adminUserId();
            } else {
                userId = authService.resolveSession(bearer);
            }
        }
        if (userId == null) {
            String cookieToken = extractSessionCookie(request);
            if (cookieToken != null) {
                userId = authService.resolveSession(cookieToken);
            }
        }
        if (userId == null) {
            throw new ApiException(401, "UNAUTHORIZED", "未登录或登录已过期，请重新登录");
        }
        CurrentUser.set(userId);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        CurrentUser.clear();
    }

    private static String extractBearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith(PREFIX)) {
            return null;
        }
        String token = header.substring(PREFIX.length()).trim();
        return token.isEmpty() ? null : token;
    }

    private static String extractSessionCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (AuthController.SESSION_COOKIE.equals(cookie.getName())
                    && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
