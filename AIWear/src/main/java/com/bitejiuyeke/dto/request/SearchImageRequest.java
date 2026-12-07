package com.bitejiuyeke.dto.request;

import jakarta.validation.constraints.Size;
import lombok.Data;
import org.springframework.web.multipart.MultipartFile;

// 搜索图片的DTO
@Data
public class SearchImageRequest {

    @Size(max = 512, message = "检索关键词过长")
    private String query;

    private MultipartFile file;
}
