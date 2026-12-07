package org.atms.auth;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;
import javax.crypto.spec.SecretKeySpec;

import org.atms.auth.AuthRepository.Account;
import org.atms.auth.AuthRepository.Role;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/** 签发并验证 HS256 Access Token。 */
@Component
final class AuthTokens {
    private static final String VERSION = "ver";
    private static final Pattern USER_ID = Pattern.compile("[1-9][0-9]{0,18}");

    private final NimbusJwtEncoder encoder;
    private final NimbusJwtDecoder decoder;
    private final String issuer;
    private final String audience;
    private final long ttlSeconds;

    /**
     * 校验环境配置并初始化 JWT 签发和验签组件。
     *
     * @param secret Base64 编码的 HS256 共享密钥，解码后至少 32 字节
     * @param issuer 签发时写入且验证时要求匹配的签发者
     * @param audience 签发时写入且验证时要求包含的受众
     * @param ttlSeconds Access Token 的有效秒数
     */
    AuthTokens(@Value("${atms.auth.jwt-secret-base64}") String secret,
               @Value("${atms.auth.jwt-issuer}") String issuer,
               @Value("${atms.auth.jwt-audience}") String audience,
               @Value("${atms.auth.jwt-ttl-seconds}") long ttlSeconds) {
        if (issuer.isBlank() || audience.isBlank() || ttlSeconds <= 0 || ttlSeconds > Integer.MAX_VALUE) {
            throw new IllegalStateException("Set a JWT issuer, audience and positive TTL in seconds");
        }
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(secret);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("ATMS_JWT_SECRET_BASE64 must be valid Base64");
        }
        if (keyBytes.length < 32) {
            throw new IllegalStateException("ATMS_JWT_SECRET_BASE64 must encode at least 32 bytes");
        }
        this.issuer = issuer;
        this.audience = audience;
        this.ttlSeconds = ttlSeconds;
        var key = new SecretKeySpec(keyBytes, "HmacSHA256");
        this.encoder = NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
        this.decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        this.decoder.setJwtValidator(this::validateClaims);
    }

    /**
     * 将账号主键和当前撤销版本分别写入 {@code sub} 和 {@code ver}。
     *
     * @param user 已通过凭据和启用状态检查的账号快照
     * @return 含 Bearer Token、过期时间和改密标记的登录结果
     */
    Login issue(Account user) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant expiresAt = now.plusSeconds(ttlSeconds);
        var profile = user.profile();
        var claims = JwtClaimsSet.builder().issuer(issuer).audience(List.of(audience)).subject(profile.id())
                .issuedAt(now).expiresAt(expiresAt).claim(VERSION, user.tokenVersion()).build();
        var header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
        String value = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new Login(profile.id(), profile.username(), profile.role(), value, "Bearer", ttlSeconds,
                expiresAt.atOffset(ZoneOffset.UTC), profile.mustChangePassword());
    }

    /**
     * 校验 HS256 签名及声明，账号状态和撤销版本由调用方查库确认。
     *
     * @param token 从请求提取的 Bearer Token 值
     * @return 从已验证声明提取的账号主键和撤销版本
     * @throws AuthError.Failure Token 过期时为 {@code TOKEN_EXPIRED}，
     *         其他签名或声明校验失败时为 {@code UNAUTHORIZED}
     */
    Identity read(String token) {
        try {
            Jwt jwt = decoder.decode(token);
            return new Identity(Long.parseLong(jwt.getSubject()), ((Number) jwt.getClaim(VERSION)).intValue());
        } catch (JwtValidationException ex) {
            boolean expired = ex.getErrors().stream()
                    .anyMatch(error -> AuthError.TOKEN_EXPIRED.name().equals(error.getErrorCode()));
            throw (expired ? AuthError.TOKEN_EXPIRED : AuthError.UNAUTHORIZED).failure();
        } catch (JwtException | NumberFormatException ex) {
            throw AuthError.UNAUTHORIZED.failure();
        }
    }

    /**
     * 校验签发者、受众、账号声明和时效。
     *
     * @param jwt 解码器完成验签后交给声明校验器的 JWT
     * @return 校验成功，或区分过期与其他声明校验失败的结果
     */
    private OAuth2TokenValidatorResult validateClaims(Jwt jwt) {
        var audiences = jwt.getAudience();
        var expires = jwt.getExpiresAt();
        String subject = jwt.getSubject();
        Object version = jwt.getClaim(VERSION);
        if (!issuer.equals(jwt.getClaimAsString("iss")) || audiences == null || !audiences.contains(audience)
                || expires == null || subject == null || !USER_ID.matcher(subject).matches()
                || !(version instanceof Integer || version instanceof Long)) {
            return OAuth2TokenValidatorResult.failure(new OAuth2Error(AuthError.UNAUTHORIZED.name()));
        }
        long tokenVersion = ((Number) version).longValue();
        Instant now = Instant.now();
        if (tokenVersion < 0 || tokenVersion > Integer.MAX_VALUE
                || (jwt.getNotBefore() != null && jwt.getNotBefore().isAfter(now))) {
            return OAuth2TokenValidatorResult.failure(new OAuth2Error(AuthError.UNAUTHORIZED.name()));
        }
        if (!expires.isAfter(now)) {
            return OAuth2TokenValidatorResult.failure(new OAuth2Error(AuthError.TOKEN_EXPIRED.name()));
        }
        return OAuth2TokenValidatorResult.success();
    }

    /**
     * 已通过 JWT 校验的身份声明。
     *
     * @param id {@code sub} 中的账号主键
     * @param version {@code ver} 中签发时的账号撤销版本
     */
    record Identity(long id, int version) {}

    /** 登录后交给客户端的身份、Token 及失效时间。 */
    record Login(String userId, String username, Role role, String accessToken, String tokenType,
                 long expiresIn, OffsetDateTime expiresAt, boolean mustChangePassword) {
        /**
         * 避免框架的诊断输出记录访问令牌。
         *
         * @return 诊断用的类型名
         */
        @Override
        public String toString() {
            return "Login";
        }
    }
}
