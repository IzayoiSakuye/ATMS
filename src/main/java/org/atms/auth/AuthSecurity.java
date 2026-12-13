package org.atms.auth;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.atms.auth.AuthRepository.Role;
import org.atms.auth.AuthService.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManagerResolver;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.LogicalType;

/** 配置无状态的 Bearer 认证及公开和临时密码入口。 */
@Configuration(proxyBeanMethods = false)
class AuthSecurity {
    private static final Logger LOG = LoggerFactory.getLogger(AuthSecurity.class);
    private static final PathPatternRequestMatcher.Builder PATHS = PathPatternRequestMatcher.withDefaults();
    private static final RequestMatcher LOGIN = PATHS.matcher(HttpMethod.POST, AuthController.LOGIN);
    private static final RequestMatcher REGISTER = PATHS.matcher(HttpMethod.POST, AuthController.REGISTER);
    private static final RequestMatcher ME = PATHS.matcher(HttpMethod.GET, AuthController.ME);
    private static final RequestMatcher PUBLIC = new OrRequestMatcher(LOGIN, REGISTER,
            PATHS.matcher(HttpMethod.GET, "/actuator/health"));
    private static final RequestMatcher TEMP_PASSWORD = new OrRequestMatcher(ME,
            PATHS.matcher(HttpMethod.PATCH, AuthController.PASSWORD),
            PATHS.matcher(HttpMethod.POST, AuthController.LOGOUT));

    /**
     * 启用 Bearer 鉴权，并在解析公开入口的请求体前限流。
     *
     * @param http 安全过滤器链的构建器
     * @param manager 为当前请求解析 Bearer 认证管理器
     * @param json 用于写出过滤器错误响应的序列化器
     * @return 包含公开入口、角色约束及认证规则的无状态过滤器链
     */
    @Bean
    SecurityFilterChain authFilterChain(HttpSecurity http, AuthenticationManagerResolver<HttpServletRequest> manager,
                                      JsonMapper json) {
        var bearerTokens = new DefaultBearerTokenResolver();
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(access -> access
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(PUBLIC).permitAll()
                        .requestMatchers(PATHS.matcher(HttpMethod.POST, AuthController.RESET_PASSWORD),
                                PATHS.matcher(HttpMethod.GET, MemberController.ROOT),
                                PATHS.matcher(HttpMethod.POST, MemberController.ROOT),
                                PATHS.matcher(HttpMethod.PATCH, MemberController.STATUS))
                        .hasAnyRole(Role.ADMIN.name(), Role.SUPER_ADMIN.name())
                        .requestMatchers(PATHS.matcher(HttpMethod.PATCH, MemberController.ROLE))
                        .hasRole(Role.SUPER_ADMIN.name())
                        .anyRequest().authenticated())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, failure) ->
                                writeError(response, json, AuthError.UNAUTHORIZED))
                        .accessDeniedHandler((request, response, failure) ->
                                writeError(response, json, AuthError.FORBIDDEN)))
                .oauth2ResourceServer(resource -> resource
                        .bearerTokenResolver(request -> PUBLIC.matches(request)
                                || request.getDispatcherType() == DispatcherType.ERROR
                                ? null : bearerTokens.resolve(request))
                        .authenticationManagerResolver(manager)
                        .authenticationEntryPoint((request, response, failure) ->
                                writeError(response, json, failure instanceof BearerFailure bearerFailure
                                        ? bearerFailure.error : AuthError.UNAUTHORIZED)))
                .addFilterBefore(new AuthRateLimit(LOGIN, REGISTER, json), BearerTokenAuthenticationFilter.class)
                .build();
    }

    /**
     * 要求字符串及整数请求字段使用对应的 JSON 类型。
     *
     * @return 拒绝指定隐式类型转换的 JSON 配置器
     */
    @Bean
    JsonMapperBuilderCustomizer authJsonTypes() {
        return builder -> builder
                .withCoercionConfig(LogicalType.Textual, config -> config
                        .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                        .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                        .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
                .withCoercionConfig(LogicalType.Integer, config ->
                        config.setCoercion(CoercionInputShape.String, CoercionAction.Fail));
    }

    /**
     * 按数据库中的当前角色授予权限，待改密账号仅可查本人、改密和退出。
     *
     * @param tokens 用于校验 Bearer Token 并提取身份声明的组件
     * @param auth 用于核对账号状态和版本并加载本人资料的服务
     * @return 按请求路径选择认证规则并将已认证 {@link Session} 用作主体的解析器
     */
    @Bean
    AuthenticationManagerResolver<HttpServletRequest> authManager(AuthTokens tokens, AuthService auth) {
        return request -> authentication -> {
            try {
                var identity = tokens.read(((BearerTokenAuthenticationToken) authentication).getToken());
                var profile = auth.authenticate(identity,
                        ME.matches(request) ? AuthError.USER_NOT_FOUND : AuthError.TOKEN_REVOKED);
                if (profile.mustChangePassword() && !TEMP_PASSWORD.matches(request)) {
                    throw AuthError.PASSWORD_CHANGE_REQUIRED.failure();
                }
                return UsernamePasswordAuthenticationToken.authenticated(new Session(identity, profile), null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + profile.role().name())));
            } catch (AuthError.Failure failure) {
                throw new BearerFailure(failure.error);
            } catch (DataAccessResourceFailureException | TransientDataAccessException ex) {
                throw new BearerFailure(AuthError.SERVICE_UNAVAILABLE);
            } catch (RuntimeException ex) {
                LOG.error("Bearer authentication failed with {}", ex.getClass().getSimpleName());
                throw new BearerFailure(AuthError.INTERNAL_ERROR);
            }
        };
    }

    /**
     * 在安全过滤器中写入公共错误响应，HTTP 401 附带 Bearer 质询头。
     *
     * @param response 当前请求的 HTTP 响应
     * @param json 用于写出公共错误信封的序列化器
     * @param error 决定状态码和响应内容的业务错误
     * @throws IOException 写入响应失败
     */
    static void writeError(HttpServletResponse response, JsonMapper json, AuthError error) throws IOException {
        response.setStatus(error.status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        if (error.status.value() == HttpServletResponse.SC_UNAUTHORIZED) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        json.writeValue(response.getOutputStream(), ApiResponse.error(error));
    }

    /** 通过 Spring Security 的认证错误处理传递业务状态。 */
    private static final class BearerFailure extends AuthenticationException {
        private final AuthError error;

        /**
         * 保存可向客户端公开的认证错误。
         *
         * @param error 由认证失败处理器用于生成响应的业务错误
         */
        private BearerFailure(AuthError error) {
            super(error.message);
            this.error = error;
        }
    }
}
