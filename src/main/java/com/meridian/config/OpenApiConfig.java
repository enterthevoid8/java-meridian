package com.meridian.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Swagger UI: http://localhost:8080/swagger-ui.html */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI meridianOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Meridian — Event-Sourced Core Banking API")
                .version("1.0.0")
                .description("""
                        CQRS write/read split, saga-based transfers, idempotency keys, \
                        and dual consistency modes on account reads. \
                        Mutating endpoints accept an optional `Idempotency-Key` header. \
                        Live event stream at GET /api/v1/feed (Server-Sent Events)."""));
    }
}
