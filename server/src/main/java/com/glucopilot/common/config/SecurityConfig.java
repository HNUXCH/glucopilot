package com.glucopilot.common.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.security.JwtAuthFilter;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpMethod;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfigurationSource;

/**
 * 安全配置：无状态 JWT 鉴权 + 双域（患者端 / 运营端）权限隔离。
 *
 * <p>接口分区：</p>
 * <ul>
 *   <li>{@code /api/v1/auth/**} —— 公开</li>
 *   <li>{@code /api/v1/admin/**} —— 需要 ADMIN 域 Token</li>
 *   <li>{@code /internal/**} —— 服务间调用，由内部令牌拦截器校验，不走 JWT</li>
 *   <li>其余 {@code /api/v1/**} —— 需要 PATIENT 域 Token</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private static final String[] PUBLIC_PATHS = {
            "/api/v1/auth/**",
            "/api/v1/meta/**",
            "/actuator/health",
            "/actuator/info",
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/swagger-ui.html",
            "/h2-console/**",
            "/error"
    };

    private final JwtAuthFilter jwtAuthFilter;
    private final ObjectMapper objectMapper;
    private final CorsConfigurationSource corsConfigurationSource;

    public SecurityConfig(JwtAuthFilter jwtAuthFilter,
                          ObjectMapper objectMapper,
                          CorsConfigurationSource corsConfigurationSource) {
        this.jwtAuthFilter = jwtAuthFilter;
        this.objectMapper = objectMapper;
        this.corsConfigurationSource = corsConfigurationSource;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()))
                .authorizeHttpRequests(auth -> auth
                        // SSE 是异步请求，Servlet 容器在流结束时会对同一请求发起 ASYNC 派发，
                        // 该派发会重新经过 Security 过滤器链；此时 SecurityContext 已随
                        // 初始线程清理，若不放行就会被 AuthorizationFilter 判为 403，
                        // 进而导致「响应已提交却抛 AccessDeniedException」，客户端看到连接被掐断。
                        // 因此内部派发类型统一放行（它们不暴露给外部请求）。
                        .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR,
                                DispatcherType.FORWARD).permitAll()
                        .requestMatchers(PUBLIC_PATHS).permitAll()
                        .requestMatchers("/internal/**").permitAll()
                        // 图片读取匿名开放：<img> 标签带不了 Authorization 头，
                        // 安全性由「UUID 键不可枚举 + 只允许图片 + nosniff」保证（同对象存储的做法）。
                        // 写入（POST）仍要求登录，分别放行患者与管理员两种主体。
                        .requestMatchers(HttpMethod.GET, "/api/v1/files/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/files").hasAnyRole("PATIENT", "ADMIN")
                        // 指标端点暴露给运营端（Prometheus 抓取可走内网白名单）
                        .requestMatchers("/actuator/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/**").hasRole("PATIENT")
                        .anyRequest().authenticated())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((req, res, e) -> write(res, ErrorCode.UNAUTHORIZED))
                        .accessDeniedHandler((req, res, e) -> write(res, ErrorCode.FORBIDDEN)))
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    private void write(HttpServletResponse response, ErrorCode code) throws java.io.IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(ApiResponse.fail(code)));
    }
}
