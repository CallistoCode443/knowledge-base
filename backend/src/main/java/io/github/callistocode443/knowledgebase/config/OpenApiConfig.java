package io.github.callistocode443.knowledgebase.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.responses.ApiResponse;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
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

    @Bean
    OpenApiCustomizer requestContracts() {
        return api -> {
            api.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
                if (method != PathItem.HttpMethod.GET) {
                    var security = new SecurityRequirement().addList("csrf");
                    if (!path.startsWith("/api/v1/auth/") || path.endsWith("/logout-all")) {
                        security.addList("access");
                    }
                    operation.setSecurity(List.of(security));
                    operation.getResponses().addApiResponse("403",
                            new ApiResponse().description("Проверьте CSRF и права на изменение."));
                }
            }));
            for (String path : List.of("/api/v1/documents", "/api/v1/documents/import")) {
                var responses = api.getPaths().get(path).getPost().getResponses();
                var created = responses.remove("200");
                if (created != null) {
                    responses.addApiResponse("201", created.description("Создан приватный документ."));
                }
                responses.addApiResponse("413", new ApiResponse().description("Markdown превышает 5 МиБ."));
            }
            var search = api.getPaths().get("/api/v1/search").getGet();
            search.summary("Поиск по личной или общей библиотеке")
                    .description("Пример — q=spring&scope=PUBLIC&tags=java&tags=jwt. Должны совпасть все теги. "
                            + "Нумерация с 0, размер страницы 1–100. Для пустого запроса используйте GET /documents.");
            search.getResponses().addApiResponse("503", new ApiResponse().description("Поиск временно недоступен."));
        };
    }
}
