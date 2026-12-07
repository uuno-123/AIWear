package com.bitejiuyeke.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bitejiuyeke.dto.request.EditImageRequest;
import com.bitejiuyeke.dto.request.MergeImageRequest;
import com.bitejiuyeke.dto.request.SearchImageRequest;
import com.bitejiuyeke.dto.response.EditImageResponse;
import com.bitejiuyeke.dto.response.MergeImageResponse;
import com.bitejiuyeke.dto.response.SearchImageResponse;
import com.bitejiuyeke.dto.response.UploadImageResponse;
import com.bitejiuyeke.entity.ImageFile;
import com.bitejiuyeke.mapper.ImageFileMapper;
import com.bitejiuyeke.service.FileService;
import com.bitejiuyeke.service.PythonImageService;
import com.bitejiuyeke.service.RecordService;
import com.bitejiuyeke.util.JwtUtil;
import com.bitejiuyeke.util.OssService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

// 文件上传实现类
@Slf4j
@Service
public class FileServiceImpl implements FileService {

    @Autowired
    private ImageFileMapper imageFileMapper;

    @Autowired
    private OssService ossService;

    @Autowired
    private PythonImageService pythonImageService;

    @Value("${file.upload.dir:uploads}")
    private String uploadBaseDir;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private RecordService recordService;

    /**
     * 说明：本方法不使用 @Transactional。
     * 上传链路跨「本地临时文件 -> 本地存储 -> Python 服务 / Redis 向量 -> MySQL」四个存储，
     * JDBC 事务无法回滚前三者；保留事务注解只会造成「已保证原子性」的错觉并拉长事务边界。
     * 失败路径会清理临时文件，跨存储一致性限制在文档中如实披露。
     */
    @Override
    public UploadImageResponse uploadImage(MultipartFile file, String authorization) {
        if (file == null) {
            throw new RuntimeException("缺少上传文件");
        }
        if (file.isEmpty()) {
            throw new RuntimeException("上传文件为空");
        }
        String contentType = file.getContentType();
        if (contentType == null || !contentType.startsWith("image/")
                || contentType.equalsIgnoreCase("image/svg+xml")) {
            throw new RuntimeException("仅支持 PNG/JPEG/GIF/WEBP/BMP 图片，SVG 与可执行文件不允许上传");
        }
        long fileSize = file.getSize();
        if (fileSize > ossService.getMaxSize()) {
            throw new RuntimeException("图片大小超过限制（50MB）");
        }

        // 安全修复：Content-Type 是客户端自报值，必须按文件头魔数判断真实图片类型，
        // 并据此推导扩展名（不再信任客户端文件名里的任意扩展名 / 子路径）
        String extension = detectImageExtension(file);
        if (extension == null) {
            throw new RuntimeException("文件内容不是受支持的图片格式");
        }

        String token = jwtUtil.parseToken(authorization);
        Long userId = jwtUtil.getUserId(token);

        String originalFileName = sanitizeFileName(file.getOriginalFilename());
        String uuid = UUID.randomUUID().toString().replace("-", "");

        Path localDir = Paths.get(uploadBaseDir, "images").toAbsolutePath().normalize();
        try {
            Files.createDirectories(localDir);
        } catch (Exception e) {
            throw new RuntimeException("创建本地存储目录失败");
        }

        String finalLocalFileName = uuid + extension;
        Path localFilePath = localDir.resolve(finalLocalFileName).normalize();
        if (!localFilePath.startsWith(localDir)) {
            throw new RuntimeException("非法上传路径");
        }

        try {
            file.transferTo(localFilePath);
            if (!pythonImageService.validateImage(localFilePath)) {
                throw new RuntimeException("图片审核不通过！");
            }
            String objectKey = "images/" + finalLocalFileName;
            File localFile = localFilePath.toFile();
            String url = ossService.upload(objectKey, localFile, contentType);

            // 上传到 Python（用于后续搜索向量化）
            pythonImageService.uploadImage(userId, url);

            ImageFile record = new ImageFile();
            record.setUserId(userId);
            record.setFileName(originalFileName);
            record.setFileSize(fileSize);
            record.setOssUrl(url);
            imageFileMapper.insert(record);

            UploadImageResponse response = new UploadImageResponse();
            response.setUrl(url);
            response.setFileName(originalFileName);
            response.setFileSize(fileSize);
            return response;
        } catch (RuntimeException e) {
            log.error("图片上传失败: type={}, message={}", e.getClass().getSimpleName(), e.getMessage());
            throw e;
        } catch (Exception e) {
            // 底层 IO / DB 异常不透传原始消息（可能含绝对路径或 SQL）
            log.error("图片上传失败: type={}", e.getClass().getSimpleName());
            throw new RuntimeException("图片上传失败，请稍后重试");
        } finally {
            // 无论成功失败都删除临时文件，避免 uploads/images/ 长期累积
            try {
                Files.deleteIfExists(localFilePath);
            } catch (Exception ignore) {
                // 清理失败只影响磁盘占用，不覆盖真正的业务异常
            }
        }
    }

    @Override
    public List<ImageFile> myImages(String authorization) {
        String token = jwtUtil.parseToken(authorization);
        Long userId = jwtUtil.getUserId(token);
        LambdaQueryWrapper<ImageFile> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(ImageFile::getUserId, userId).orderByDesc(ImageFile::getId);
        return imageFileMapper.selectList(queryWrapper);
    }

    @Override
    public List<SearchImageResponse> search(String authorization, SearchImageRequest searchImageRequest) {
        String token = jwtUtil.parseToken(authorization);
        Long userId = jwtUtil.getUserId(token);
        List<ImageFile> imageFiles = myImages(authorization);
        Map<String, String> map = new HashMap<>();
        for (ImageFile imageFile : imageFiles) {
            map.put(imageFile.getOssUrl(), imageFile.getFileName());
        }
        List<SearchImageResponse> searchImageResponseList = pythonImageService.search(userId, searchImageRequest);
        for (SearchImageResponse searchImageResponse : searchImageResponseList) {
            searchImageResponse.setFileName(map.get(searchImageResponse.getFilePath()));
        }
        return searchImageResponseList;
    }

    @Override
    public EditImageResponse edit(String authorization, EditImageRequest editImageRequest) {
        List<ImageFile> imageFiles = myImages(authorization);
        List<String> urls = imageFiles.stream().map(ImageFile::getOssUrl).toList();
        if (!urls.contains(editImageRequest.getImage())) {
            throw new RuntimeException("只能编辑自己上传的图片");
        }
        EditImageResponse editImageResponse = pythonImageService.edit(editImageRequest);
        Long userId = jwtUtil.getUserId(jwtUtil.parseToken(authorization));
        recordService.editSave(userId, editImageRequest, editImageResponse);
        return editImageResponse;
    }

    @Override
    public MergeImageResponse merge(String authorization, MergeImageRequest mergeImageRequest) {
        List<ImageFile> imageFiles = myImages(authorization);
        List<String> urls = imageFiles.stream().map(ImageFile::getOssUrl).toList();
        if (!urls.contains(mergeImageRequest.getImage1()) || !urls.contains(mergeImageRequest.getImage2())) {
            throw new RuntimeException("只能合并自己上传的图片");
        }
        MergeImageResponse mergeImageResponse = pythonImageService.merge(mergeImageRequest);
        Long userId = jwtUtil.getUserId(jwtUtil.parseToken(authorization));
        recordService.mergeSave(userId, mergeImageRequest, mergeImageResponse);
        return mergeImageResponse;
    }

    /** 读取文件头 12 字节判断真实格式，返回白名单扩展名；不匹配返回 null。 */
    private String detectImageExtension(MultipartFile file) {
        byte[] header = new byte[12];
        try (InputStream in = file.getInputStream()) {
            int n = in.read(header);
            if (n < 4) {
                return null;
            }
            int b0 = header[0] & 0xFF, b1 = header[1] & 0xFF, b2 = header[2] & 0xFF, b3 = header[3] & 0xFF;
            if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) {
                return ".png";
            }
            if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) {
                return ".jpg";
            }
            if (b0 == 0x47 && b1 == 0x49 && b2 == 0x46 && b3 == 0x38) {
                return ".gif";
            }
            if (n >= 12 && b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46
                    && (header[8] & 0xFF) == 0x57 && (header[9] & 0xFF) == 0x45
                    && (header[10] & 0xFF) == 0x42 && (header[11] & 0xFF) == 0x50) {
                return ".webp";
            }
            if (b0 == 0x42 && b1 == 0x4D) {
                return ".bmp";
            }
            return null;
        } catch (Exception e) {
            log.warn("读取上传文件头失败: type={}", e.getClass().getSimpleName());
            return null;
        }
    }

    /** 客户端文件名只作为展示用元数据：去掉路径部分、截断长度、过滤控制字符。 */
    private String sanitizeFileName(String name) {
        if (name == null || name.isBlank()) {
            return "image";
        }
        String base;
        try {
            base = Paths.get(name).getFileName().toString();
        } catch (Exception e) {
            base = name;
        }
        base = base.replaceAll("[\\r\\n<>\"'\\\\]", "_");
        return base.length() > 200 ? base.substring(0, 200) : base;
    }
}
