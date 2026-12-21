package com.artauction.catalog.api;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.artauction.catalog.application.CatalogService;
import com.artauction.catalog.domain.Artwork;
import com.artauction.catalog.domain.CatalogSearchModels.AuctionSearchPage;
import com.artauction.catalog.domain.CatalogSearchModels.AuctionSearchQuery;
import com.artauction.catalog.domain.CatalogSearchModels.CatalogAuctionItem;
import com.artauction.catalog.domain.CollectorProfile;
import com.artauction.catalog.domain.ObjectStoragePort.StoredObject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** REST API for artworks (MinIO upload/stream), active catalog search/filtering, auction creation, and watchlists. */
@RestController
@RequestMapping("/api")
public class CatalogController {

    private final CatalogService catalogService;

    public CatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @PostMapping(value = "/artworks", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ArtworkResponse> uploadArtwork(
            @RequestPart("file") MultipartFile file,
            @RequestParam("title") String title,
            @RequestParam("artistName") String artistName,
            @RequestParam(name = "artistId", required = false) String artistId,
            @RequestParam(name = "medium", defaultValue = "Oil on Linen") String medium,
            @RequestParam(name = "style", required = false) String style,
            @RequestParam(name = "dimensions", required = false) String dimensions,
            @RequestParam(name = "description", required = false) String description) throws IOException {
        String effectiveArtistId = (artistId == null || artistId.isBlank())
                ? artistName.toLowerCase().replaceAll("[^a-z0-9]+", "-")
                : artistId;
        Artwork saved = catalogService.uploadArtwork(
                null,
                effectiveArtistId,
                artistName,
                title,
                medium,
                style,
                dimensions,
                description,
                file.getOriginalFilename(),
                file.getContentType(),
                file.getBytes());
        return ResponseEntity.status(HttpStatus.CREATED).body(ArtworkResponse.from(saved));
    }

    @GetMapping("/artworks/{artworkId}/image")
    public ResponseEntity<byte[]> getArtworkImage(@PathVariable("artworkId") UUID artworkId) {
        StoredObject stored = catalogService.loadArtworkImage(artworkId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(stored.contentType()))
                .cacheControl(CacheControl.maxAge(java.time.Duration.ofHours(24)).cachePublic())
                .body(stored.bytes());
    }

    @PostMapping("/auctions")
    public ResponseEntity<CatalogAuctionItem> createAuction(@Valid @RequestBody CreateAuctionRequest request) {
        CatalogAuctionItem created = catalogService.createAuction(
                request.auctionId(),
                request.artworkId(),
                request.lotNumber(),
                request.startingPrice(),
                request.reservePrice(),
                request.startTimeUtc(),
                request.endTimeUtc());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/auctions")
    public AuctionSearchPage searchActiveAuctions(
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "style", required = false) String style,
            @RequestParam(name = "minPrice", required = false) BigDecimal minPrice,
            @RequestParam(name = "maxPrice", required = false) BigDecimal maxPrice,
            @RequestParam(name = "closingBefore", required = false) Instant closingBefore,
            @RequestParam(name = "endingSoon", defaultValue = "false") boolean endingSoon,
            @RequestParam(name = "watchlistUserId", required = false) String watchlistUserId,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        AuctionSearchQuery query = new AuctionSearchQuery(
                q, style, minPrice, maxPrice, closingBefore, endingSoon, watchlistUserId, page, size);
        return catalogService.searchActiveAuctions(query);
    }

    @GetMapping("/catalog/auctions/{auctionId}")
    public CatalogAuctionItem getCatalogAuction(@PathVariable("auctionId") UUID auctionId) {
        return catalogService.getCatalogAuction(auctionId);
    }

    @GetMapping("/watchlist")
    public WatchlistResponse getWatchlist(@RequestParam("userId") String userId) {
        return new WatchlistResponse(catalogService.getWatchlist(userId));
    }

    @PostMapping("/watchlist/{auctionId}")
    public ResponseEntity<Void> addToWatchlist(
            @PathVariable("auctionId") UUID auctionId,
            @RequestParam("userId") String userId) {
        catalogService.addToWatchlist(userId, auctionId);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @DeleteMapping("/watchlist/{auctionId}")
    public ResponseEntity<Void> removeFromWatchlist(
            @PathVariable("auctionId") UUID auctionId,
            @RequestParam("userId") String userId) {
        catalogService.removeFromWatchlist(userId, auctionId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/profiles")
    public List<CollectorProfile> listProfiles() {
        return catalogService.listProfiles();
    }

    @PostMapping("/profiles")
    public ResponseEntity<CollectorProfile> createProfile(@RequestBody CreateProfileRequest request) {
        CollectorProfile profile = catalogService.createOrGetProfile(request != null ? request.displayName() : null);
        return ResponseEntity.status(HttpStatus.CREATED).body(profile);
    }

    public record CreateProfileRequest(String displayName) {}

    public record ArtworkResponse(
            UUID artworkId,
            String artistId,
            String artistName,
            String title,
            String medium,
            String style,
            String dimensions,
            String description,
            String imageUrl,
            long sizeBytes) {
        static ArtworkResponse from(Artwork a) {
            return new ArtworkResponse(
                    a.id(), a.artistId(), a.artistName(), a.title(), a.medium(),
                    a.style(), a.dimensions(), a.description(), a.imageUrl(), a.sizeBytes());
        }
    }

    public record CreateAuctionRequest(
            UUID auctionId,
            @NotNull UUID artworkId,
            String lotNumber,
            @NotNull @DecimalMin("0.01") BigDecimal startingPrice,
            @NotNull @DecimalMin("0.00") BigDecimal reservePrice,
            Instant startTimeUtc,
            @NotNull Instant endTimeUtc) {}

    public record WatchlistResponse(List<UUID> auctionIds) {}
}
