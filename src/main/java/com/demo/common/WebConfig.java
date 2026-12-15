package com.demo.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {
    private final AuthInterceptor authInterceptor;
    private final RateLimitInterceptor rateLimitInterceptor;
    private final AuditLogInterceptor auditLogInterceptor;
    private final String[] allowedOriginPatterns;

    public WebConfig(
        AuthInterceptor authInterceptor,
        RateLimitInterceptor rateLimitInterceptor,
        AuditLogInterceptor auditLogInterceptor,
        @Value("${app.cors.allowed-origins:*}") String allowedOrigins
    ) {
        this.authInterceptor = authInterceptor;
        this.rateLimitInterceptor = rateLimitInterceptor;
        this.auditLogInterceptor = auditLogInterceptor;
        this.allowedOriginPatterns = allowedOrigins == null || allowedOrigins.isBlank()
            ? new String[]{"*"}
            : allowedOrigins.split(",");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
            .allowedOriginPatterns(allowedOriginPatterns)
            .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
            .allowedHeaders("*")
            .exposedHeaders("Content-Disposition", "X-Request-Id")
            .maxAge(3600);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor).addPathPatterns("/api/**").order(1);
        registry.addInterceptor(rateLimitInterceptor).addPathPatterns("/api/**").order(2);
        registry.addInterceptor(auditLogInterceptor).addPathPatterns("/api/admin/**").order(3);
    }

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        // Vue Router History 模式兜底：僅轉發已知前端 SPA 頁面路由，不干擾 /api/** 與靜態資源
        registry.addViewController("/events/{id}").setViewName("forward:/index.html");
        registry.addViewController("/checkout/{id}").setViewName("forward:/index.html");
        registry.addViewController("/orders/{id}/success").setViewName("forward:/index.html");
        registry.addViewController("/wallet").setViewName("forward:/index.html");
        registry.addViewController("/auth").setViewName("forward:/index.html");
        registry.addViewController("/profile").setViewName("forward:/index.html");
        registry.addViewController("/checkin").setViewName("forward:/index.html");
        registry.addViewController("/organizer").setViewName("forward:/index.html");
        registry.addViewController("/admin").setViewName("forward:/index.html");
    }
}
