package com.artauction.bidding.infrastructure.persistence;

import java.util.List;
import java.util.UUID;

import com.artauction.bidding.domain.Bid;
import com.artauction.bidding.domain.BidRepository;
import org.springframework.stereotype.Repository;

@Repository
class JpaBidRepository implements BidRepository {

    private final SpringDataBidRepository delegate;

    JpaBidRepository(SpringDataBidRepository delegate) {
        this.delegate = delegate;
    }

    @Override
    public Bid save(Bid bid) {
        return delegate.saveAndFlush(BidJpaEntity.fromDomain(bid)).toDomain();
    }

    @Override
    public List<Bid> findByAuctionIdOrderBySequenceNumberAsc(UUID auctionId) {
        return delegate.findByAuctionIdOrderBySequenceNumberAsc(auctionId)
                .stream()
                .map(BidJpaEntity::toDomain)
                .toList();
    }
}
