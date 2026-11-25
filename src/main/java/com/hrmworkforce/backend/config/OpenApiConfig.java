package com.hrmworkforce.backend.config;

import com.hrmworkforce.backend.modules.attendance.security.KioskDeviceAuthenticationFilter;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    private static final String BEARER_AUTH = "bearerAuth";

    /**
     * Khai báo security scheme Bearer JWT để thử API bằng nút "Authorize" trên Swagger UI.
     */
    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("HR Workforce API")
                        .description("API cho hệ thống quản trị nguồn nhân lực & workforce")
                        .version("v1"))
                .components(new Components()
                        .addSecuritySchemes(BEARER_AUTH, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT"))
                        .addSecuritySchemes(KioskDeviceAuthenticationFilter.TOKEN_SCHEME, new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER)
                                .name(KioskDeviceAuthenticationFilter.TOKEN_HEADER)))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
    }
}
