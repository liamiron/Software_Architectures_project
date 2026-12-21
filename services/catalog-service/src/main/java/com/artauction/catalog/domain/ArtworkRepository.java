package com.artauction.catalog.domain;

import java.util.Optional;
import java.util.UUID;

public interface ArtworkRepository {
    Artwork save(Artwork artwork);
    Optional<Artwork> findById(UUID id);
    boolean existsById(UUID id);
}
