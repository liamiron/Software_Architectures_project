package com.artauction.bidding.infrastructure.messaging;

import com.artauction.bidding.domain.EventSerializer;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
class JacksonEventSerializer implements EventSerializer {

    private final ObjectMapper objectMapper;

    JacksonEventSerializer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String toJson(Object event) {
        return objectMapper.writeValueAsString(event);
    }
}
