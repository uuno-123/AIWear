package com.bitejiuyeke.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 跨服务调用层安全与健壮性单元测试（不连接 MySQL / Redis / Python）。
 * 覆盖本轮修复：/files/ 相对地址补全、AI 结果判空、SSRF URL 校验、内部地址白名单。
 */
class PythonImageServiceImplTest {

    private PythonImageServiceImpl service;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        service = new PythonImageServiceImpl(mapper);
        // 模拟容器/宿主配置的服务端内部取图基址
        ReflectionTestUtils.setField(service, "internalBaseUrl", "http://127.0.0.1:8081");
    }

    @Test
    void toInternalUrl_shouldCompleteRelativeFilesPath() {
        assertEquals("http://127.0.0.1:8081/files/a.png", service.toInternalUrl("/files/a.png"));
        assertEquals("http://example.com/a.png", service.toInternalUrl("http://example.com/a.png"));
        assertNull(service.toInternalUrl(null));
        assertEquals("", service.toInternalUrl(""));
    }

    @Test
    void requireAiResult_shouldRejectFailureAndEmptyUrl() throws Exception {
        JsonNode failed = mapper.readTree("{\"success\":false,\"error\":\"模型超时\"}");
        RuntimeException ex1 = assertThrows(RuntimeException.class,
                () -> ReflectionTestUtils.invokeMethod(service, "requireAiResult", failed));
        assertTrue(ex1.getMessage().contains("模型超时"));

        JsonNode emptyUrl = mapper.readTree("{\"success\":true,\"url\":\"\"}");
        RuntimeException ex2 = assertThrows(RuntimeException.class,
                () -> ReflectionTestUtils.invokeMethod(service, "requireAiResult", emptyUrl));
        assertTrue(ex2.getMessage().contains("未返回图片地址"));

        JsonNode ok = mapper.readTree("{\"success\":true,\"url\":\"http://cdn.example.com/result.png\"}");
        assertEquals("http://cdn.example.com/result.png",
                ReflectionTestUtils.invokeMethod(service, "requireAiResult", ok));
    }

    @Test
    void assertSafeUrl_shouldRejectDangerousProtocolsAndUserInfo() {
        assertThrows(IllegalArgumentException.class,
                () -> service.assertSafeUrl("file:///etc/passwd", false));
        assertThrows(IllegalArgumentException.class,
                () -> service.assertSafeUrl("ftp://example.com/a.png", false));
        assertThrows(IllegalArgumentException.class,
                () -> service.assertSafeUrl("http://user:pass@127.0.0.1/a.png", false));
    }

    @Test
    void assertSafeUrl_shouldRejectLoopbackPrivateAndMetadataAddresses() {
        assertThrows(IllegalArgumentException.class,
                () -> service.assertSafeUrl("http://127.0.0.1/a.png", false));
        assertThrows(IllegalArgumentException.class,
                () -> service.assertSafeUrl("http://localhost/a.png", false));
        assertThrows(IllegalArgumentException.class,
                () -> service.assertSafeUrl("http://10.0.0.5/a.png", false));
        assertThrows(IllegalArgumentException.class,
                () -> service.assertSafeUrl("http://169.254.169.254/latest/meta-data/", false));
    }

    @Test
    void assertSafeUrl_shouldAllowWhitelistedInternalFilesUrl() {
        // 内部白名单地址（由 isInternalFileUrl 判定）跳过公网 IP 校验，但仍受协议/host 约束
        assertDoesNotThrow(() -> service.assertSafeUrl("http://127.0.0.1:8081/files/a.png", true));
    }

    @Test
    void isInternalFileUrl_shouldOnlyMatchConfiguredHostPortAndFilesPath() {
        assertTrue((Boolean) ReflectionTestUtils.invokeMethod(service, "isInternalFileUrl",
                "http://127.0.0.1:8081/files/a.png"));
        assertFalse((Boolean) ReflectionTestUtils.invokeMethod(service, "isInternalFileUrl",
                "http://127.0.0.1:8081/other/a.png"));
        assertFalse((Boolean) ReflectionTestUtils.invokeMethod(service, "isInternalFileUrl",
                "http://evil.example.com:8081/files/a.png"));
        assertFalse((Boolean) ReflectionTestUtils.invokeMethod(service, "isInternalFileUrl",
                "http://127.0.0.1:9999/files/a.png"));
        assertFalse((Boolean) ReflectionTestUtils.invokeMethod(service, "isInternalFileUrl",
                "not-a-url"));
    }
}
