package com.bitejiuyeke.service.impl;

import com.bitejiuyeke.dto.request.EditImageRequest;
import com.bitejiuyeke.dto.request.MergeImageRequest;
import com.bitejiuyeke.dto.request.PythonUploadImageRequest;
import com.bitejiuyeke.dto.request.SearchImageRequest;
import com.bitejiuyeke.dto.response.EditImageResponse;
import com.bitejiuyeke.dto.response.MergeImageResponse;
import com.bitejiuyeke.dto.response.PythonUploadImageResponse;
import com.bitejiuyeke.dto.response.SearchImageResponse;
import com.bitejiuyeke.service.PythonImageService;
import com.bitejiuyeke.util.OssService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Slf4j
@Service
public class PythonImageServiceImpl implements PythonImageService {

    @Value("${python.service.base-url:http://127.0.0.1:5000}")
    private String pythonBaseUrl;

    // 服务间内部令牌：非空时所有 Java→Python 请求携带 X-Internal-Token
    @Value("${python.service.internal-token:}")
    private String internalToken;

    // 对外相对 /files/xxx 在服务端补全为该基址（Compose 下是容器服务名，仅内网可达）
    @Value("${local.storage.internal-base-url:http://127.0.0.1:8081}")
    private String internalBaseUrl;

    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 120000;
    private static final int DOWNLOAD_READ_TIMEOUT_MS = 30000;
    private static final long MAX_DOWNLOAD_BYTES = 50L * 1024 * 1024;

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    @Autowired
    private OssService ossService;

    @Autowired
    public PythonImageServiceImpl(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(30))
                .build();
    }

    /**
     * 安全/稳定性修复：原来 4 处 new RestTemplate() 使用默认无限超时，
     * Python 挂起时会长期占住 Tomcat 线程。统一改为有限连接/读取超时。
     */
    static RestTemplate restTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT_MS);
        factory.setReadTimeout(READ_TIMEOUT_MS);
        return new RestTemplate(factory);
    }

    private HttpHeaders multipartHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        if (internalToken != null && !internalToken.isBlank()) {
            headers.add("X-Internal-Token", internalToken);
        }
        return headers;
    }

    /** 把浏览器可用的相对 /files/xxx 补全为服务端可下载的绝对地址。 */
    String toInternalUrl(String url) {
        if (url == null || url.isBlank()) {
            return url;
        }
        return url.startsWith("/") ? internalBaseUrl + url : url;
    }

    @Override
    public void uploadImage(Long userId, String ossUrl) {
        if (userId == null) {
            throw new RuntimeException("缺少 userId");
        }
        if (ossUrl == null || ossUrl.isBlank()) {
            throw new RuntimeException("缺少 ossUrl");
        }

        PythonUploadImageRequest requestBody = new PythonUploadImageRequest();
        requestBody.setUserId(userId);
        // Python 侧需要能直接 GET 的绝对地址
        requestBody.setOssUrl(toInternalUrl(ossUrl));

        String requestJson;
        try {
            requestJson = objectMapper.writeValueAsString(requestBody);
        } catch (Exception e) {
            throw new RuntimeException("构造 Python 请求体失败");
        }

        String url = pythonBaseUrl + "/api/upload-image";
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.ofString(requestJson, StandardCharsets.UTF_8));
        if (internalToken != null && !internalToken.isBlank()) {
            builder.header("X-Internal-Token", internalToken);
        }

        HttpResponse<String> response;
        try {
            response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (Exception e) {
            log.error("调用 Python /api/upload-image 失败: type={}", e.getClass().getSimpleName());
            throw new RuntimeException("调用 Python 服务失败");
        }

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            log.error("Python 服务返回非 2xx：status={}", response.statusCode());
            throw new RuntimeException("Python 服务返回错误");
        }

        try {
            PythonUploadImageResponse pythonResponse =
                    objectMapper.readValue(response.body(), PythonUploadImageResponse.class);
            if (pythonResponse.getSuccess() == null || !pythonResponse.getSuccess()) {
                throw new RuntimeException("Python 上传向量化失败");
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            log.error("解析 Python 响应失败: type={}", e.getClass().getSimpleName());
            throw new RuntimeException("解析 Python 响应失败");
        }
    }

    @Override
    public boolean validateImage(Path filePath) {
        try {
            String url = pythonBaseUrl + "/api/validate-image";
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("file", new FileSystemResource(filePath));
            HttpEntity<MultiValueMap<String, Object>> requestEntity = new HttpEntity<>(body, multipartHeaders());
            ResponseEntity<String> response = restTemplate().postForEntity(url, requestEntity, String.class);
            JsonNode root = objectMapper.readTree(response.getBody());
            if (root.path("code").asInt(500) != 200) {
                log.warn("Python 图片审核返回非成功: code={}", root.path("code").asInt());
                return false;
            }
            return root.path("allow").asBoolean(false);
        } catch (Exception e) {
            // 区分「服务故障」与「审核不通过」：保持 fail-closed，但留下可观测日志
            log.warn("Python 图片审核调用失败，按不通过处理: type={}", e.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public List<SearchImageResponse> search(Long userId, SearchImageRequest searchImageRequest) {
        String url = pythonBaseUrl + "/api/search-image";
        String query = searchImageRequest.getQuery();
        MultipartFile file = searchImageRequest.getFile();

        try {
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("userId", userId);
            if (query != null && !query.isBlank()) {
                body.add("query", query);
            }
            if (file != null) {
                byte[] fileBytes = file.getBytes();
                String filename = file.getOriginalFilename();
                ByteArrayResource fileResource = new ByteArrayResource(fileBytes) {
                    @Override
                    public String getFilename() {
                        return filename;
                    }
                };
                body.add("file", fileResource);
            }

            HttpEntity<MultiValueMap<String, Object>> requestEntity = new HttpEntity<>(body, multipartHeaders());
            ResponseEntity<String> response = restTemplate().postForEntity(url, requestEntity, String.class);
            JsonNode root = objectMapper.readTree(response.getBody());
            if (root.path("code").asInt(500) != 200) {
                log.warn("Python 检索返回非成功: code={}", root.path("code").asInt());
                return List.of();
            }
            List<SearchImageResponse> resultList = new ArrayList<>();
            for (JsonNode node : root.path("data")) {
                SearchImageResponse item = new SearchImageResponse();
                item.setFilePath(node.path("filePath").asText(""));
                resultList.add(item);
            }
            return resultList;
        } catch (Exception e) {
            log.warn("调用 Python 搜索接口失败，返回空结果: type={}", e.getClass().getSimpleName());
            return List.of();
        }
    }

    @Override
    public EditImageResponse edit(EditImageRequest editImageRequest) {
        Path sourceTemp = null;
        Path editTemp = null;
        try {
            sourceTemp = downloadToTempFile(editImageRequest.getImage());
            String url = pythonBaseUrl + "/api/skill/image";
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("file", new FileSystemResource(sourceTemp.toFile()));
            body.add("instruction", editImageRequest.getInstruction());
            HttpEntity<MultiValueMap<String, Object>> requestEntity = new HttpEntity<>(body, multipartHeaders());

            // postForEntity 必须在 try 内，否则网络异常时 finally 不会执行、临时文件泄漏
            ResponseEntity<String> response = restTemplate().postForEntity(url, requestEntity, String.class);
            JsonNode result = objectMapper.readTree(response.getBody());
            String pythonUrl = requireAiResult(result);
            editTemp = downloadToTempFile(pythonUrl);

            String contentType = Files.probeContentType(editTemp);
            String objectKey = "image/edited/" + UUID.randomUUID().toString().replace("-", "") + ".png";
            String saveUrl = ossService.upload(objectKey, editTemp.toFile(), contentType);

            EditImageResponse editImageResponse = new EditImageResponse();
            editImageResponse.setUrl(pythonUrl);
            editImageResponse.setSaveUrl(saveUrl);
            return editImageResponse;
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            log.error("AI 编辑调用失败: type={}", e.getClass().getSimpleName());
            throw new RuntimeException("AI 编辑失败，请稍后重试");
        } finally {
            deleteQuietly(sourceTemp);
            deleteQuietly(editTemp);
        }
    }

    @Override
    public MergeImageResponse merge(MergeImageRequest mergeImageRequest) {
        Path source1Temp = null;
        Path source2Temp = null;
        Path mergeTemp = null;
        try {
            source1Temp = downloadToTempFile(mergeImageRequest.getImage1());
            source2Temp = downloadToTempFile(mergeImageRequest.getImage2());
            String url = pythonBaseUrl + "/api/skill/image";
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("file1", new FileSystemResource(source1Temp.toFile()));
            body.add("file2", new FileSystemResource(source2Temp.toFile()));
            body.add("instruction", mergeImageRequest.getInstruction());
            HttpEntity<MultiValueMap<String, Object>> requestEntity = new HttpEntity<>(body, multipartHeaders());

            ResponseEntity<String> response = restTemplate().postForEntity(url, requestEntity, String.class);
            JsonNode result = objectMapper.readTree(response.getBody());
            String pythonUrl = requireAiResult(result);
            mergeTemp = downloadToTempFile(pythonUrl);

            String contentType = Files.probeContentType(mergeTemp);
            String objectKey = "image/merged/" + UUID.randomUUID().toString().replace("-", "") + ".png";
            String saveUrl = ossService.upload(objectKey, mergeTemp.toFile(), contentType);

            MergeImageResponse mergeImageResponse = new MergeImageResponse();
            mergeImageResponse.setUrl(pythonUrl);
            mergeImageResponse.setSaveUrl(saveUrl);
            return mergeImageResponse;
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            log.error("AI 合并调用失败: type={}", e.getClass().getSimpleName());
            throw new RuntimeException("AI 合并失败，请稍后重试");
        } finally {
            deleteQuietly(source1Temp);
            deleteQuietly(source2Temp);
            deleteQuietly(mergeTemp);
        }
    }

    /** Python 失败时可能返回 success:true + url:""，必须显式判空，避免把空串交给下载器。 */
    private String requireAiResult(JsonNode result) {
        if (!result.path("success").asBoolean(false)) {
            throw new RuntimeException("AI 生成失败：" + result.path("error").asText("未返回图片地址"));
        }
        String url = result.path("url").asText("");
        if (url.isBlank()) {
            throw new RuntimeException("AI 生成失败：未返回图片地址");
        }
        return url;
    }

    private void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (Exception e) {
            log.warn("删除临时文件失败");
        }
    }

    /**
     * 下载图片并做 SSRF 防护：
     * - 只允许 http/https，禁止 userinfo 与重定向；
     * - 外部 URL 的 host（含 DNS 解析后的全部 IP）必须不是回环/私网/链路本地/云元数据；
     * - 仅「与 LOCAL_STORAGE_INTERNAL_BASE_URL 同 host 同端口且路径以 /files/ 开头」的
     *   系统生成地址才允许解析到内网（业务需要访问自身静态文件服务）；
     * - 连接/读取超时、Content-Type 白名单、50MB 大小上限；
     * - 任何失败都删除已创建的临时文件。
     */
    private Path downloadToTempFile(String fileUrl) {
        String url = toInternalUrl(fileUrl);
        boolean internal = isInternalFileUrl(url);
        assertSafeUrl(url, internal);
        Path tempFile = null;
        try {
            tempFile = Files.createTempFile("image-edit-", ".tmp");
            URLConnection connection = new URL(url).openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(DOWNLOAD_READ_TIMEOUT_MS);
            if (connection instanceof HttpURLConnection) {
                HttpURLConnection http = (HttpURLConnection) connection;
                http.setInstanceFollowRedirects(false);
                int status = http.getResponseCode();
                if (status >= 300 && status < 400) {
                    throw new IOException("禁止跟随重定向");
                }
                if (status < 200 || status >= 300) {
                    throw new IOException("下载失败 status=" + status);
                }
                String contentType = http.getContentType();
                if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("image/")) {
                    throw new IOException("响应不是图片 Content-Type");
                }
            }
            try (InputStream in = connection.getInputStream()) {
                long size = copyWithLimit(in, tempFile);
                if (size == 0) {
                    throw new IOException("下载内容为空");
                }
            }
            return tempFile;
        } catch (Exception e) {
            deleteQuietly(tempFile);
            log.warn("下载图片失败: type={}, message={}", e.getClass().getSimpleName(), e.getMessage());
            throw new RuntimeException("下载图片失败，请稍后重试");
        }
    }

    private long copyWithLimit(InputStream in, Path target) throws IOException {
        byte[] buffer = new byte[8192];
        long total = 0;
        try (OutputStream out = Files.newOutputStream(target, StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            int n;
            while ((n = in.read(buffer)) != -1) {
                total += n;
                if (total > MAX_DOWNLOAD_BYTES) {
                    throw new IOException("下载内容超过 50MB 限制");
                }
                out.write(buffer, 0, n);
            }
        }
        return total;
    }

    // 包可见，便于单元测试直接验证 SSRF 规则（不依赖真实网络）
    void assertSafeUrl(String urlStr, boolean internal) {
        URI uri;
        try {
            uri = URI.create(urlStr).normalize();
        } catch (Exception e) {
            throw new IllegalArgumentException("非法图片地址");
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equals("http") || scheme.equals("https"))) {
            throw new IllegalArgumentException("只允许 http/https 协议");
        }
        if (uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException("图片地址不允许携带用户信息");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("图片地址缺少主机名");
        }
        if (internal) {
            return; // isInternalFileUrl 已校验过 host/port/path 与内部基址一致
        }
        if ("169.254.169.254".equals(host)) {
            throw new IllegalArgumentException("禁止访问云元数据地址");
        }
        // 域名解析后逐个复核，防止 DNS rebinding 绕过字符串判断
        try {
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if (isBlockedAddress(address)) {
                    throw new IllegalArgumentException("禁止访问内网/回环/链路本地地址");
                }
            }
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("图片地址域名解析失败");
        }
    }

    private boolean isBlockedAddress(InetAddress address) {
        return address.isLoopbackAddress() || address.isSiteLocalAddress()
                || address.isLinkLocalAddress() || address.isAnyLocalAddress()
                || address.isMulticastAddress()
                || "169.254.169.254".equals(address.getHostAddress());
    }

    /** 只有与配置的内部基址同 host、同端口、路径以 /files/ 开头的地址才视为内部地址。 */
    private boolean isInternalFileUrl(String urlStr) {
        try {
            URI base = URI.create(internalBaseUrl);
            URI uri = URI.create(urlStr);
            String path = uri.getRawPath();
            if (path == null || !path.startsWith("/files/")) {
                return false;
            }
            return base.getHost() != null && base.getHost().equals(uri.getHost())
                    && effectivePort(base) == effectivePort(uri);
        } catch (Exception e) {
            return false;
        }
    }

    private int effectivePort(URI uri) {
        if (uri.getPort() != -1) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }
}
