package com.bitejiuyeke.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;

/**
 * 文件存储服务。
 * 当前阶段未接入阿里云 OSS，改为写入本地目录（默认 local-oss），
 * 并通过 /files/** 静态映射对外提供 http 访问，方法语义与原 OSS 实现保持一致。
 */
@Service
@Slf4j
public class OssService {

    @Value("${local.storage.dir:local-oss}")
    private String storageDir;

    @Value("${local.storage.base-url:http://127.0.0.1:8081/files}")
    private String baseUrl;

    @Value("${local.storage.max-size:52428800}")
    private Long maxSize;

    public Long getMaxSize() {
        return maxSize;
    }

    // 保存文件到本地存储目录，并返回可访问的 http 地址
    public String upload(String objectKey, File localFile, String contentType) {
        try {
            Path target = Paths.get(storageDir, objectKey).toAbsolutePath().normalize();
            Files.createDirectories(target.getParent());
            Files.copy(localFile.toPath(), target, StandardCopyOption.REPLACE_EXISTING);
            String url = buildUrl(objectKey);
            log.info("文件已保存到本地存储: {} -> {}", objectKey, url);
            return url;
        } catch (IOException e) {
            log.error("文件保存到本地存储失败: {}", e.getMessage());
            throw new RuntimeException("文件保存失败: " + e.getMessage());
        }
    }

    private String buildUrl(String objectKey) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return base + "/" + objectKey;
    }
}
