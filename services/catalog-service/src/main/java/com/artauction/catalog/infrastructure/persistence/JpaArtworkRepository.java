package com.artauction.catalog.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;

import com.artauction.catalog.domain.Artwork;
import com.artauction.catalog.domain.ArtworkRepository;
import org.springframework.stereotype.Repository;

@Repository
class JpaArtworkRepository implements ArtworkRepository {

    private final SpringDataArtworkRepository artworkJpa;

    JpaArtworkRepository(SpringDataArtworkRepository artworkJpa) {
        this.artworkJpa = artworkJpa;
    }

    @Override
    public Artwork save(Artwork artwork) {
        return artworkJpa.saveAndFlush(ArtworkJpaEntity.fromDomain(artwork)).toDomain();
    }

    @Override
    public Optional<Artwork> findById(UUID id) {
        return artworkJpa.findById(id).map(ArtworkJpaEntity::toDomain);
    }

    @Override
    public boolean existsById(UUID id) {
        return artworkJpa.existsById(id);
    }
}
