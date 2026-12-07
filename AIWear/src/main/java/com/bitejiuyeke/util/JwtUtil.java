package com.bitejiuyeke.util;

import com.bitejiuyeke.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

// jwt 工具类
@Slf4j
@Component
public class JwtUtil {

    // 请求头中 Bearer 前缀（含空格），长度 7
    private static final String BEARER_PREFIX = "Bearer ";

    // 会话键前缀：value 为当前有效的 token；校验时逐个比对，使登出能真正吊销
    private static final String USER_TOKEN_KEY_PREFIX = "jwt:user:";

    private static final int MIN_SECRET_LENGTH = 32;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Value("${jwt.secret}")
    private String secret;

    // 单位：小时
    @Value("${jwt.expiration}")
    private Long expiration;

    /**
     * 启动期密钥强度校验。
     * 安全修复：application.yml 不再带任何可用默认密钥；弱密钥、占位串直接拒绝启动，
     * 避免任何人用仓库中的固定字符串离线签发任意 userId 的 Token。
     */
    @PostConstruct
    public void validateSecret() {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("JWT_SECRET 未配置，拒绝启动。请生成 32 位以上随机密钥：openssl rand -hex 32");
        }
        if (secret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException("JWT_SECRET 长度不足 32 位，拒绝启动");
        }
        String lower = secret.toLowerCase(Locale.ROOT);
        if (lower.contains("change_me") || lower.contains("placeholder")
                || lower.contains("example") || lower.contains("aiwear-local-dev")) {
            throw new IllegalStateException("JWT_SECRET 仍是示例占位值，拒绝启动，请替换为随机强密钥");
        }
    }

    public String generateToken(User user) {
        String userKey = USER_TOKEN_KEY_PREFIX + user.getId();
        // 同一用户会话未过期时复用同一 token（保持原有行为）
        String cached = redisTemplate.opsForValue().get(userKey);
        if (cached != null && !cached.isBlank()) {
            return cached;
        }

        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", user.getId());
        claims.put("username", user.getUsername());
        // jti 保证每次签发唯一：登出后重新登录不会因同秒 iat 拿到完全相同的旧 token
        claims.put("jti", UUID.randomUUID().toString());

        Date now = new Date();
        Date expireDate = new Date(now.getTime() + expiration * 60 * 60 * 1000);

        SecretKey key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        String token = Jwts.builder()
                .setClaims(claims)
                .setIssuedAt(now)
                .setExpiration(expireDate)
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
        redisTemplate.opsForValue().set(userKey, token, expiration, TimeUnit.HOURS);
        return token;
    }

    // 规范校验 Bearer 前缀（不做密码学校验）
    public String parseToken(String authorization) {
        if (authorization == null || authorization.isBlank()) {
            throw new RuntimeException("缺少请求头令牌！");
        }
        if (!authorization.startsWith(BEARER_PREFIX)) {
            throw new RuntimeException("令牌格式错误，应以 Bearer 开头");
        }
        String token = authorization.substring(BEARER_PREFIX.length());
        if (token.isBlank()) {
            throw new RuntimeException("请求头令牌为空！");
        }
        return token;
    }

    private Claims getClaims(String token) {
        SecretKey key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        return Jwts.parserBuilder()
                .setSigningKey(key)
                .build()
                .parseClaimsJws(token)
                .getBody();
    }

    /**
     * 解析 userId 并校验服务端会话状态。
     * 安全修复：验签之外必须比对 Redis 中的当前 token；登出删除会话键后旧 JWT 立即失效。
     */
    public Long getUserId(String token) {
        Claims claims = getClaims(token);
        Long userId = Long.valueOf(claims.get("userId").toString());
        String current = redisTemplate.opsForValue().get(USER_TOKEN_KEY_PREFIX + userId);
        if (current == null || !constantTimeEquals(current, token)) {
            throw new RuntimeException("登录状态已失效，请重新登录");
        }
        return userId;
    }

    // 登出：只有与会话中一致的 token 才能删除该会话键
    public boolean removeToken(String token) {
        if (token == null || token.isBlank()) {
            return true;
        }
        Claims claims = getClaims(token);
        Long userId = Long.valueOf(claims.get("userId").toString());
        String tokenKey = USER_TOKEN_KEY_PREFIX + userId;
        String current = redisTemplate.opsForValue().get(tokenKey);
        if (current == null || !constantTimeEquals(current, token)) {
            return false;
        }
        return Boolean.TRUE.equals(redisTemplate.delete(tokenKey));
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
