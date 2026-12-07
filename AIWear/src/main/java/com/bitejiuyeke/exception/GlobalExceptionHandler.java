package com.bitejiuyeke.exception;

import com.bitejiuyeke.common.Result;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.stream.Collectors;

// 全局异常处理：统一返回 Result 结构，避免异常堆栈直接暴露给前端。
// 说明：业务异常（RuntimeException）的文案会原样返回给前端，因此各业务 throw 点
//       只使用可读的业务文案；底层 IO / Redis / 路径异常一律在服务端记录、不透传。
@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    // 业务运行时异常（如"只能编辑自己上传的图片"），保留可读信息给前端
    @ExceptionHandler(RuntimeException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<Void> handleRuntimeException(RuntimeException e) {
        log.warn("业务异常: {}", e.getMessage());
        return Result.serverError(e.getMessage() == null ? "操作失败" : e.getMessage());
    }

    // 请求体超过 multipart 限制时给出明确文案，而不是落到兜底「服务内部错误」
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<Void> handleMaxUploadSizeExceeded(MaxUploadSizeExceededException e) {
        log.warn("上传文件超过大小限制: {}", e.getClass().getSimpleName());
        return Result.clientError("文件超过大小限制（50MB）");
    }

    // @RequestBody @Valid 参数校验失败
    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<Void> handleValidException(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("; "));
        log.warn("参数校验失败: {}", message);
        return Result.clientError(message.isEmpty() ? "参数错误" : message);
    }

    // @RequestParam / @PathVariable 上的校验失败
    @ExceptionHandler(ConstraintViolationException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<Void> handleConstraintViolation(ConstraintViolationException e) {
        log.warn("参数校验失败: {}", e.getMessage());
        return Result.clientError("参数错误");
    }

    // 兜底：其他所有未预期异常，不对外暴露堆栈细节
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Result<Void> handleException(Exception e) {
        // 只记录异常类型，不打印可能含敏感数据的堆栈内容
        log.error("系统异常: type={}", e.getClass().getSimpleName());
        return Result.serverError("服务内部错误");
    }

}
