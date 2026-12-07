package com.knowflow.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(

        @NotBlank(message = "用户名不能为空")
        @Size(min = 3, max = 32, message = "用户名长度必须为 3-32 位")
        @Pattern(regexp = "^[A-Za-z0-9_]+$", message = "用户名只能包含字母、数字和下划线")
        String username,

        @NotBlank(message = "邮箱不能为空")
        @Email(message = "请输入有效的邮箱地址")
        @Size(max = 160, message = "邮箱长度不能超过 160 位")
        String email,

        @NotBlank(message = "密码不能为空")
        @Size(min = 8, max = 64, message = "密码长度必须为 8-64 位")
        @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$", message = "密码必须同时包含字母和数字")
        String password,

        @Size(max = 120, message = "企业名称不能超过 120 个字符")
        String companyName,

        @Size(max = 80, message = "显示名不能超过 80 个字符")
        String displayName
) {
    public RegisterRequest(String username, String email, String password) {
        this(username, email, password, null, null);
    }
}
