package com.artauction.catalog.domain;

public interface CatalogEventPublisher {
    void publishConfirmed(OutboxEvent event);
}
