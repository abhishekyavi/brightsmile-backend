package com.brightsmile.backend.common.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    public static final String BEARER = "bearer";

    @Bean
    OpenAPI brightSmileOpenApi() {
        return new OpenAPI()
                .info(new Info().title("BrightSmile API").version("step-2")
                        .description("Patient and doctor/staff API: OTP login, clinic info, services, slots, appointment booking, staff schedule and visit status updates."))
                .components(new Components().addSecuritySchemes(BEARER,
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")));
    }
}
