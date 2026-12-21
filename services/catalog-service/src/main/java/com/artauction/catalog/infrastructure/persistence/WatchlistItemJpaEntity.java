package com.artauction.catalog.infrastructure.persistence;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "watchlist_items")
class WatchlistItemJpaEntity {

    @EmbeddedId
    private WatchlistId id;

    @Column(name = "created_at_utc", nullable = false)
    private Instant createdAtUtc;

    protected WatchlistItemJpaEntity() {}

    WatchlistItemJpaEntity(String userId, UUID auctionId, Instant createdAtUtc) {
        this.id = new WatchlistId(userId, auctionId);
        this.createdAtUtc = createdAtUtc;
    }

    UUID getAuctionId() {
        return id.auctionId;
    }

    @Embeddable
    static class WatchlistId implements Serializable {
        @Column(name = "user_id", nullable = false, length = 120)
        private String userId;

        @Column(name = "auction_id", nullable = false)
        private UUID auctionId;

        protected WatchlistId() {}

        WatchlistId(String userId, UUID auctionId) {
            this.userId = userId;
            this.auctionId = auctionId;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof WatchlistId that)) return false;
            return Objects.equals(userId, that.userId) && Objects.equals(auctionId, that.auctionId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(userId, auctionId);
        }
    }
}
