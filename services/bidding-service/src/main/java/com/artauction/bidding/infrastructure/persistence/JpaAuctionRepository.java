package com.artauction.bidding.infrastructure.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.artauction.bidding.domain.Auction;
import com.artauction.bidding.domain.AuctionRepository;
import org.springframework.stereotype.Repository;

@Repository
class JpaAuctionRepository implements AuctionRepository {

    private final SpringDataAuctionRepository delegate;

    JpaAuctionRepository(SpringDataAuctionRepository delegate) {
        this.delegate = delegate;
    }

    @Override
    public Optional<Auction> findById(UUID auctionId) {
        return delegate.findById(auctionId).map(AuctionJpaEntity::toDomain);
    }

    @Override
    public Optional<Auction> findByIdForUpdate(UUID auctionId) {
        return delegate.findByIdForUpdate(auctionId).map(AuctionJpaEntity::toDomain);
    }

    @Override
    public List<Auction> findEndingSoonForUpdateSkipLocked(Instant nowUtc, Instant thresholdUtc, int limit) {
        return delegate.findEndingSoonForUpdateSkipLocked(nowUtc, thresholdUtc, limit)
                .stream()
                .map(AuctionJpaEntity::toDomain)
                .toList();
    }

    @Override
    public List<Auction> findExpiredOpenForUpdateSkipLocked(Instant nowUtc, int limit) {
        return delegate.findExpiredOpenForUpdateSkipLocked(nowUtc, limit)
                .stream()
                .map(AuctionJpaEntity::toDomain)
                .toList();
    }

    @Override
    public boolean existsById(UUID auctionId) {
        return delegate.existsById(auctionId);
    }

    @Override
    public Auction save(Auction auction) {
        return delegate.saveAndFlush(AuctionJpaEntity.fromDomain(auction)).toDomain();
    }
}
