package com.artauction.catalog.infrastructure.seed;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.artauction.catalog.application.CatalogService;
import com.artauction.catalog.domain.CatalogAuctionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Seeds the 4 curated MUNA gallery paintings into MinIO + {@code catalog_db} and emits
 * {@code auction.created} on first boot so the platform opens with live artwork out of the box
 * (including a 60-day anchor lot so the catalog is never empty).
 */
@Component
class CuratedGallerySeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CuratedGallerySeeder.class);

    private record SeedLot(
            UUID artworkId,
            UUID auctionId,
            String lotNumber,
            String title,
            String artistId,
            String artistName,
            String medium,
            String style,
            String dimensions,
            String description,
            String resourceFile,
            BigDecimal startingPrice,
            BigDecimal reservePrice,
            Duration duration) {}

    private static final List<SeedLot> LOTS = List.of(
            new SeedLot(
                    UUID.fromString("11111111-1111-4111-8111-111111111101"),
                    UUID.fromString("c1000001-0000-4000-8000-000000000001"),
                    "LOT 01",
                    "Solstice Over Ochre Hills",
                    "elena-rostova",
                    "Elena Rostova",
                    "Oil on Linen",
                    "Impressionist Oil",
                    "36 × 48 in",
                    "Original palette-knife oil painting on heavyweight Belgian linen, hand-signed and shipped directly from the artist's studio.",
                    "solstice-ochre-hills.jpg",
                    new BigDecimal("1400.00"),
                    new BigDecimal("1450.00"),
                    Duration.ofMinutes(25)),
            new SeedLot(
                    UUID.fromString("11111111-1111-4111-8111-111111111102"),
                    UUID.fromString("c1000001-0000-4000-8000-000000000002"),
                    "LOT 02",
                    "Morning Harbor Mist",
                    "marcus-vance",
                    "Marcus Vance",
                    "Acrylic on Canvas",
                    "Coastal Acrylic",
                    "24 × 32 in",
                    "Atmospheric coastal harbor study layered in translucent slate-teal glazes and warm morning light.",
                    "morning-harbor-mist.jpg",
                    new BigDecimal("980.00"),
                    new BigDecimal("1100.00"),
                    Duration.ofHours(2)),
            new SeedLot(
                    UUID.fromString("11111111-1111-4111-8111-111111111103"),
                    UUID.fromString("c1000001-0000-4000-8000-000000000003"),
                    "LOT 03",
                    "Wild Poppies in Stoneware",
                    "clara-haddad",
                    "Clara Haddad",
                    "Oil on Linen",
                    "Botanical Oil",
                    "20 × 24 in",
                    "Expressive botanical still life of terracotta poppies arranged in a hand-thrown stoneware vessel.",
                    "wild-poppies-stoneware.jpg",
                    new BigDecimal("1120.00"),
                    new BigDecimal("1250.00"),
                    Duration.ofHours(6)),
            new SeedLot(
                    UUID.fromString("11111111-1111-4111-8111-111111111104"),
                    UUID.fromString("c1000001-0000-4000-8000-000000000004"),
                    "LOT 04",
                    "Courtyard in Late Sun",
                    "mateo-silva",
                    "Mateo Silva",
                    "Oil on Canvas",
                    "Mediterranean Oil",
                    "30 × 40 in",
                    "Sun-drenched Mediterranean stone courtyard filled with terracotta planters and dappled golden shadows.",
                    "courtyard-late-sun.jpg",
                    new BigDecimal("2350.00"),
                    new BigDecimal("2500.00"),
                    Duration.ofDays(60)));

    private final CatalogAuctionRepository auctionRepository;
    private final CatalogService catalogService;
    private final Clock clock;
    private final boolean enabled;

    CuratedGallerySeeder(
            CatalogAuctionRepository auctionRepository,
            CatalogService catalogService,
            Clock clock,
            @Value("${catalog.seed.enabled:true}") boolean enabled) {
        this.auctionRepository = auctionRepository;
        this.catalogService = catalogService;
        this.clock = clock;
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled || auctionRepository.count() > 0) {
            return;
        }
        Instant now = clock.instant();
        for (SeedLot lot : LOTS) {
            try {
                ClassPathResource resource = new ClassPathResource("seed-artworks/" + lot.resourceFile());
                if (!resource.exists()) {
                    continue;
                }
                byte[] bytes = resource.getContentAsByteArray();
                catalogService.uploadArtwork(
                        lot.artworkId(),
                        lot.artistId(),
                        lot.artistName(),
                        lot.title(),
                        lot.medium(),
                        lot.style(),
                        lot.dimensions(),
                        lot.description(),
                        lot.resourceFile(),
                        "image/jpeg",
                        bytes);
                catalogService.createAuction(
                        lot.auctionId(),
                        lot.artworkId(),
                        lot.lotNumber(),
                        lot.startingPrice(),
                        lot.reservePrice(),
                        now.minusSeconds(5),
                        now.plus(lot.duration()));
                log.info("Seeded curated lot {} ({}) into MinIO and catalog_db", lot.lotNumber(), lot.title());
            } catch (Exception ex) {
                log.warn("Could not seed curated lot {}: {}", lot.lotNumber(), ex.getMessage());
            }
        }
    }
}
