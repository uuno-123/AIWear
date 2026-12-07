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

    private final VerificationCodeService service = new VerificationCodeService();

    @Test
    void generateCode_shouldAlwaysBeSixDigits() {
        // 修复验证：验证码必须严格 6 位（100000~999999）
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 10000; i++) {
            String code = service.generateCode();
            assertEquals(6, code.length(), "验证码必须是 6 位: " + code);
            assertTrue(code.matches("\\d{6}"), "验证码必须全为数字: " + code);
            int value = Integer.parseInt(code);
            assertTrue(value >= 100000 && value <= 999999, "验证码超出 6 位范围: " + code);
            codes.add(code);
        }
        // 随机性检查：1 万次生成不应只有极少数取值
        assertTrue(codes.size() > 1000, "验证码随机性不足");
    }

    @Test
    void saveCode_shouldStoreWithFiveMinuteExpiry() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        ReflectionTestUtils.setField(service, "redisTemplate", redis);

        service.saveCode("test@example.com", "123456");

        verify(valueOps).set(eq("verification:code:test@example.com"), eq("123456"), eq(5L), eq(TimeUnit.MINUTES));
    }

    @Test
    void verifyCode_shouldConsumeOnlyOnMatch() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get("verification:code:test@example.com")).thenReturn("654321");
        when(redis.delete(anyString())).thenReturn(true);
        ReflectionTestUtils.setField(service, "redisTemplate", redis);

        assertFalse(service.verifyCode("test@example.com", "111111"), "错误验证码应校验失败");
        verify(redis, never()).delete(anyString());

        assertTrue(service.verifyCode("test@example.com", "654321"), "正确验证码应校验通过");
        verify(redis, times(1)).delete("verification:code:test@example.com");
    }

    @Test
    void verifyCode_shouldHandleNullInput() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenReturn("123456");
        ReflectionTestUtils.setField(service, "redisTemplate", redis);

        // 修复验证：null 输入不再抛空指针
        assertFalse(service.verifyCode("test@example.com", null));
    }
}
