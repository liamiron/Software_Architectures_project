package com.artauction.catalog.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.artauction.catalog.domain.CatalogSearchModels.AuctionSearchPage;
import com.artauction.catalog.domain.CatalogSearchModels.AuctionSearchQuery;
import com.artauction.catalog.domain.CatalogSearchModels.CatalogAuctionItem;

public interface CatalogAuctionRepository {
    CatalogAuction save(CatalogAuction auction);
    Optional<CatalogAuction> findById(UUID id);
    Optional<CatalogAuctionItem> findItemById(UUID id);
    boolean existsById(UUID id);
    long count();
    AuctionSearchPage searchActiveAuctions(AuctionSearchQuery query, Instant serverNowUtc);
}
