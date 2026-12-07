package com.bitejiuyeke.util;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// 验证码服务单元测试（不依赖真实 Redis）
class VerificationCodeServiceTest {

    private static final String EMAIL = "test@example.com";
    private static final String CODE_KEY = "verification:code:" + EMAIL;
    private static final String FAIL_KEY = "verification:fail:" + EMAIL;

    private final VerificationCodeService service = new VerificationCodeService();

    private ValueOperations<String, String> mockRedis(String storedCode) {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(CODE_KEY)).thenReturn(storedCode);
        when(redis.delete(anyString())).thenReturn(true);
        ReflectionTestUtils.setField(service, "redisTemplate", redis);
        return valueOps;
    }

    @Test
    void generateCode_shouldAlwaysBeSixDigits() {
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 10000; i++) {
            String code = service.generateCode();
            assertEquals(6, code.length(), "验证码必须是 6 位: " + code);
            assertTrue(code.matches("\\d{6}"), "验证码必须全为数字: " + code);
            int value = Integer.parseInt(code);
            assertTrue(value >= 100000 && value <= 999999, "验证码超出 6 位范围: " + code);
            codes.add(code);
        }
        assertTrue(codes.size() > 1000, "验证码随机性不足");
    }

    @Test
    void saveCode_shouldStoreWithFiveMinuteExpiryAndResetFailures() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        ReflectionTestUtils.setField(service, "redisTemplate", redis);

        service.saveCode(EMAIL, "123456");

        verify(valueOps).set(eq(CODE_KEY), eq("123456"), eq(5L), eq(TimeUnit.MINUTES));
        verify(redis).delete(FAIL_KEY);
    }

    @Test
    void verifyCode_shouldConsumeOnlyOnMatch() {
        mockRedis("654321");

        assertFalse(service.verifyCode(EMAIL, "111111"), "错误验证码应校验失败");
        verify(redis(), never()).delete(CODE_KEY);

        assertTrue(service.verifyCode(EMAIL, "654321"), "正确验证码应校验通过");
        verify(redis(), times(1)).delete(CODE_KEY);
    }

    @Test
    void verifyCode_shouldHandleNullInput() {
        mockRedis("123456");
        assertFalse(service.verifyCode(EMAIL, null));
    }

    @Test
    void verifyCode_shouldLockAfterTooManyFailures() {
        // 安全修复验证：6 位验证码 5 分钟内可被穷举，达到 5 次失败必须作废并要求重新获取
        ValueOperations<String, String> valueOps = mockRedis("654321");
        when(valueOps.increment(anyString())).thenReturn(1L, 2L, 3L, 4L, 5L);

        for (int i = 0; i < 4; i++) {
            assertFalse(service.verifyCode(EMAIL, "000000"));
        }
        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> service.verifyCode(EMAIL, "000000"));
        assertEquals("验证码尝试次数过多，请重新获取验证码", ex.getMessage());
        verify(redis()).delete(CODE_KEY);
        verify(redis()).delete(FAIL_KEY);
    }

    @Test
    void deleteCode_shouldRemoveKeyForSendFailureRollback() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ReflectionTestUtils.setField(service, "redisTemplate", redis);

        service.deleteCode(EMAIL);

        verify(redis).delete(CODE_KEY);
    }

    // 从被测服务反查注入的 mock StringRedisTemplate，避免每个测试重复持有引用
    private StringRedisTemplate redis() {
        return (StringRedisTemplate) ReflectionTestUtils.getField(service, "redisTemplate");
    }
}
