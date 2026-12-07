package com.bitejiuyeke.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

// 统一认证的请求实体类
@Data
public class AuthRequest {

    // 与 users.username VARCHAR(64) / email VARCHAR(128) 对齐，避免超长导致 DB 插入失败
    @NotBlank(message = "账号不能为空")
    @Size(max = 64, message = "账号长度不能超过 64")
    private String account;

    @Size(max = 128, message = "密码长度不能超过 128")
    private String password;

    @Size(max = 10, message = "验证码格式不正确")
    private String verificationCode;
}
