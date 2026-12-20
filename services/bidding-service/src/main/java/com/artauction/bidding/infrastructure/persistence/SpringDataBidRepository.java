package com.artauction.bidding.infrastructure.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface SpringDataBidRepository extends JpaRepository<BidJpaEntity, UUID> {

    List<BidJpaEntity> findByAuctionIdOrderBySequenceNumberAsc(UUID auctionId);
}
