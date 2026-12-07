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

    // redis缓存前缀
    private static final String CODE_KEY_PREFIX = "verification:code:";

    // 过期时间
    private static final int TIMEOUT_MINUTES = 5;

    // 安全修复：使用 SecureRandom 替代 Random，验证码更不可预测
    private final SecureRandom secureRandom = new SecureRandom();

    // 生成6位随机验证码（范围 100000~999999，严格 6 位）
    public String generateCode() {
        int code = 100000 + secureRandom.nextInt(900000);
        return String.valueOf(code);
    }

    // 保存验证码
    public void saveCode(String email, String code) {
        String key = CODE_KEY_PREFIX + email;
        try {
            redisTemplate.opsForValue().set(key, code, TIMEOUT_MINUTES, TimeUnit.MINUTES);
            // 安全修复：不再把验证码明文写入日志
            log.info("验证码已保存到Redis, email={}", maskEmail(email));
        } catch (Exception e) {
            log.error("保存验证码到Redis失败: email={}, msg={}", maskEmail(email), e.getMessage());
            throw new RuntimeException("保存验证码失败: " + e.getMessage());
        }
    }

    // 验证码是否存在
    public boolean hasCode(String email) {
        String key = CODE_KEY_PREFIX + email;
        return redisTemplate.hasKey(key);
    }

    // 校验验证码（仅校验通过才删除，避免后续业务失败后验证码被白白消耗）
    public boolean verifyCode(String email, String code) {
        String key = CODE_KEY_PREFIX + email;
        String oldCode = redisTemplate.opsForValue().get(key);
        if (oldCode == null) {
            log.warn("验证码不存在或已过期, email={}", maskEmail(email));
            return false;
        }
        boolean matched = code != null && code.equals(oldCode);
        if (matched) {
            redisTemplate.delete(key);
            log.info("验证码校验通过并已消费, email={}", maskEmail(email));
        } else {
            // 安全修复：不记录输入值与实际验证码
            log.warn("验证码不匹配, email={}", maskEmail(email));
        }
        return matched;
    }

    // 邮箱脱敏：保留首字符和 @ 之后域名，中间用 *** 代替
    private String maskEmail(String email) {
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
