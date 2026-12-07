package com.bitejiuyeke.log;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

// 日志切面（安全修复：对敏感字段脱敏，不记录密码 / Token / 验证码）
// 补丁修复：异常不再被转换成固定的 Result.serverError，而是继续抛出，
//          交由 GlobalExceptionHandler 统一处理，保留业务错误文案。
@Slf4j
@Aspect
@Component
public class ApiLogAspect {

    // 需要在日志中脱敏的参数名（大小写不敏感）
    private static final Set<String> SENSITIVE_PARAM_NAMES = new HashSet<>(Arrays.asList(
            "password", "passwordhash", "authorization", "token",
            "verificationcode", "code", "secret", "apikey", "accesskey"
    ));

    // 定义切点
    @Pointcut("@annotation(com.bitejiuyeke.log.ApiLog)")
    public void apiPointCut() {

    }

    // 环绕通知
    @Around("apiPointCut()")
    public Object around(ProceedingJoinPoint joinPoint) throws Throwable {
        // 1. 获取请求信息
        ServletRequestAttributes attributes =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        HttpServletRequest request = attributes != null ? attributes.getRequest() : null;

        // 2. 获取请求的方法
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        String methodName = method.getName();

        // 3. 获取请求参数（脱敏后）
        Object[] args = joinPoint.getArgs();
        String[] paramNames = signature.getParameterNames();

        Object result;

        try {
            result = joinPoint.proceed();
        } catch (Throwable e) {
            // 补丁修复：不再吞掉异常、不再返回固定的 Result.serverError("服务内部错误")。
            // 异常继续抛出，由 GlobalExceptionHandler 统一转换为 Result 并记录日志。
            // 避免：(1) 业务错误文案（如"只能编辑自己上传的图片"）丢失；
            //       (2) 切面与全局异常处理器对同一异常重复记录日志。
            // 注意：只在本处重新抛出，不做日志打印，防止重复日志。
            throw e;
        }

        // 4. 记录日志（不含敏感字段）
        StringBuilder logBuilder = new StringBuilder();
        logBuilder.append("\n----API日志----\n");
        logBuilder.append("方法名：").append(methodName).append("\n");
        if (request != null) {
            logBuilder.append("请求路径：").append(request.getRequestURI()).append("\n");
            logBuilder.append("请求方法：").append(request.getMethod()).append("\n");
        }
        if (args != null && args.length > 0) {
            logBuilder.append("请求参数：\n");
            for (int i = 0; i < args.length; i++) {
                String paramName = paramNames != null && i < paramNames.length ? paramNames[i] : "arg" + i;
                logBuilder.append(" ").append(paramName).append(": ")
                        .append(renderArg(paramName, args[i])).append("\n");
            }
        }
        // 安全修复：响应可能包含 JWT token / 用户信息，这里不再打印响应体
        logBuilder.append("执行成功\n");
        log.info(logBuilder.toString());

        return result;
    }

    // 判断参数名是否属于敏感字段
    private boolean isSensitive(String paramName) {
        if (paramName == null) {
            return false;
        }
        return SENSITIVE_PARAM_NAMES.contains(paramName.toLowerCase());
    }

    /**
     * 安全修复：只输出简单标量的值。
     * 复杂对象（@RequestBody DTO、Servlet 对象等）一律不调用 toString()——Lombok @Data
     * 生成的 toString 会把 AuthRequest.password / verificationCode 等明文打进日志，
     * 而它们的参数名是 "request"，按参数名脱敏完全覆盖不到。
     */
    private String renderArg(String paramName, Object arg) {
        if (isSensitive(paramName)) {
            return "***";
        }
        if (arg == null) {
            return "null";
        }
        if (arg instanceof MultipartFile) {
            return "MultipartFile{size=" + ((MultipartFile) arg).getSize() + "}";
        }
        if (arg instanceof CharSequence || arg instanceof Number || arg instanceof Boolean
                || arg instanceof Character || arg instanceof Enum) {
            return String.valueOf(arg);
        }
        return arg.getClass().getSimpleName() + "{***}";
    }

}
