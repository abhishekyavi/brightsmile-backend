package com.brightsmile.backend.common.config;

import com.brightsmile.backend.admin.AdminApiKeyFilter;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    public static final String BEARER = "bearer";
    public static final String ADMIN_KEY = "adminKey";

    @Bean
    OpenAPI brightSmileOpenApi() {
        return new OpenAPI()
                .info(new Info().title("BrightSmile API").version("step-2")
                        .description("Patient, doctor/staff, and admin API: OTP login, clinic info, services, slots, appointment booking, staff schedule, and clinic/doctor onboarding and deboarding."))
                .components(new Components()
                        .addSecuritySchemes(BEARER,
                                new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"))
                        .addSecuritySchemes(ADMIN_KEY,
                                new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                                        .in(SecurityScheme.In.HEADER)
                                        .name(AdminApiKeyFilter.HEADER)));
    }
}
