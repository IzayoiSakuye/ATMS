package org.atms.auth;

import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/** 按客户端地址分别限制登录与注册请求。 */
final class AuthRateLimit extends OncePerRequestFilter {
    private static final long WINDOW_NANOS = Duration.ofMinutes(1).toNanos();
    private static final int MAX_CLIENTS = 10_000;
    private static final int LOGIN_LIMIT = 100;
    private static final int REGISTER_LIMIT = 100;

    private final RequestMatcher login;
    private final RequestMatcher register;
    private final JsonMapper json;
    private final Map<Client, Integer> attempts = new HashMap<>();
    private long windowStart = System.nanoTime();

    /** 复用安全配置的公开路由及 JSON 序列化器。 */
    AuthRateLimit(RequestMatcher login, RequestMatcher register, JsonMapper json) {
        this.login = login;
        this.register = register;
        this.json = json;
    }

    /** 在认证或读请求体前记录请求并及时拒绝超限访问。 */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean loginRequest = login.matches(request);
        if (loginRequest || register.matches(request)) {
            int limit = loginRequest ? LOGIN_LIMIT : REGISTER_LIMIT;
            long retryAfter = retryAfter(new Client(request.getRemoteAddr(), loginRequest), limit);
            if (retryAfter > 0) {
                response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
                AuthSecurity.writeError(response, json, AuthError.RATE_LIMITED);
                return;
            }
        }
        chain.doFilter(request, response);
    }

    /** 在线程共享的固定窗口内计数并限制地址表大小。 */
    private synchronized long retryAfter(Client client, int limit) {
        long now = System.nanoTime();
        long elapsed = now - windowStart;
        if (elapsed >= WINDOW_NANOS) {
            attempts.clear();
            windowStart = now;
            elapsed = 0;
        }
        int count = attempts.getOrDefault(client, 0);
        if (count >= limit || (count == 0 && attempts.size() >= MAX_CLIENTS)) {
            return Duration.ofNanos(WINDOW_NANOS - elapsed).toSeconds() + 1;
        }
        attempts.put(client, count + 1);
        return 0;
    }

    /** 分开同一客户端的登录和注册额度。 */
    private record Client(String address, boolean login) {}
}
