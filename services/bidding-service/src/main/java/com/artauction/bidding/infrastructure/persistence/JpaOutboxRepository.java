package com.artauction.bidding.infrastructure.persistence;

import java.util.List;

import com.artauction.bidding.domain.OutboxEvent;
import com.artauction.bidding.domain.OutboxRepository;
import org.springframework.stereotype.Repository;

@Repository
class JpaOutboxRepository implements OutboxRepository {

    private final SpringDataOutboxRepository delegate;

    JpaOutboxRepository(SpringDataOutboxRepository delegate) {
        this.delegate = delegate;
    }

    @Override
    public OutboxEvent save(OutboxEvent event) {
        return delegate.saveAndFlush(OutboxEventJpaEntity.fromDomain(event)).toDomain();
    }

    @Override
    public List<OutboxEvent> claimUnpublishedBatch(int batchSize) {
        return delegate.claimUnpublishedBatch(batchSize)
                .stream()
                .map(OutboxEventJpaEntity::toDomain)
                .toList();
    }

    @Override
    public long countUnpublished() {
        return delegate.countByPublishedAtUtcIsNull();
    }
}
