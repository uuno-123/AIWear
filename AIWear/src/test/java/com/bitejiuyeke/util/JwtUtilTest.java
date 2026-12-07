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
    private static final String SESSION_KEY = "jwt:user:10000001";

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        redis = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenReturn(null);
        when(redis.delete(anyString())).thenReturn(true);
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
        String token = jwtUtil.generateToken(buildUser());
        assertNotNull(token);

        SecretKey key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        Claims claims = Jwts.parserBuilder().setSigningKey(key).build().parseClaimsJws(token).getBody();

        long ttlMs = claims.getExpiration().getTime() - claims.getIssuedAt().getTime();
        assertEquals(expirationHours * 60 * 60 * 1000, ttlMs, "JWT 有效期应等于 expiration 小时");
        assertNotNull(claims.get("jti"), "每次签发应带唯一 jti");
        verify(valueOps).set(eq(SESSION_KEY), eq(token), eq(expirationHours), eq(TimeUnit.HOURS));
    }

    @Test
    void generateToken_shouldProduceUniqueTokens() {
        // 会话缓存为空时连续签发，jti 保证不会因同秒 iat 拿到完全相同的 token
        String first = jwtUtil.generateToken(buildUser());
        String second = jwtUtil.generateToken(buildUser());
        assertNotEquals(first, second, "登出后重新登录不能复用旧 token");
    }

    @Test
    void parseToken_shouldAcceptValidBearerPrefix() {
        assertEquals("abc.def.ghi", jwtUtil.parseToken("Bearer abc.def.ghi"));
    }

    @Test
    void parseToken_shouldRejectMissingOrWrongPrefix() {
        assertThrows(RuntimeException.class, () -> jwtUtil.parseToken(null));
        assertThrows(RuntimeException.class, () -> jwtUtil.parseToken(""));
        assertThrows(RuntimeException.class, () -> jwtUtil.parseToken("abc.def.ghi"));
        assertThrows(RuntimeException.class, () -> jwtUtil.parseToken("Bearer "));
        assertThrows(RuntimeException.class, () -> jwtUtil.parseToken("bearer abc"));
    }

    @Test
    void validateSecret_shouldRejectMissingWeakAndPlaceholderKeys() {
        ReflectionTestUtils.setField(jwtUtil, "secret", "");
        assertThrows(IllegalStateException.class, () -> jwtUtil.validateSecret());
        ReflectionTestUtils.setField(jwtUtil, "secret", "short");
        assertThrows(IllegalStateException.class, () -> jwtUtil.validateSecret());
        ReflectionTestUtils.setField(jwtUtil, "secret", "aiwear-local-dev-placeholder-change-me-please-2026");
        assertThrows(IllegalStateException.class, () -> jwtUtil.validateSecret());
        ReflectionTestUtils.setField(jwtUtil, "secret", "CHANGE_ME_USE_A_RANDOM_32_PLUS_CHAR_SECRET");
        assertThrows(IllegalStateException.class, () -> jwtUtil.validateSecret());
        ReflectionTestUtils.setField(jwtUtil, "secret", secret);
        assertDoesNotThrow(() -> jwtUtil.validateSecret());
    }

    @Test
    void getUserId_shouldParseCorrectUserIdWhenSessionMatches() {
        String token = jwtUtil.generateToken(buildUser());
        when(valueOps.get(SESSION_KEY)).thenReturn(token);
        assertEquals(10000001L, jwtUtil.getUserId(token));
    }

    @Test
    void getUserId_shouldRejectTokenAfterLogout() {
        // 安全修复验证：登出删除会话键后，验签通过但 Redis 中无会话的旧 JWT 必须失效
        String token = jwtUtil.generateToken(buildUser());
        when(valueOps.get(SESSION_KEY)).thenReturn(null);
        RuntimeException ex = assertThrows(RuntimeException.class, () -> jwtUtil.getUserId(token));
        assertEquals("登录状态已失效，请重新登录", ex.getMessage());
    }

    @Test
    void getUserId_shouldRejectMismatchedToken() {
        String token = jwtUtil.generateToken(buildUser());
        when(valueOps.get(SESSION_KEY)).thenReturn("another-session-token");
        assertThrows(RuntimeException.class, () -> jwtUtil.getUserId(token));
    }

    @Test
    void removeToken_shouldOnlyDeleteMatchingSessionToken() {
        String token = jwtUtil.generateToken(buildUser());
        when(valueOps.get(SESSION_KEY)).thenReturn(token);
        assertTrue(jwtUtil.removeToken(token));
        verify(redis).delete(SESSION_KEY);

        when(valueOps.get(SESSION_KEY)).thenReturn("another-session-token");
        assertFalse(jwtUtil.removeToken(token));
    }
}
