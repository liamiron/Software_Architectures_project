package com.artauction.catalog.domain;

import java.io.InputStream;
import java.util.Optional;

/** Dedicated local object storage port (MinIO); keeps large binaries out of PostgreSQL. */
public interface ObjectStoragePort {

    record StoredObject(byte[] bytes, String contentType) {}

    void putObject(String objectKey, InputStream stream, long sizeBytes, String contentType);

    Optional<StoredObject> getObject(String objectKey);
}
