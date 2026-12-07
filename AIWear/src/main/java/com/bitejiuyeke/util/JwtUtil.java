package com.bitejiuyeke.util;

import com.bitejiuyeke.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

// jwt工具类
@Component
@Slf4j
public class JwtUtil {

    // 请求头中 Bearer 前缀（含空格），长度 7
    private static final String BEARER_PREFIX = "Bearer ";

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Value("${jwt.secret}")
    private String secret;

    // 单位：小时
    @Value("${jwt.expiration}")
    private Long expiration;

    // 缓存前缀key
    private static final String USER_TOKEN_KEY_PREFIX = "jwt:user:";

    public String generateToken(User user) {

        String userKey = USER_TOKEN_KEY_PREFIX + user.getId();
        if (redisTemplate.hasKey(userKey)) {
            return redisTemplate.opsForValue().get(userKey);
        }

        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", user.getId());
        claims.put("username", user.getUsername());

        Date now = new Date();
        // 修复：JWT 有效期 = expiration 小时，与下方 Redis TTL 保持一致
        // 原代码多乘了 2，导致令牌本身 4 小时有效但 Redis 缓存 2 小时就过期，用户会莫名掉线
        Date expireDate = new Date(now.getTime() + expiration * 60 * 60 * 1000);

        SecretKey key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));

        // 生成的令牌
        String token = Jwts.builder()
                .setClaims(claims)
                .setIssuedAt(now)
                .setExpiration(expireDate)
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
        redisTemplate.opsForValue().set(userKey, token, expiration, TimeUnit.HOURS);

        return token;
    }

    // 先来获取token（修复：规范校验 Bearer 前缀，不再盲目 substring(7)）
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

    // 从token中解析userId
    private Claims getClaims(String token) {
        SecretKey key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        return Jwts.parserBuilder()
                .setSigningKey(key)
                .build()
                .parseClaimsJws(token)
                .getBody();
    }

    // 根据token获取userId
    public Long getUserId(String token) {
        Claims claims = getClaims(token);
        return Long.valueOf(claims.get("userId").toString());
    }

    // 删除令牌
    public boolean removeToken(String token) {
        if (token == null || token.isBlank()) {
            return true;
        }
        Claims claims = getClaims(token);
        Long userId = Long.valueOf(claims.get("userId").toString());
        String tokenKey = USER_TOKEN_KEY_PREFIX + userId;
        if (redisTemplate.hasKey(tokenKey)) {
            return redisTemplate.delete(tokenKey);
        }
        return false;
    }

}
