package com.artauction.bidding.infrastructure.config;

import java.util.List;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** OpenAPI / Swagger UI metadata for interactive manual testing of bidding-service. */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI biddingOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Online Art Auction — Bidding Service API")
                        .version("0.2.0")
                        .description("""
                                Concurrency-safe bidding engine (SELECT ... FOR UPDATE + server-side UTC validation).
                                Open via http://localhost:8082/swagger-ui/index.html to seed test auctions and place bids,
                                or via http://localhost:8080/swagger-ui/index.html to test public routes through api-gateway.
                                """))
                .servers(List.of(new Server().url("/").description("Current host")));
    }
}
