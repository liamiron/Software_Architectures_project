package com.artauction.catalog.infrastructure.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SpringDataArtworkRepository extends JpaRepository<ArtworkJpaEntity, UUID> {
}

interface SpringDataCatalogAuctionRepository extends JpaRepository<CatalogAuctionJpaEntity, UUID> {
}

interface SpringDataWatchlistRepository extends JpaRepository<WatchlistItemJpaEntity, WatchlistItemJpaEntity.WatchlistId> {

    @Query("SELECT w.id.auctionId FROM WatchlistItemJpaEntity w WHERE w.id.userId = :userId ORDER BY w.createdAtUtc DESC")
    List<UUID> findAuctionIdsByUserId(@Param("userId") String userId);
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
