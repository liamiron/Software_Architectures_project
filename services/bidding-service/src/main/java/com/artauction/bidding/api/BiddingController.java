package com.artauction.bidding.api;

import java.util.List;
import java.util.UUID;

import com.artauction.bidding.application.BiddingService;
import com.artauction.bidding.domain.Auction;
import com.artauction.bidding.domain.BidPlacedResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auctions")
@Tag(name = "Bidding", description = "Place bids and inspect live auction state & chronological bid history")
public class BiddingController {

    private final BiddingService biddingService;

    public BiddingController(BiddingService biddingService) {
        this.biddingService = biddingService;
    }

    @PostMapping("/{auctionId}/bids")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Place a bid", description = "Atomically locks the auction row, validates server-side UTC window and amount > currentPrice, and records the bid.")
    public PlaceBidResponse placeBid(@PathVariable UUID auctionId, @Valid @RequestBody PlaceBidRequest request) {
        BidPlacedResult result = biddingService.placeBid(auctionId, request.bidderId(), request.amount());
        return PlaceBidResponse.from(result);
    }

    @GetMapping("/{auctionId}")
    @Operation(summary = "Get auction state", description = "Returns current highest price, bidder, bid count, status, and server UTC time.")
    public AuctionStateResponse getAuction(@PathVariable UUID auctionId) {
        Auction auction = biddingService.getAuction(auctionId);
        return AuctionStateResponse.from(auction, biddingService.currentServerTimeUtc());
    }

    @GetMapping("/{auctionId}/bids")
    @Operation(summary = "Get bid history", description = "Returns all accepted bids for an auction in strict chronological sequence order.")
    public List<BidResponse> getBidHistory(@PathVariable UUID auctionId) {
        return biddingService.getBidHistory(auctionId).stream()
                .map(BidResponse::from)
                .toList();
    }
}
