package com.artauction.catalog.application;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import com.artauction.catalog.domain.Artwork;
import com.artauction.catalog.domain.ArtworkRepository;
import com.artauction.catalog.domain.CatalogAuction;
import com.artauction.catalog.domain.CatalogAuctionRepository;
import com.artauction.catalog.domain.CatalogCachePort;
import com.artauction.catalog.domain.CatalogEventSerializer;
import com.artauction.catalog.domain.CatalogEvents;
import com.artauction.catalog.domain.CatalogEvents.AuctionClosedPayload;
import com.artauction.catalog.domain.CatalogEvents.AuctionCreatedEvent;
import com.artauction.catalog.domain.CatalogEvents.BidPlacedPayload;
import com.artauction.catalog.domain.CatalogNotFoundException;
import com.artauction.catalog.domain.CatalogOutboxRepository;
import com.artauction.catalog.domain.CatalogSearchModels.AuctionSearchPage;
import com.artauction.catalog.domain.CatalogSearchModels.AuctionSearchQuery;
import com.artauction.catalog.domain.CatalogSearchModels.CatalogAuctionItem;
import com.artauction.catalog.domain.CollectorProfile;
import com.artauction.catalog.domain.CollectorProfileRepository;
import com.artauction.catalog.domain.ObjectStoragePort;
import com.artauction.catalog.domain.ObjectStoragePort.StoredObject;
import com.artauction.catalog.domain.OutboxEvent;
import com.artauction.catalog.domain.WatchlistRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Core catalog use cases: high-res artwork upload to object storage (MinIO), auction creation
 * with transactional outbox ({@code auction.created}), server-side active-only search/filtering
 * backed by Redis read cache, watchlist persistence, and async bid/close projection sync.
 */
@Service
public class CatalogService {

    private final ArtworkRepository artworkRepository;
    private final CatalogAuctionRepository auctionRepository;
    private final WatchlistRepository watchlistRepository;
    private final CollectorProfileRepository profileRepository;
    private final CatalogOutboxRepository outboxRepository;
    private final ObjectStoragePort objectStorage;
    private final CatalogCachePort catalogCache;
    private final CatalogEventSerializer eventSerializer;
    private final Clock clock;

    public CatalogService(
            ArtworkRepository artworkRepository,
            CatalogAuctionRepository auctionRepository,
            WatchlistRepository watchlistRepository,
            CollectorProfileRepository profileRepository,
            CatalogOutboxRepository outboxRepository,
            ObjectStoragePort objectStorage,
            CatalogCachePort catalogCache,
            CatalogEventSerializer eventSerializer,
            Clock clock) {
        this.artworkRepository = artworkRepository;
        this.auctionRepository = auctionRepository;
        this.watchlistRepository = watchlistRepository;
        this.profileRepository = profileRepository;
        this.outboxRepository = outboxRepository;
        this.objectStorage = objectStorage;
        this.catalogCache = catalogCache;
        this.eventSerializer = eventSerializer;
        this.clock = clock;
    }

    @Transactional
    public Artwork uploadArtwork(
            UUID preferredId,
            String artistId,
            String artistName,
            String title,
            String medium,
            String style,
            String dimensions,
            String description,
            String originalFilename,
            String contentType,
            byte[] imageBytes) {
        if (imageBytes == null || imageBytes.length == 0) {
            throw new IllegalArgumentException("Artwork image file must not be empty");
        }
        String resolvedContentType = (contentType == null || contentType.isBlank())
                ? "image/jpeg"
                : contentType.trim();
        if (!resolvedContentType.startsWith("image/")) {
            throw new IllegalArgumentException("Only image/* files are supported (got: " + resolvedContentType + ")");
        }

        UUID artworkId = preferredId != null ? preferredId : UUID.randomUUID();
        String safeFile = sanitizeFilename(originalFilename);
        String objectKey = "artworks/" + artworkId + "/" + safeFile;

        objectStorage.putObject(objectKey, new ByteArrayInputStream(imageBytes), imageBytes.length, resolvedContentType);

        Artwork artwork = new Artwork(
                artworkId,
                artistId,
                artistName,
                title,
                medium,
                style,
                dimensions,
                description,
                objectKey,
                resolvedContentType,
                imageBytes.length,
                clock.instant());
        return artworkRepository.save(artwork);
    }

    @Transactional(readOnly = true)
    public StoredObject loadArtworkImage(UUID artworkId) {
        Artwork artwork = artworkRepository.findById(artworkId)
                .orElseThrow(() -> new CatalogNotFoundException("Artwork not found: " + artworkId));
        return objectStorage.getObject(artwork.objectKey())
                .orElseThrow(() -> new CatalogNotFoundException("Image object not found for artwork: " + artworkId));
    }

    @Transactional
    public CatalogAuctionItem createAuction(
            UUID preferredAuctionId,
            UUID artworkId,
            String lotNumber,
            BigDecimal startingPrice,
            BigDecimal reservePrice,
            Instant startTimeUtc,
            Instant endTimeUtc) {
        Artwork artwork = artworkRepository.findById(artworkId)
                .orElseThrow(() -> new CatalogNotFoundException("Artwork not found: " + artworkId));

        Instant nowUtc = clock.instant();
        Instant effectiveStart = startTimeUtc != null ? startTimeUtc : nowUtc;
        UUID auctionId = preferredAuctionId != null ? preferredAuctionId : UUID.randomUUID();
        String effectiveLot = (lotNumber != null && !lotNumber.isBlank())
                ? lotNumber.trim()
                : String.format("LOT %02d", auctionRepository.count() + 1);

        CatalogAuction auction = CatalogAuction.openNew(
                auctionId,
                artwork.id(),
                effectiveLot,
                artwork.artistId(),
                startingPrice,
                reservePrice,
                effectiveStart,
                endTimeUtc,
                nowUtc);
        CatalogAuction saved = auctionRepository.save(auction);

        AuctionCreatedEvent event = new AuctionCreatedEvent(
                saved.getId(),
                saved.getArtistId(),
                saved.getStartingPrice(),
                saved.getReservePrice(),
                saved.getStartTimeUtc(),
                saved.getEndTimeUtc());
        outboxRepository.save(OutboxEvent.pending(
                saved.getId(), CatalogEvents.AUCTION_CREATED, eventSerializer.toJson(event), nowUtc));

        evictCacheAfterCommit();
        return CatalogAuctionItem.of(saved, artwork);
    }

    /**
     * Server-side active-only search, filter, and pagination backed by Redis read cache.
     * Closed or expired auctions are filtered out at the database layer before returning.
     */
    @Transactional(readOnly = true)
    public AuctionSearchPage searchActiveAuctions(AuctionSearchQuery query) {
        Instant nowUtc = clock.instant();
        return catalogCache.get(query)
                .map(cached -> new AuctionSearchPage(
                        cached.items(), cached.page(), cached.size(),
                        cached.totalElements(), cached.totalPages(), nowUtc))
                .orElseGet(() -> {
                    AuctionSearchPage fresh = auctionRepository.searchActiveAuctions(query, nowUtc);
                    catalogCache.put(query, fresh);
                    return fresh;
                });
    }

    @Transactional(readOnly = true)
    public CatalogAuctionItem getCatalogAuction(UUID auctionId) {
        return auctionRepository.findItemById(auctionId)
                .orElseThrow(() -> new CatalogNotFoundException("Catalog auction not found: " + auctionId));
    }

    @Transactional
    public void handleBidPlaced(BidPlacedPayload event) {
        Objects.requireNonNull(event, "event must not be null");
        auctionRepository.findById(event.auctionId()).ifPresent(auction -> {
            if (auction.applyBidPlaced(event.bidderId(), event.amount(), event.endTimeUtc())) {
                auctionRepository.save(auction);
                evictCacheAfterCommit();
            }
        });
    }

    @Transactional
    public void handleAuctionClosed(AuctionClosedPayload event) {
        Objects.requireNonNull(event, "event must not be null");
        auctionRepository.findById(event.auctionId()).ifPresent(auction -> {
            if (auction.applyClosed(event.winnerId(), event.finalPrice())) {
                auctionRepository.save(auction);
                evictCacheAfterCommit();
            }
        });
    }

    @Transactional(readOnly = true)
    public List<UUID> getWatchlist(String userId) {
        return watchlistRepository.findActiveAuctionIdsByUser(requireUserId(userId), clock.instant());
    }

    @Transactional
    public void addToWatchlist(String userId, UUID auctionId) {
        String normalizedUser = requireUserId(userId);
        if (!auctionRepository.existsById(auctionId)) {
            throw new CatalogNotFoundException("Auction not found: " + auctionId);
        }
        watchlistRepository.add(normalizedUser, auctionId, clock.instant());
        evictCacheAfterCommit();
    }

    @Transactional
    public void removeFromWatchlist(String userId, UUID auctionId) {
        watchlistRepository.remove(requireUserId(userId), auctionId);
        evictCacheAfterCommit();
    }

    @Transactional(readOnly = true)
    public List<CollectorProfile> listProfiles() {
        return profileRepository.findAllOrdered();
    }

    @Transactional
    public CollectorProfile createOrGetProfile(String displayName) {
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("displayName must not be blank");
        }
        String normalized = displayName.trim();
        return profileRepository.findByDisplayNameIgnoreCase(normalized)
                .orElseGet(() -> profileRepository.save(
                        new CollectorProfile(UUID.randomUUID(), normalized, clock.instant())));
    }

    private void evictCacheAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    catalogCache.evictAll();
                }
            });
        } else {
            catalogCache.evictAll();
        }
    }

    private static String sanitizeFilename(String name) {
        if (name == null || name.isBlank()) {
            return "artwork.jpg";
        }
        String clean = name.replaceAll("[^a-zA-Z0-9._-]", "_");
        return clean.isBlank() ? "artwork.jpg" : clean;
    }

    private static String requireUserId(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        return userId.trim();
    }
}
