package com.glucopilot.common.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI / Swagger UI 配置。访问 {@code /swagger-ui.html}。
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI glucoPilotOpenAPI() {
        final String scheme = "bearerAuth";
        return new OpenAPI()
                .info(new Info()
                        .title("GlucoPilot 糖航 API")
                        .version("2.0.0")
                        .description("""
                                AI 驱动的糖尿病全周期管理平台 —— 业务中台接口文档。

                                鉴权说明：
                                - 患者端：`POST /api/v1/auth/patient/login` 获取 Token
                                - 运营端：`POST /api/v1/auth/admin/login` 获取 Token
                                - 两者 Token 互不通用，请按需切换
                                """)
                        .contact(new Contact().name("GlucoPilot").url("https://github.com/")))
                .addSecurityItem(new SecurityRequirement().addList(scheme))
                .components(new Components().addSecuritySchemes(scheme,
                        new SecurityScheme()
                                .name(scheme)
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")));
    }
}
