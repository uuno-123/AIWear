package com.bitejiuyeke.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

// 邮件服务类
@Service
@Slf4j
public class EmailService {

    @Autowired
    private JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String fromEmail;

    // 发送验证码邮件
    public boolean sendVerificationCode(String toEmail, String code) {
        if (fromEmail == null || fromEmail.isBlank()) {
            log.warn("邮件服务未配置 MAIL_USERNAME/MAIL_PASSWORD，无法发送验证码");
            return false;
        }
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(toEmail);
            message.setSubject("【AI Wear】邮箱验证码");
            message.setText("尊敬的用户，您好！\n\n" +
                    "您的验证码是：" + code + "\n\n" +
                    "验证码有效期5分钟，请勿泄露给他人。"
            );
            mailSender.send(message);
            return true;
        } catch (Exception e) {
            // 安全修复：日志不打印完整邮箱明文，也不把底层异常消息透传到响应
            log.error("验证码发送失败，收件人={}, type={}", maskEmail(toEmail), e.getClass().getSimpleName());
            return false;
        }
    }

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
