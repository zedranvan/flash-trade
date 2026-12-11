package com.demo.common;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 介面限流註解：基於 Redis Lua 原子計數，Redis 不可用時自動降級為本地記憶體視窗計數。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {
    int maxRequests() default 20;

    int windowSeconds() default 10;

    boolean perUser() default true;
}
