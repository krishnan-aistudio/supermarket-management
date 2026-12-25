package com.supermarket.platform.media;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

@Component
@ConditionalOnProperty(name = "app.media.storage", havingValue = "s3")
class S3ObjectStorage implements ObjectStorage, DisposableBean {

    private final S3Client s3;
    private final String bucket;

    S3ObjectStorage(MediaProperties properties) {
        MediaProperties.S3 settings = properties.s3();
        Assert.hasText(settings.bucket(), "Set MEDIA_S3_BUCKET");
        Assert.isTrue(properties.publicBaseUrl().startsWith("http"), "Set MEDIA_PUBLIC_BASE_URL to the bucket's or CDN's address");
        this.bucket = settings.bucket();
        var builder = S3Client.builder().region(Region.of(settings.region())).httpClient(UrlConnectionHttpClient.create());
        if (settings.endpoint() != null) {
            builder.endpointOverride(settings.endpoint()).forcePathStyle(true);
        }
        this.s3 = builder.build();
    }

    @Override
    public void put(String key, byte[] content, String contentType) {
        s3.putObject(request -> request.bucket(bucket).key(key).contentType(contentType)
                .cacheControl(key.startsWith(PRIVATE) ? "private, no-store" : "public, max-age=31536000, immutable"), RequestBody.fromBytes(content));
    }

    @Override
    public byte[] get(String key) {
        return s3.getObjectAsBytes(request -> request.bucket(bucket).key(key)).asByteArray();
    }

    @Override
    public void delete(String key) {
        s3.deleteObject(request -> request.bucket(bucket).key(key));
    }

    @Override
    public void destroy() {
        s3.close();
    }
}
