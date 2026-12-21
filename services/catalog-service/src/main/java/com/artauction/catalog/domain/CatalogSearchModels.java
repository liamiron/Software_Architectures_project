package com.artauction.catalog.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Server-side search/filter query + paged response models for {@code GET /api/auctions}. */
public final class CatalogSearchModels {

    private CatalogSearchModels() {
    }

    public record AuctionSearchQuery(
            String q,
            String style,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            Instant closingBeforeUtc,
            boolean endingSoon,
            String watchlistUserId,
            int page,
            int size) {

        public AuctionSearchQuery {
            q = (q == null || q.isBlank()) ? null : q.trim();
            style = (style == null || style.isBlank()) ? null : style.trim();
            watchlistUserId = (watchlistUserId == null || watchlistUserId.isBlank()) ? null : watchlistUserId.trim();
            page = Math.max(0, page);
            size = Math.max(1, Math.min(size, 50));
        }
    }

    public record CatalogAuctionItem(
            UUID auctionId,
            UUID artworkId,
            String lotNumber,
            String title,
            String artistId,
            String artistName,
            String medium,
            String style,
            String dimensions,
            String description,
            String imageUrl,
            BigDecimal startingPrice,
            BigDecimal reservePrice,
            BigDecimal currentPrice,
            String highestBidderId,
            int bidCount,
            CatalogAuctionStatus status,
            Instant startTimeUtc,
            Instant endTimeUtc) {

        public static CatalogAuctionItem of(CatalogAuction auction, Artwork artwork) {
            return new CatalogAuctionItem(
                    auction.getId(),
                    artwork.id(),
                    auction.getLotNumber(),
                    artwork.title(),
                    auction.getArtistId(),
                    artwork.artistName(),
                    artwork.medium(),
                    artwork.style(),
                    artwork.dimensions(),
                    artwork.description(),
                    artwork.imageUrl(),
                    auction.getStartingPrice(),
                    auction.getReservePrice(),
                    auction.getCurrentPrice(),
                    auction.getHighestBidderId(),
                    auction.getBidCount(),
                    auction.getStatus(),
                    auction.getStartTimeUtc(),
                    auction.getEndTimeUtc());
        }
    }

    public record AuctionSearchPage(
            List<CatalogAuctionItem> items,
            int page,
            int size,
            long totalElements,
            int totalPages,
            Instant serverTimeUtc) {
    }
}
