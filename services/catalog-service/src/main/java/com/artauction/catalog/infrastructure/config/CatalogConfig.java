package com.artauction.catalog.infrastructure.config;

import java.time.Clock;

import io.minio.MinioClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
class CatalogConfig {

    @Bean
    Clock utcClock() {
        return Clock.systemUTC();
    }

    @Bean
    MinioClient minioClient(
            @Value("${catalog.storage.endpoint:http://minio:9000}") String endpoint,
            @Value("${catalog.storage.access-key:minioadmin}") String accessKey,
            @Value("${catalog.storage.secret-key:minioadmin}") String secretKey) {
        return MinioClient.builder()
                .endpoint(endpoint)
                .credentials(accessKey, secretKey)
                .build();
    }
}
