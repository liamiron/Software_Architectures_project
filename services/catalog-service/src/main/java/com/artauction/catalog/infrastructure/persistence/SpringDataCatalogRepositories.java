package com.artauction.catalog.infrastructure.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.artauction.catalog.domain.CatalogAuctionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SpringDataArtworkRepository extends JpaRepository<ArtworkJpaEntity, UUID> {
}

interface SpringDataCatalogAuctionRepository extends JpaRepository<CatalogAuctionJpaEntity, UUID> {
}

interface SpringDataWatchlistRepository extends JpaRepository<WatchlistItemJpaEntity, WatchlistItemJpaEntity.WatchlistId> {

    @Query("""
            SELECT w.id.auctionId FROM WatchlistItemJpaEntity w
            JOIN CatalogAuctionJpaEntity a ON a.id = w.id.auctionId
            WHERE w.id.userId = :userId
              AND a.status = :openStatus
              AND a.endTimeUtc > :nowUtc
            ORDER BY w.createdAtUtc DESC
            """)
    List<UUID> findActiveAuctionIdsByUserId(
            @Param("userId") String userId,
            @Param("openStatus") CatalogAuctionStatus openStatus,
            @Param("nowUtc") Instant nowUtc);
}

interface SpringDataCatalogOutboxRepository extends JpaRepository<CatalogOutboxJpaEntity, UUID> {

    @Query(value = """
            SELECT * FROM outbox_events
            WHERE status = 'PENDING'
            ORDER BY created_at_utc ASC
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<CatalogOutboxJpaEntity> claimPendingBatch(@Param("limit") int limit);
}

interface SpringDataCollectorProfileRepository extends JpaRepository<CollectorProfileJpaEntity, UUID> {
    List<CollectorProfileJpaEntity> findAllByOrderByCreatedAtUtcAsc();
    Optional<CollectorProfileJpaEntity> findByDisplayNameIgnoreCase(String displayName);
}
