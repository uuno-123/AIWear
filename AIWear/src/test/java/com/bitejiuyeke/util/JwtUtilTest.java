package com.bitejiuyeke.util;

import com.bitejiuyeke.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// JWT 工具类单元测试（不依赖真实 Redis）
class JwtUtilTest {

    private JwtUtil jwtUtil;
    private StringRedisTemplate redis;
    private ValueOperations<String, String> valueOps;
    private final String secret = "test-secret-key-for-jwt-unit-test-1234567890";
    private final Long expirationHours = 2L;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        redis = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(redis.hasKey(anyString())).thenReturn(false);
        ReflectionTestUtils.setField(jwtUtil, "redisTemplate", redis);
        ReflectionTestUtils.setField(jwtUtil, "secret", secret);
        ReflectionTestUtils.setField(jwtUtil, "expiration", expirationHours);
    }

    private User buildUser() {
        User user = new User();
        user.setId(10000001L);
        user.setUsername("test@example.com");
        return user;
    }

    @Test
    void generateToken_shouldExpireAtSameTimeAsRedisTtl() {
        // 修复验证：JWT 有效期必须与 Redis TTL 一致（都是 2 小时）
        String token = jwtUtil.generateToken(buildUser());
        assertNotNull(token);

        SecretKey key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        Claims claims = Jwts.parserBuilder().setSigningKey(key).build().parseClaimsJws(token).getBody();

        long ttlMs = claims.getExpiration().getTime() - claims.getIssuedAt().getTime();
        long expectedMs = expirationHours * 60 * 60 * 1000;
        assertEquals(expectedMs, ttlMs, "JWT 有效期应等于 expiration 小时，而不是多乘 2");

        // Redis TTL 也应为同样的小时数
        verify(valueOps).set(anyString(), eq(token), eq(expirationHours), eq(TimeUnit.HOURS));
    }

    @Test
    void parseToken_shouldAcceptValidBearerPrefix() {
        String rawToken = "abc.def.ghi";
        String result = jwtUtil.parseToken("Bearer " + rawToken);
        assertEquals(rawToken, result);
        // 修复验证：前后端兼容，仍使用 Bearer 前缀
    }

    @Test
    void parseToken_shouldRejectMissingOrWrongPrefix() {
        assertThrows(RuntimeException.class, () -> jwtUtil.parseToken(null));
        assertThrows(RuntimeException.class, () -> jwtUtil.parseToken(""));
        assertThrows(RuntimeException.class, () -> jwtUtil.parseToken("abc.def.ghi"), "缺少 Bearer 前缀应抛异常");
        assertThrows(RuntimeException.class, () -> jwtUtil.parseToken("Bearer "), "空的 Bearer token 应抛异常");
        assertThrows(RuntimeException.class, () -> jwtUtil.parseToken("bearer abc"), "前缀大小写错误应抛异常");
    }

    @Test
    void getUserId_shouldParseCorrectUserId() throws Exception {
        String token = jwtUtil.generateToken(buildUser());
        assertEquals(10000001L, jwtUtil.getUserId(token));
    }
}
