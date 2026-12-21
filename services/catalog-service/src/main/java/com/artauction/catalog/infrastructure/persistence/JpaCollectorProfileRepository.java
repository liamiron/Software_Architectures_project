package com.artauction.catalog.infrastructure.persistence;

import java.util.List;
import java.util.Optional;

import com.artauction.catalog.domain.CollectorProfile;
import com.artauction.catalog.domain.CollectorProfileRepository;
import org.springframework.stereotype.Repository;

@Repository
class JpaCollectorProfileRepository implements CollectorProfileRepository {

    private final SpringDataCollectorProfileRepository jpa;

    JpaCollectorProfileRepository(SpringDataCollectorProfileRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public List<CollectorProfile> findAllOrdered() {
        return jpa.findAllByOrderByCreatedAtUtcAsc().stream()
                .map(CollectorProfileJpaEntity::toDomain)
                .toList();
    }

    @Override
    public Optional<CollectorProfile> findByDisplayNameIgnoreCase(String displayName) {
        return jpa.findByDisplayNameIgnoreCase(displayName).map(CollectorProfileJpaEntity::toDomain);
    }

    @Override
    public CollectorProfile save(CollectorProfile profile) {
        return jpa.saveAndFlush(CollectorProfileJpaEntity.fromDomain(profile)).toDomain();
    }
}
