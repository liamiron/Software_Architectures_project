package com.artauction.catalog.domain;

import java.util.List;
import java.util.Optional;

public interface CollectorProfileRepository {
    List<CollectorProfile> findAllOrdered();
    Optional<CollectorProfile> findByDisplayNameIgnoreCase(String displayName);
    CollectorProfile save(CollectorProfile profile);
}
