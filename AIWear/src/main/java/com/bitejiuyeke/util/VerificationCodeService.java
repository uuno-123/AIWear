package com.bitejiuyeke.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.concurrent.TimeUnit;

// 验证码服务类
@Slf4j
@Service
public class VerificationCodeService {

    @Autowired
    private StringRedisTemplate redisTemplate;

    private static final String CODE_KEY_PREFIX = "verification:code:";
    private static final String FAIL_KEY_PREFIX = "verification:fail:";

    // 过期时间
    private static final int TIMEOUT_MINUTES = 5;

    // 安全修复：6 位验证码在 5 分钟内可被穷举，必须限制校验尝试次数
    public static final int MAX_VERIFY_ATTEMPTS = 5;

    // 使用 SecureRandom 生成验证码，避免可预测
    private final SecureRandom secureRandom = new SecureRandom();

    // 生成6位随机验证码（范围 100000~999999，严格 6 位）
    public String generateCode() {
        int code = 100000 + secureRandom.nextInt(900000);
        return String.valueOf(code);
    }

    // 保存验证码（同时重置失败计数）
    public void saveCode(String email, String code) {
        String key = CODE_KEY_PREFIX + email;
        try {
            redisTemplate.opsForValue().set(key, code, TIMEOUT_MINUTES, TimeUnit.MINUTES);
            redisTemplate.delete(FAIL_KEY_PREFIX + email);
            // 不把验证码明文写入日志
            log.info("验证码已保存到Redis, email={}", maskEmail(email));
        } catch (Exception e) {
            log.error("保存验证码到Redis失败: email={}, type={}", maskEmail(email), e.getClass().getSimpleName());
            throw new RuntimeException("保存验证码失败，请稍后重试");
        }
    }

    // 验证码是否存在
    public boolean hasCode(String email) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(CODE_KEY_PREFIX + email));
    }

    // 发信失败时回滚，避免用户 5 分钟内既收不到码又不能重发
    public void deleteCode(String email) {
        redisTemplate.delete(CODE_KEY_PREFIX + email);
    }

    /**
     * 校验验证码。
     * 安全修复：失败不删除原验证码，但累加失败计数；达到阈值后删除验证码并要求重新获取，
     * 阻断「无限次枚举 6 位验证码接管任意邮箱账号」的攻击。
     */
    public boolean verifyCode(String email, String code) {
        String key = CODE_KEY_PREFIX + email;
        String failKey = FAIL_KEY_PREFIX + email;
        String oldCode = redisTemplate.opsForValue().get(key);
        if (oldCode == null) {
            log.warn("验证码不存在或已过期, email={}", maskEmail(email));
            return false;
        }
        boolean matched = code != null && code.equals(oldCode);
        if (matched) {
            redisTemplate.delete(key);
            redisTemplate.delete(failKey);
            log.info("验证码校验通过并已消费, email={}", maskEmail(email));
            return true;
        }

        Long incremented = redisTemplate.opsForValue().increment(failKey);
        long attempts = incremented == null ? 1L : incremented;
        if (incremented == null || incremented == 1L) {
            redisTemplate.expire(failKey, TIMEOUT_MINUTES, TimeUnit.MINUTES);
        }
        log.warn("验证码不匹配, email={}, attempts={}", maskEmail(email), attempts);
        if (attempts >= MAX_VERIFY_ATTEMPTS) {
            redisTemplate.delete(key);
            redisTemplate.delete(failKey);
            log.warn("验证码尝试次数过多，已作废, email={}", maskEmail(email));
            throw new RuntimeException("验证码尝试次数过多，请重新获取验证码");
        }
        return false;
    }

    // 邮箱脱敏：保留首字符和 @ 之后域名，中间用 *** 代替
    public String maskEmail(String email) {
        if (email == null) {
            return "";
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return email.length() <= 2 ? "***" : email.charAt(0) + "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
