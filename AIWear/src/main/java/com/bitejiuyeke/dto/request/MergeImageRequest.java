package com.bitejiuyeke.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

// 合并图片的请求实体类
@Data
public class MergeImageRequest {

    @NotBlank(message = "图片1不能为空")
    @Size(max = 512, message = "图片地址过长")
    private String image1;

    @NotBlank(message = "图片2不能为空")
    @Size(max = 512, message = "图片地址过长")
    private String image2;

    @NotBlank(message = "合并指令不能为空")
    @Size(max = 1024, message = "合并指令不能超过 1024 字符")
    private String instruction;
}
