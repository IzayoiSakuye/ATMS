package org.atms.oj;

import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.LockSupport;
import java.util.regex.Pattern;

import jakarta.annotation.PreDestroy;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 调用公开 Codeforces API，统一跨实例限流、超时和安全错误映射。 */
@Component
class CodeforcesClient {
    private static final String ROOT = "https://codeforces.com/api/";
    private static final Duration MIN_INTERVAL = Duration.ofSeconds(2);
    private static final Pattern UNKNOWN_HANDLE = Pattern.compile(
            "(?:handles?|handle):\\s*(?:user with handle .+ not found|user not found)[.!]?",
            Pattern.CASE_INSENSITIVE);

    private final RestClient http;
    private final JsonMapper json;
    private final OjLocks locks;
    private final Semaphore local = new Semaphore(1, true);
    private final ExecutorService sender = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon(true).name("atms-codeforces-http").factory());

    /** 使用已有 HTTP 客户端工厂并限制上游连接和读取等待。 */
    CodeforcesClient(JsonMapper json, OjLocks locks) {
        var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(Duration.ofSeconds(4));
        requests.setReadTimeout(Duration.ofSeconds(8));
        this.http = RestClient.builder().requestFactory(requests).build();
        this.json = json;
        this.locks = locks;
    }

    /** 请求指定 API 方法，对瞬时故障最多再尝试一次。 */
    JsonNode result(String method, Map<String, ?> parameters) {
        return result(method, parameters, false);
    }

    /** 公开比赛榜单只允许传入 contestId。 */
    JsonNode contestStandings(String contestId) {
        return result("contest.standings", Map.of("contestId", contestId), true);
    }

    private JsonNode result(String method, Map<String, ?> parameters, boolean standings) {
        var builder = UriComponentsBuilder.fromUriString(ROOT + method);
        parameters.forEach((name, value) -> builder.queryParam(name, "{" + name + "}"));
        URI uri = builder.encode().buildAndExpand(parameters).toUri();

        try {
            return attempt(uri, standings);
        } catch (OjError.Failure error) {
            if (error.error != OjError.OJ_API_TIMEOUT && error.error != OjError.OJ_API_ERROR
                    && error.error != OjError.OJ_RATE_LIMITED) {
                throw error;
            }
            if (error.retryAfter != null && error.retryAfter > 5) {
                throw error;
            }
            pause(Duration.ofMillis(ThreadLocalRandom.current().nextLong(250, 751)));
            return attempt(uri, standings);
        }
    }

    /** 只在发送通道有容量时接收请求，HTTP 响应无需等待整个上游冷却。 */
    private JsonNode attempt(URI uri, boolean standings) {
        try {
            if (!local.tryAcquire(10, TimeUnit.SECONDS)) {
                throw OjError.OJ_RATE_LIMITED.failure();
            }
            var response = new CompletableFuture<JsonNode>();
            try {
                sender.execute(() -> send(uri, standings, response));
            } catch (RejectedExecutionException closed) {
                local.release();
                throw OjError.OJ_API_ERROR.failure();
            }
            return response.get(16, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw OjError.OJ_API_ERROR.failure();
        } catch (TimeoutException ex) {
            throw OjError.OJ_API_TIMEOUT.failure();
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof RuntimeException failure) {
                throw failure;
            }
            throw OjError.OJ_API_ERROR.failure();
        }
    }

    /** 在发送线程上持有 MySQL 命名锁，所有实例共用上游额度。 */
    private void send(URI uri, boolean standings, CompletableFuture<JsonNode> response) {
        try {
            locks.run("codeforces-http", 5, () -> {
                exchange(uri, standings, response);
                return null;
            }, () -> {
                response.completeExceptionally(OjError.OJ_RATE_LIMITED.failure());
                return null;
            });
        } catch (RuntimeException failure) {
            response.completeExceptionally(failure);
        } finally {
            local.release();
        }
    }

    /** 返回业务结果后仍维持全局请求间隔或上游指定的冷却。 */
    private void exchange(URI uri, boolean standings, CompletableFuture<JsonNode> result) {
        Duration cooldown = MIN_INTERVAL;
        try {
            JsonNode decoded = http.get().uri(uri).exchange((request, response) -> {
                int status = response.getStatusCode().value();
                Long retryAfter = retryAfter(response.getHeaders().getFirst("Retry-After"));
                if (status == 429 || status == 503 && retryAfter != null) {
                    throw new OjError.Failure(OjError.OJ_RATE_LIMITED, retryAfter);
                }
                if (status >= 500 || status < 200 || status >= 400) {
                    throw OjError.OJ_API_ERROR.failure();
                }
                JsonNode body = standings ? readStandings(response.getBody()) : json.readTree(response.getBody());
                return decode(status, body, retryAfter, standings);
            });
            result.complete(decoded);
        } catch (OjError.Failure ex) {
            if (ex.error == OjError.OJ_RATE_LIMITED) {
                cooldown = Duration.ofSeconds(ex.retryAfter == null ? 4 : Math.max(2, ex.retryAfter));
            }
            result.completeExceptionally(ex);
        } catch (ResourceAccessException ex) {
            result.completeExceptionally(ex.getMostSpecificCause() instanceof SocketTimeoutException
                    ? OjError.OJ_API_TIMEOUT.failure() : OjError.OJ_API_ERROR.failure());
        } catch (JacksonException ex) {
            Throwable cause = NestedExceptionUtils.getMostSpecificCause(ex);
            OjError error = cause instanceof SocketTimeoutException ? OjError.OJ_API_TIMEOUT
                    : cause instanceof IOException ? OjError.OJ_API_ERROR : OjError.OJ_INVALID_RESPONSE;
            result.completeExceptionally(error.failure());
        } finally {
            pause(cooldown);
        }
    }

    /** 流式跳过完整榜单的选手行，只保留比赛及题目元数据。 */
    private JsonNode readStandings(InputStream body) {
        var reader = json.reader().without(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        try (var parser = json.createParser(body)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw OjError.OJ_INVALID_RESPONSE.failure();
            }
            var response = json.createObjectNode();
            while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
                String field = parser.currentName();
                parser.nextToken();
                if ("status".equals(field) || "comment".equals(field)) {
                    response.set(field, reader.readTree(parser));
                } else if ("result".equals(field) && parser.currentToken() == JsonToken.START_OBJECT) {
                    var metadata = response.putObject(field);
                    while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
                        String property = parser.currentName();
                        parser.nextToken();
                        if ("contest".equals(property) || "problems".equals(property)) {
                            metadata.set(property, reader.readTree(parser));
                            if ("OK".equals(response.path("status").stringValue())
                                    && metadata.has("contest") && metadata.has("problems")) {
                                return response;
                            }
                        } else {
                            parser.skipChildren();
                        }
                    }
                } else {
                    parser.skipChildren();
                }
            }
            if (parser.currentToken() != JsonToken.END_OBJECT || parser.nextToken() != null) {
                throw OjError.OJ_INVALID_RESPONSE.failure();
            }
            return response;
        }
    }

    /** 区分上游明确拒绝、明确查无账号以及结构异常。 */
    private JsonNode decode(int status, JsonNode body, Long retryAfter, boolean standings) {
        if (body == null || !body.isObject()) {
            throw OjError.OJ_INVALID_RESPONSE.failure();
        }
        String state = body.path("status").stringValue();
        JsonNode result = body.path("result");
        if ("OK".equals(state) && status < 300 && (standings ? result.isObject() : result.isArray())) {
            return result;
        }
        if ("FAILED".equals(state)) {
            String reason = body.path("comment").stringValue();
            if (reason != null && reason.toLowerCase(Locale.ROOT).contains("call limit exceeded")) {
                throw new OjError.Failure(OjError.OJ_RATE_LIMITED, retryAfter);
            }
            if (reason != null && UNKNOWN_HANDLE.matcher(reason.strip()).matches()) {
                throw OjError.EXTERNAL_ACCOUNT_NOT_FOUND.failure();
            }
            if (reason != null) {
                throw OjError.OJ_API_ERROR.failure();
            }
        }
        throw OjError.OJ_INVALID_RESPONSE.failure();
    }

    /** 读取 Retry-After 的秒数或 HTTP 日期。 */
    private Long retryAfter(String value) {
        if (value == null) {
            return null;
        }
        try {
            if (value.matches("[0-9]{1,12}")) {
                return Long.parseLong(value);
            }
            return Math.max(0, Duration.between(Instant.now(),
                    ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()).toSeconds() + 1);
        } catch (java.time.DateTimeException ex) {
            return null;
        }
    }

    /** 用单调时钟等待冷却，分段避免极端 Retry-After 的纳秒转换溢出。 */
    private void pause(Duration delay) {
        boolean interrupted = false;
        while (!delay.isZero()) {
            Duration portion = delay.compareTo(Duration.ofHours(1)) > 0 ? Duration.ofHours(1) : delay;
            long remaining = portion.toNanos();
            long deadline = System.nanoTime() + remaining;
            while (remaining > 0) {
                LockSupport.parkNanos(remaining);
                interrupted |= Thread.interrupted();
                remaining = deadline - System.nanoTime();
            }
            delay = delay.minus(portion);
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** 应用关闭时停止接受新的上游请求。 */
    @PreDestroy
    void stop() {
        sender.shutdown();
    }
}
