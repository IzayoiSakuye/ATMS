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

    /** 校验环境配置并初始化 JWT 签发和验签组件。 */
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

    /** 使用当前账号版本签发 Token 并组装登录响应。 */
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

    /** 验签并校验声明后，只提取账号主键和撤销版本。 */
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

    /** 校验签发者、受众、账号声明和时效，区分已过期 Token。 */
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

    /** 已校验的用户主键及版本声明。 */
    record Identity(long id, int version) {}

    /** 登录后交给客户端的身份、Token 及失效时间。 */
    record Login(String userId, String username, Role role, String accessToken, String tokenType,
                 long expiresIn, OffsetDateTime expiresAt, boolean mustChangePassword) {
        /** 避免框架的诊断输出记录访问令牌。 */
        @Override
        public String toString() {
            return "Login";
        }
    }
}
