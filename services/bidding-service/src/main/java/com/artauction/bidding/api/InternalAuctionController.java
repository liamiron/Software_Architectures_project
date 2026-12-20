package com.artauction.bidding.api;

import java.util.UUID;

import com.artauction.bidding.application.AuctionManagementService;
import com.artauction.bidding.application.BiddingService;
import com.artauction.bidding.domain.Auction;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Temporary internal endpoint for seeding auctions into bidding-service during Milestones 2–7.
 * Replaced by the {@code auction.created} RabbitMQ consumer in Milestone 8.
 * Never routed through api-gateway.
 */
@RestController
@RequestMapping("/api/internal/auctions")
@Tag(name = "Internal (Dev/Test Seeding)", description = "Temporary auction seeding until catalog-service publishes auction.created (M8). Accessible on port 8082 only, blocked on api-gateway.")
public class InternalAuctionController {

    private final AuctionManagementService auctionManagementService;
    private final BiddingService biddingService;

    public InternalAuctionController(
            AuctionManagementService auctionManagementService,
            BiddingService biddingService) {
        this.auctionManagementService = auctionManagementService;
        this.biddingService = biddingService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Seed a test auction", description = "Creates an OPEN auction in bidding-service for manual testing. Omit auctionId to auto-generate a UUID.")
    public AuctionStateResponse seedAuction(@Valid @RequestBody SeedAuctionRequest request) {
        UUID auctionId = request.auctionId() != null ? request.auctionId() : UUID.randomUUID();
        Auction auction = auctionManagementService.registerAuction(
                auctionId,
                request.artistId(),
                request.startingPrice(),
                request.reservePrice(),
                request.startTimeUtc(),
                request.endTimeUtc());
        return AuctionStateResponse.from(auction, biddingService.currentServerTimeUtc());
    }
}
