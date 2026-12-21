package com.artauction.catalog.domain;

public interface CatalogEventSerializer {
    String toJson(Object event);
}
