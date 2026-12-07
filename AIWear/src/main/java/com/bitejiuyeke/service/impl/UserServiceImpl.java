package com.bitejiuyeke.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bitejiuyeke.dto.request.AuthRequest;
import com.bitejiuyeke.dto.request.SendVerificationCodeRequest;
import com.bitejiuyeke.dto.response.AuthResponse;
import com.bitejiuyeke.entity.User;
import com.bitejiuyeke.mapper.UserMapper;
import com.bitejiuyeke.service.UserService;
import com.bitejiuyeke.util.EmailService;
import com.bitejiuyeke.util.JwtUtil;
import com.bitejiuyeke.util.VerificationCodeService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.concurrent.TimeUnit;

// 用户实现类
@Slf4j
@Service
public class UserServiceImpl implements UserService {

    private static final String AUTH_FAIL_PREFIX = "auth:fail:";
    private static final int MAX_AUTH_FAILURES = 5;
    private static final int AUTH_LOCK_MINUTES = 10;

    @Autowired
    private EmailService emailService;

    @Autowired
    private VerificationCodeService verificationCodeService;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private StringRedisTemplate redisTemplate;

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Override
    public boolean sendVerificationCode(SendVerificationCodeRequest request) {
        // 账号统一规范化：避免大小写/空格差异导致 Redis key 与 DB 查询不一致
        String email = normalize(request.getEmail());
        if (verificationCodeService.hasCode(email)) {
            throw new RuntimeException("验证码仍在有效期内，请查收邮件或稍后重试");
        }
        String code = verificationCodeService.generateCode();
        verificationCodeService.saveCode(email, code);

        boolean sent = emailService.sendVerificationCode(email, code);
        if (!sent) {
            // 安全修复：发信失败立即回滚验证码，避免用户 5 分钟内既收不到码又不能重发
            verificationCodeService.deleteCode(email);
            return false;
        }
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AuthResponse auth(AuthRequest request) {
        String account = normalize(request.getAccount());
        assertNotLocked(account);

        boolean isEmail = account.contains("@");
        LambdaQueryWrapper<User> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(User::getUsername, account);
        User user = userMapper.selectOne(queryWrapper);

        if (isEmail) {
            String code = request.getVerificationCode();
            if (code == null || code.isEmpty()) {
                throw new RuntimeException("验证码不能为空");
            }
            if (!verificationCodeService.verifyCode(account, code)) {
                throw new RuntimeException("验证码不存在或者已经过期");
            }
            if (user == null) {
                user = new User();
                user.setUsername(account);
                user.setEmail(account);
                userMapper.insert(user);
                log.info("新用户注册成功，邮箱{}", verificationCodeService.maskEmail(user.getEmail()));
            }
        } else {
            if (user == null) {
                user = new User();
                user.setUsername(account);
                if (request.getPassword() == null || request.getPassword().isEmpty()) {
                    throw new RuntimeException("密码不能为空");
                }
                user.setPasswordhash(passwordEncoder.encode(request.getPassword()));
                userMapper.insert(user);
            } else {
                // 安全修复：密码失败计数 + 临时锁定，阻断在线爆破
                if (user.getPasswordhash() == null
                        || !passwordEncoder.matches(request.getPassword(), user.getPasswordhash())) {
                    recordAuthFailure(account);
                    throw new RuntimeException("用户名或密码错误");
                }
            }
        }

        clearAuthFailures(account);
        return createResponse(user);
    }

    @Override
    public boolean logut(String authorization) {
        String token = jwtUtil.parseToken(authorization);
        return jwtUtil.removeToken(token);
    }

    private void assertNotLocked(String account) {
        String value = redisTemplate.opsForValue().get(AUTH_FAIL_PREFIX + account);
        if (value == null) {
            return;
        }
        try {
            if (Long.parseLong(value) >= MAX_AUTH_FAILURES) {
                throw new RuntimeException("尝试次数过多，请稍后再试");
            }
        } catch (NumberFormatException ignored) {
            // 脏数据按未锁定处理
        }
    }

    private void recordAuthFailure(String account) {
        String key = AUTH_FAIL_PREFIX + account;
        Long incremented = redisTemplate.opsForValue().increment(key);
        if (incremented == null || incremented == 1L) {
            redisTemplate.expire(key, AUTH_LOCK_MINUTES, TimeUnit.MINUTES);
        }
    }

    private void clearAuthFailures(String account) {
        redisTemplate.delete(AUTH_FAIL_PREFIX + account);
    }

    private static String normalize(String account) {
        return account == null ? "" : account.trim().toLowerCase(Locale.ROOT);
    }

    private AuthResponse createResponse(User user) {
        AuthResponse response = new AuthResponse();
        response.setUserId(user.getId());
        response.setUsername(user.getUsername());
        response.setEmail(user.getEmail());
        response.setToken(jwtUtil.generateToken(user));
        return response;
    }
}
