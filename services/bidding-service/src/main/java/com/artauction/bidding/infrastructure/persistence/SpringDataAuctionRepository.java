package com.artauction.bidding.infrastructure.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SpringDataAuctionRepository extends JpaRepository<AuctionJpaEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM AuctionJpaEntity a WHERE a.id = :id")
    Optional<AuctionJpaEntity> findByIdForUpdate(@Param("id") UUID id);

    @Query(value = """
            SELECT * FROM auctions
            WHERE status = 'OPEN'
              AND ending_soon_notified = FALSE
              AND end_time_utc > :nowUtc
              AND end_time_utc <= :thresholdUtc
            ORDER BY end_time_utc ASC
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<AuctionJpaEntity> findEndingSoonForUpdateSkipLocked(
            @Param("nowUtc") Instant nowUtc,
            @Param("thresholdUtc") Instant thresholdUtc,
            @Param("limit") int limit);

    @Query(value = """
            SELECT * FROM auctions
            WHERE status = 'OPEN'
              AND end_time_utc <= :nowUtc
            ORDER BY end_time_utc ASC
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<AuctionJpaEntity> findExpiredOpenForUpdateSkipLocked(
            @Param("nowUtc") Instant nowUtc,
            @Param("limit") int limit);
}
