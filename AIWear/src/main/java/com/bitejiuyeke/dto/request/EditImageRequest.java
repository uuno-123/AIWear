package com.bitejiuyeke.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

// 图片编辑的请求实体类
@Data
public class EditImageRequest {

    // 与 files.oss_url VARCHAR(512) 对齐
    @NotBlank(message = "图片不能为空")
    @Size(max = 512, message = "图片地址过长")
    private String image;

    // 与 records.instruction VARCHAR(1024) 对齐：必须在调用 AI 之前校验，
    // 否则会因落库失败而产生「AI 已计费 / 结果图已落盘但用户看到失败」的孤儿状态
    @NotBlank(message = "编辑图片的指令不能为空")
    @Size(max = 1024, message = "编辑指令不能超过 1024 字符")
    private String instruction;
}
