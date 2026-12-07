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
            Path root = Paths.get(storageDir).toAbsolutePath().normalize();
            // 安全修复：objectKey 必须解析到存储根目录之内，禁止 ../ 穿越与绝对路径覆盖
            Path target = root.resolve(objectKey).normalize();
            if (!target.startsWith(root)) {
                throw new IllegalArgumentException("objectKey 超出存储根目录");
            }
            Files.createDirectories(target.getParent());
            Files.copy(localFile.toPath(), target, StandardCopyOption.REPLACE_EXISTING);
            // 不打印完整 URL（它是无签名的永久直链，可能出现在日志采集系统里）
            log.info("文件已保存到本地存储: {}", objectKey);
            return buildUrl(objectKey);
        } catch (IllegalArgumentException e) {
            log.warn("拒绝非法存储路径: {}", e.getMessage());
            throw new RuntimeException("非法存储路径");
        } catch (IOException e) {
            // 不把底层 IO 异常（含绝对路径）透传给客户端
            log.error("文件保存到本地存储失败: type={}", e.getClass().getSimpleName());
            throw new RuntimeException("文件保存失败，请稍后重试");
        }
    }

    private String buildUrl(String objectKey) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return base + "/" + objectKey;
    }
}
