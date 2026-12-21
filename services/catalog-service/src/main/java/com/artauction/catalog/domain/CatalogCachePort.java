package com.artauction.catalog.domain;

import java.util.Optional;

import com.artauction.catalog.domain.CatalogSearchModels.AuctionSearchPage;
import com.artauction.catalog.domain.CatalogSearchModels.AuctionSearchQuery;

/** Read-cache port (Redis) for {@code < 500ms} catalog search/browsing, invalidated on updates. */
public interface CatalogCachePort {
    Optional<AuctionSearchPage> get(AuctionSearchQuery query);
    void put(AuctionSearchQuery query, AuctionSearchPage page);
    void evictAll();
}
