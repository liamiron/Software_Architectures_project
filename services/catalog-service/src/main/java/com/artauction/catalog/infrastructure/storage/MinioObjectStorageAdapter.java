package com.artauction.catalog.infrastructure.storage;

import java.io.InputStream;
import java.util.Optional;

import com.artauction.catalog.domain.ObjectStoragePort;
import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.errors.ErrorResponseException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * MinIO S3-compatible object storage adapter (AGENTS.md guardrail 5).
 * High-resolution artwork binaries live exclusively in MinIO, never in PostgreSQL.
 */
@Component
class MinioObjectStorageAdapter implements ObjectStoragePort {

    private final MinioClient minioClient;
    private final String bucket;

    MinioObjectStorageAdapter(
            MinioClient minioClient,
            @Value("${catalog.storage.bucket:artworks}") String bucket) {
        this.minioClient = minioClient;
        this.bucket = bucket;
    }

    @Override
    public void putObject(String objectKey, InputStream stream, long sizeBytes, String contentType) {
        try {
            ensureBucketExists();
            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .stream(stream, sizeBytes, -1)
                    .contentType(contentType)
                    .build());
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to store artwork object in MinIO: " + objectKey, ex);
        }
    }

    @Override
    public Optional<StoredObject> getObject(String objectKey) {
        try {
            var stat = minioClient.statObject(StatObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .build());
            try (InputStream in = minioClient.getObject(GetObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .build())) {
                byte[] bytes = in.readAllBytes();
                String ct = stat.contentType() != null ? stat.contentType() : "application/octet-stream";
                return Optional.of(new StoredObject(bytes, ct));
            }
        } catch (ErrorResponseException ex) {
            String code = ex.errorResponse() != null ? ex.errorResponse().code() : "";
            if ("NoSuchKey".equals(code) || "NoSuchBucket".equals(code)) {
                return Optional.empty();
            }
            throw new IllegalStateException("Failed to load artwork object from MinIO: " + objectKey, ex);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to load artwork object from MinIO: " + objectKey, ex);
        }
    }

    private void ensureBucketExists() throws Exception {
        boolean exists = minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
        if (!exists) {
            minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
        }
    }
}
