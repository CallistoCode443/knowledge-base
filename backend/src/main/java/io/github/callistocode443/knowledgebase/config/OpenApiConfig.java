package io.github.callistocode443.knowledgebase.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    @Bean
    OpenAPI knowledgeBaseApi() {
        return new OpenAPI()
                .info(new Info().title("Knowledge Base API").version("v1")
                        .description("Личная база знаний"))
                .components(new Components()
                        .addSecuritySchemes("csrf", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER)
                                .name("X-XSRF-TOKEN")
                                .description("Получите token через GET /api/v1/auth/csrf. Обновите после входа и выхода."))
                        .addSecuritySchemes("access", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.COOKIE)
                                .name("kb_access_token").description("Браузер отправляет cookie после входа.")))
                .addServersItem(new Server().url("/"));
    }
}
