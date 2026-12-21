package com.artauction.bidding.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.artauction.bidding.domain.Auction;
import com.artauction.bidding.domain.AuctionAlreadyExistsException;
import com.artauction.bidding.domain.AuctionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registers auctions in bidding-service.
 *
 * <p>In Milestone 2 this is invoked by the temporary internal seeding endpoint; in Milestone 7
 * the {@code auction.created} RabbitMQ consumer will invoke the exact same method.
 */
@Service
public class AuctionManagementService {

    private final AuctionRepository auctionRepository;

    public AuctionManagementService(AuctionRepository auctionRepository) {
        this.auctionRepository = auctionRepository;
    }

    @Transactional
    public Auction registerAuction(
            UUID auctionId,
            String artistId,
            BigDecimal startingPrice,
            BigDecimal reservePrice,
            Instant startTimeUtc,
            Instant endTimeUtc) {
        if (auctionRepository.existsById(auctionId)) {
            throw new AuctionAlreadyExistsException(auctionId);
        }
        Auction auction = Auction.openNew(auctionId, artistId, startingPrice, reservePrice, startTimeUtc, endTimeUtc);
        return auctionRepository.save(auction);
    }

    /** Idempotent entry point invoked by the {@code auction.created} RabbitMQ consumer. */
    @Transactional
    public boolean registerAuctionIfAbsent(
            UUID auctionId,
            String artistId,
            BigDecimal startingPrice,
            BigDecimal reservePrice,
            Instant startTimeUtc,
            Instant endTimeUtc) {
        if (auctionRepository.existsById(auctionId)) {
            return false;
        }
        Auction auction = Auction.openNew(auctionId, artistId, startingPrice, reservePrice, startTimeUtc, endTimeUtc);
        auctionRepository.save(auction);
        return true;
    }
}
