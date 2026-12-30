package com.billhub.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import org.springframework.stereotype.Component;

/**
 * 会话 token 的生成与哈希（随机 32 字节 hex，库里只存 SHA-256 哈希）。
 */
@Component
public class SessionTokens {

    private static final SecureRandom RANDOM = new SecureRandom();

    /** 生成新的会话 token（明文，仅返回给调用方写 Cookie / 响应体）。 */
    public String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    /** token 的 SHA-256 十六进制哈希（与 user_sessions.token_hash 对应）。 */
    public String hash(String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
