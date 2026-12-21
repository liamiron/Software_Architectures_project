package com.artauction.catalog.infrastructure.persistence;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.artauction.catalog.domain.Artwork;
import com.artauction.catalog.domain.CatalogAuction;
import com.artauction.catalog.domain.CatalogAuctionRepository;
import com.artauction.catalog.domain.CatalogAuctionStatus;
import com.artauction.catalog.domain.CatalogOutboxRepository;
import com.artauction.catalog.domain.CatalogSearchModels.AuctionSearchPage;
import com.artauction.catalog.domain.CatalogSearchModels.AuctionSearchQuery;
import com.artauction.catalog.domain.CatalogSearchModels.CatalogAuctionItem;
import com.artauction.catalog.domain.OutboxEvent;
import com.artauction.catalog.domain.WatchlistRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.springframework.stereotype.Repository;

@Repository
class JpaCatalogRepositories implements
        CatalogAuctionRepository,
        WatchlistRepository,
        CatalogOutboxRepository {

    private static final Duration ENDING_SOON_WINDOW = Duration.ofMinutes(30);

    private final SpringDataArtworkRepository artworkJpa;
    private final SpringDataCatalogAuctionRepository auctionJpa;
    private final SpringDataWatchlistRepository watchlistJpa;
    private final SpringDataCatalogOutboxRepository outboxJpa;
    private final EntityManager entityManager;

    JpaCatalogRepositories(
            SpringDataArtworkRepository artworkJpa,
            SpringDataCatalogAuctionRepository auctionJpa,
            SpringDataWatchlistRepository watchlistJpa,
            SpringDataCatalogOutboxRepository outboxJpa,
            EntityManager entityManager) {
        this.artworkJpa = artworkJpa;
        this.auctionJpa = auctionJpa;
        this.watchlistJpa = watchlistJpa;
        this.outboxJpa = outboxJpa;
        this.entityManager = entityManager;
    }

    @Override
    public CatalogAuction save(CatalogAuction auction) {
        return auctionJpa.saveAndFlush(CatalogAuctionJpaEntity.fromDomain(auction)).toDomain();
    }

    @Override
    public Optional<CatalogAuction> findById(UUID id) {
        return auctionJpa.findById(id).map(CatalogAuctionJpaEntity::toDomain);
    }

    @Override
    public boolean existsById(UUID id) {
        return auctionJpa.existsById(id);
    }

    @Override
    public Optional<CatalogAuctionItem> findItemById(UUID id) {
        return auctionJpa.findById(id)
                .flatMap(a -> artworkJpa.findById(a.toDomain().getArtworkId())
                        .map(art -> CatalogAuctionItem.of(a.toDomain(), art.toDomain())));
    }

    @Override
    public long count() {
        return auctionJpa.count();
    }

    @Override
    public AuctionSearchPage searchActiveAuctions(AuctionSearchQuery query, Instant serverNowUtc) {
        StringBuilder where = new StringBuilder(
                " WHERE a.status = :openStatus AND a.endTimeUtc > :nowUtc");
        Map<String, Object> params = new HashMap<>();
        params.put("openStatus", CatalogAuctionStatus.OPEN);
        params.put("nowUtc", serverNowUtc);

        if (query.q() != null) {
            where.append("""
                     AND (LOWER(art.title) LIKE :q
                          OR LOWER(art.artistName) LIKE :q
                          OR LOWER(art.medium) LIKE :q
                          OR LOWER(art.style) LIKE :q)
                    """);
            params.put("q", "%" + query.q().toLowerCase() + "%");
        }
        if (query.style() != null) {
            where.append(" AND (LOWER(art.style) LIKE :style OR LOWER(art.medium) LIKE :style)");
            params.put("style", "%" + query.style().toLowerCase() + "%");
        }
        if (query.minPrice() != null) {
            where.append(" AND a.currentPrice >= :minPrice");
            params.put("minPrice", query.minPrice());
        }
        if (query.maxPrice() != null) {
            where.append(" AND a.currentPrice <= :maxPrice");
            params.put("maxPrice", query.maxPrice());
        }
        Instant closingLimit = query.closingBeforeUtc();
        if (query.endingSoon()) {
            Instant soonLimit = serverNowUtc.plus(ENDING_SOON_WINDOW);
            closingLimit = (closingLimit == null || soonLimit.isBefore(closingLimit)) ? soonLimit : closingLimit;
        }
        if (closingLimit != null) {
            where.append(" AND a.endTimeUtc <= :closingBefore");
            params.put("closingBefore", closingLimit);
        }
        if (query.watchlistUserId() != null) {
            where.append("""
                     AND EXISTS (
                         SELECT 1 FROM WatchlistItemJpaEntity w
                         WHERE w.id.userId = :watchlistUser AND w.id.auctionId = a.id
                     )
                    """);
            params.put("watchlistUser", query.watchlistUserId());
        }

        String fromJoin = " FROM CatalogAuctionJpaEntity a JOIN ArtworkJpaEntity art ON art.id = a.artworkId";

        TypedQuery<Long> countQuery = entityManager.createQuery("SELECT COUNT(a.id)" + fromJoin + where, Long.class);
        params.forEach(countQuery::setParameter);
        long totalElements = countQuery.getSingleResult();

        TypedQuery<Object[]> dataQuery = entityManager.createQuery(
                "SELECT a, art" + fromJoin + where + " ORDER BY a.endTimeUtc ASC", Object[].class);
        params.forEach(dataQuery::setParameter);
        dataQuery.setFirstResult(query.page() * query.size());
        dataQuery.setMaxResults(query.size());

        List<Object[]> rows = dataQuery.getResultList();
        List<CatalogAuctionItem> items = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            CatalogAuction auction = ((CatalogAuctionJpaEntity) row[0]).toDomain();
            Artwork artwork = ((ArtworkJpaEntity) row[1]).toDomain();
            items.add(CatalogAuctionItem.of(auction, artwork));
        }

        int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / query.size());
        return new AuctionSearchPage(items, query.page(), query.size(), totalElements, totalPages, serverNowUtc);
    }

    @Override
    public void add(String userId, UUID auctionId, Instant nowUtc) {
        WatchlistItemJpaEntity.WatchlistId id = new WatchlistItemJpaEntity.WatchlistId(userId, auctionId);
        if (!watchlistJpa.existsById(id)) {
            watchlistJpa.saveAndFlush(new WatchlistItemJpaEntity(userId, auctionId, nowUtc));
        }
    }

    @Override
    public void remove(String userId, UUID auctionId) {
        WatchlistItemJpaEntity.WatchlistId id = new WatchlistItemJpaEntity.WatchlistId(userId, auctionId);
        if (watchlistJpa.existsById(id)) {
            watchlistJpa.deleteById(id);
            watchlistJpa.flush();
        }
    }

    @Override
    public List<UUID> findActiveAuctionIdsByUser(String userId, Instant serverNowUtc) {
        return watchlistJpa.findActiveAuctionIdsByUserId(userId, CatalogAuctionStatus.OPEN, serverNowUtc);
    }

    @Override
    public OutboxEvent save(OutboxEvent event) {
        return outboxJpa.saveAndFlush(CatalogOutboxJpaEntity.fromDomain(event)).toDomain();
    }

    @Override
    public List<OutboxEvent> claimPendingBatch(int limit) {
        return outboxJpa.claimPendingBatch(limit).stream()
                .map(CatalogOutboxJpaEntity::toDomain)
                .toList();
    }
}
