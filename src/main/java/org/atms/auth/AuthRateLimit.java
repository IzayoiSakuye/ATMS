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

    /**
     * 复用安全配置的公开路由及 JSON 序列化器。
     *
     * @param login 登录路由匹配器
     * @param register 注册路由匹配器
     * @param json 用于写出超限响应的序列化器
     */
    AuthRateLimit(RequestMatcher login, RequestMatcher register, JsonMapper json) {
        this.login = login;
        this.register = register;
        this.json = json;
    }

    /**
     * 在认证或读取请求体前计数，超限时返回 HTTP 429 和 {@code Retry-After}。
     *
     * @param request 用于识别入口和服务端收到的客户端地址
     * @param response 用于写入超限响应
     * @param chain 放行请求时调用的后续过滤器链
     * @throws ServletException 后续过滤器链处理失败
     * @throws IOException 写入响应或执行后续过滤器时发生 I/O 错误
     */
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

    /**
     * 在进程内按固定窗口计数，额度用尽或计数表已满时拒绝请求。
     *
     * @param client 由客户端地址与登录或注册入口组成的计数键
     * @param limit 该入口每个窗口允许的请求数
     * @return 放行时为 0，拒绝时为窗口剩余的整秒数加 1
     */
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
