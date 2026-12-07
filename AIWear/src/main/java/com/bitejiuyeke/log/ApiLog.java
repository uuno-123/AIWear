package com.bitejiuyeke.log;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记需要记录 API 日志的方法。
 * 安全/稳定性修复：显式声明 RUNTIME 保留与方法级目标，避免 @annotation() 切点
 * 依赖 AspectJ 对 CLASS 保留注解的字节码解析（在升级或换代理方式时可能静默失效）。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface ApiLog {
}
