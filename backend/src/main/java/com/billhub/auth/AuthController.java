package com.billhub.auth;

import com.billhub.auth.dto.AuthResponse;
import com.billhub.auth.dto.ChangePasswordRequest;
import com.billhub.auth.dto.LoginRequest;
import com.billhub.auth.dto.MeResponse;
import com.billhub.auth.dto.RegisterRequest;
import com.billhub.config.BillHubProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证接口：注册 / 登录 / 登出 / 当前用户 / 修改密码。
 * 登录成功后同时设置 HttpOnly 会话 Cookie（billhub_session）并在响应体返回 token，方便前端与脚本使用。
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public static final String SESSION_COOKIE = "billhub_session";

    private final AuthService authService;
    private final BillHubProperties properties;

    public AuthController(AuthService authService, BillHubProperties properties) {
        this.authService = authService;
        this.properties = properties;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@RequestBody RegisterRequest req, HttpServletResponse response) {
        AuthResult result = authService.register(req);
        writeSessionCookie(response, result.token());
        return new AuthResponse(result.token(), result.user());
    }

    @PostMapping("/login")
    public AuthResponse login(@RequestBody LoginRequest req, HttpServletResponse response) {
        AuthResult result = authService.login(req);
        writeSessionCookie(response, result.token());
        return new AuthResponse(result.token(), result.user());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        authService.logout(extractToken(request));
        clearSessionCookie(response);
    }

    @GetMapping("/me")
    public MeResponse me() {
        return new MeResponse(authService.me(CurrentUser.id()));
    }

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@RequestBody ChangePasswordRequest req) {
        authService.changePassword(CurrentUser.id(), req);
    }

    private void writeSessionCookie(HttpServletResponse response, String token) {
        int maxAge = (int) Duration.ofDays(properties.sessionDays()).toSeconds();
        StringBuilder sb = new StringBuilder();
        sb.append(SESSION_COOKIE).append('=').append(token)
                .append("; Path=/; HttpOnly; SameSite=Lax; Max-Age=").append(maxAge);
        if (properties.cookieSecure()) {
            sb.append("; Secure");
        }
        response.addHeader("Set-Cookie", sb.toString());
    }

    private static void clearSessionCookie(HttpServletResponse response) {
        response.addHeader("Set-Cookie",
                SESSION_COOKIE + "=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0");
    }

    /** Cookie 优先，其次 Authorization: Bearer（登出时用来找到要删除的会话）。 */
    static String extractToken(HttpServletRequest request) {
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (SESSION_COOKIE.equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                    return cookie.getValue();
                }
            }
        }
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7).trim();
            return token.isEmpty() ? null : token;
        }
        return null;
    }
}
