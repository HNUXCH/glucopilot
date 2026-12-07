package com.glucopilot.common.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * JWT 签发与校验。
 *
 * <p>使用 HS256 对称签名；Token 中携带主体类型（typ）以隔离患者端与运营端两套凭证。</p>
 */
@Slf4j
@Component
public class JwtService {

    private static final String CLAIM_TYPE = "typ";
    private static final String CLAIM_NAME = "nam";
    private static final String CLAIM_ROLE = "rol";

    private final String secret;
    private final long patientTtlSeconds;
    private final long adminTtlSeconds;

    private SecretKey key;

    public JwtService(@Value("${app.jwt.secret}") String secret,
                      @Value("${app.jwt.patient-ttl-seconds}") long patientTtlSeconds,
                      @Value("${app.jwt.admin-ttl-seconds}") long adminTtlSeconds) {
        this.secret = secret;
        this.patientTtlSeconds = patientTtlSeconds;
        this.adminTtlSeconds = adminTtlSeconds;
    }

    @PostConstruct
    void init() {
        byte[] bytes;
        try {
            bytes = Decoders.BASE64.decode(secret);
            if (bytes.length < 32) {
                throw new IllegalArgumentException("key too short");
            }
        } catch (RuntimeException ex) {
            // 允许直接配置明文密钥，长度不足时补齐到 256 bit
            byte[] raw = secret.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            bytes = new byte[32];
            System.arraycopy(raw, 0, bytes, 0, Math.min(raw.length, 32));
        }
        this.key = Keys.hmacShaKeyFor(bytes);
    }

    public String issuePatient(long patientId, String nickname) {
        return build(patientId, PrincipalType.PATIENT, nickname, "PATIENT", patientTtlSeconds);
    }

    public String issueAdmin(long adminId, String username, String role) {
        return build(adminId, PrincipalType.ADMIN, username, role, adminTtlSeconds);
    }

    private String build(long id, PrincipalType type, String name, String role, long ttlSeconds) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(id))
                .claim(CLAIM_TYPE, type.name())
                .claim(CLAIM_NAME, name)
                .claim(CLAIM_ROLE, role)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(ttlSeconds)))
                .signWith(key)
                .compact();
    }

    /**
     * 解析并校验 Token。
     *
     * @return 校验失败返回 null（由过滤器决定是否放行为匿名）
     */
    public AuthPrincipal parse(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            PrincipalType type = PrincipalType.valueOf(claims.get(CLAIM_TYPE, String.class));
            Long id = Long.valueOf(claims.getSubject());
            return new AuthPrincipal(type, id, claims.get(CLAIM_NAME, String.class), claims.get(CLAIM_ROLE, String.class));
        } catch (JwtException | IllegalArgumentException ex) {
            log.debug("JWT 解析失败: {}", ex.getMessage());
            return null;
        }
    }

    public long ttlSeconds(PrincipalType type) {
        return type == PrincipalType.ADMIN ? adminTtlSeconds : patientTtlSeconds;
    }
}
