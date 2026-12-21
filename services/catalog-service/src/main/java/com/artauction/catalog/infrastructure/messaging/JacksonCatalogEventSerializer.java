package com.artauction.catalog.infrastructure.messaging;

import com.artauction.catalog.domain.CatalogEventSerializer;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
class JacksonCatalogEventSerializer implements CatalogEventSerializer {

    private final ObjectMapper objectMapper;

    JacksonCatalogEventSerializer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String toJson(Object event) {
        return objectMapper.writeValueAsString(event);
    }
}
