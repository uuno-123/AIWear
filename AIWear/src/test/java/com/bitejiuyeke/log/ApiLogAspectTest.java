package com.bitejiuyeke.log;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.bitejiuyeke.common.Result;
import com.bitejiuyeke.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.stereotype.Controller;

import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ApiLogAspect 补丁测试：
 * 验证被 {@link ApiLog} 标记的方法抛出业务异常时，异常继续传播到
 * GlobalExceptionHandler，而不是被切面转换成普通的 {@code Result.serverError("服务内部错误")}。
 *
 * 本测试不启动 Web 容器、不连接数据库 / Redis。
 */
class ApiLogAspectTest {

    private static AnnotationConfigApplicationContext ctx;
    private static ProbeController probe;
    private static GlobalExceptionHandler exceptionHandler;

    @BeforeAll
    static void setUp() {
        ctx = new AnnotationConfigApplicationContext(TestConfig.class);
        probe = ctx.getBean(ProbeController.class);
        exceptionHandler = ctx.getBean(GlobalExceptionHandler.class);
    }

    @AfterAll
    static void tearDown() {
        if (ctx != null) {
            ctx.close();
        }
    }

    @Test
    void businessException_shouldPropagateInsteadOfBeingConvertedToResult() {
        // 修复验证：@ApiLog 方法抛出的业务异常应原样向外传播
        RuntimeException ex = assertThrows(RuntimeException.class, probe::failWithBusinessError);
        assertEquals("只能编辑自己上传的图片", ex.getMessage());

        // 异常到达全局异常处理器后，业务文案必须保留（不能再是固定的"服务内部错误"）
        Result<Void> handled = exceptionHandler.handleRuntimeException(ex);
        assertEquals(500, handled.getCode());
        assertEquals("只能编辑自己上传的图片", handled.getMessage(),
                "业务错误文案必须保留，不能被切面固定文案覆盖");
    }

    @Test
    void checkedException_shouldPropagateToFallbackHandler() {
        // 受检异常原样传播（不包装、不吞掉），由 GlobalExceptionHandler 的兜底方法处理
        Exception ex = assertThrows(Exception.class, probe::failWithCheckedException);
        assertEquals("checked failure", ex.getMessage());
        Result<Void> handled = exceptionHandler.handleException(ex);
        assertEquals(500, handled.getCode());
        assertEquals("服务内部错误", handled.getMessage(), "兜底异常不对外暴露堆栈细节");
    }

    @Test
    void successResult_shouldPassThroughUnchanged() {
        // 确认正常请求返回值与前后端接口格式不变：仍是 Result(code/message/data)
        Result<String> result = probe.success();
        assertNotNull(result);
        assertEquals(200, result.getCode());
        assertEquals("ok", result.getMessage());
        assertEquals("payload", result.getData());
    }

    @Test
    void sensitiveParams_shouldBeMaskedInLog() {
        // 修复验证：脱敏能力在异常传播改造后仍然生效
        Logger aspectLogger = (Logger) LoggerFactory.getLogger(ApiLogAspect.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        aspectLogger.addAppender(appender);
        try {
            probe.sensitive("super-secret-password-plain", "plain-token-value");
            String logs = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .collect(Collectors.joining("\n"));
            assertFalse(logs.contains("super-secret-password-plain"), "密码明文不得出现在日志中");
            assertFalse(logs.contains("plain-token-value"), "Token 明文不得出现在日志中");
            assertTrue(logs.contains("***"), "敏感字段应被替换为 ***");
            assertTrue(logs.contains("执行成功"), "正常请求的成功日志应保留");
        } finally {
            aspectLogger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void aspect_shouldNotLogExceptionAgain() {
        // 修复验证：异常日志只由 GlobalExceptionHandler 记录一次，切面不重复记录
        Logger aspectLogger = (Logger) LoggerFactory.getLogger(ApiLogAspect.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        aspectLogger.addAppender(appender);
        try {
            assertThrows(RuntimeException.class, probe::failWithBusinessError);
            assertEquals(0, appender.list.size(),
                    "切面在异常路径不应再打印日志，避免与全局异常处理器重复记录");
        } finally {
            aspectLogger.detachAppender(appender);
            appender.stop();
        }
    }

    @Configuration
    @EnableAspectJAutoProxy
    static class TestConfig {
        @Bean
        ApiLogAspect apiLogAspect() {
            return new ApiLogAspect();
        }

        @Bean
        GlobalExceptionHandler globalExceptionHandler() {
            return new GlobalExceptionHandler();
        }

        @Bean
        ProbeController probeController() {
            return new ProbeController();
        }
    }

    @Controller
    static class ProbeController {

        @ApiLog
        public Result<String> success() {
            return Result.success("ok", "payload");
        }

        @ApiLog
        public Result<Void> failWithBusinessError() {
            throw new RuntimeException("只能编辑自己上传的图片");
        }

        @ApiLog
        public Result<Void> failWithCheckedException() throws Exception {
            throw new Exception("checked failure");
        }

        @ApiLog
        public Result<Void> sensitive(String password, String token) {
            return Result.success("ok", null);
        }
    }
}
