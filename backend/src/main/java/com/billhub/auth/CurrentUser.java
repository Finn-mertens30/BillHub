package com.billhub.auth;

import com.billhub.common.ApiException;

/**
 * 当前请求的登录用户（由 AuthInterceptor 在 preHandle 设置、afterCompletion 清理）。
 */
public final class CurrentUser {

    private static final ThreadLocal<Long> HOLDER = new ThreadLocal<>();

    private CurrentUser() {
    }

    public static void set(long userId) {
        HOLDER.set(userId);
    }

    public static long id() {
        Long id = HOLDER.get();
        if (id == null) {
            throw new ApiException(401, "UNAUTHORIZED", "未登录或登录已过期");
        }
        return id;
    }

    public static Long idOrNull() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
