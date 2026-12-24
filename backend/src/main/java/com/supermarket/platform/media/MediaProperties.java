package com.supermarket.platform.media;

import java.net.URI;
import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param storage       "local" keeps files in {@code directory} and serves them at /media, for development. "s3" is for
 *                      production: AWS S3 or any service with the same API.
 * @param publicBaseUrl what goes in front of an object key to make a link, such as a CDN address
 */
@ConfigurationProperties("app.media")
record MediaProperties(@DefaultValue("local") Kind storage, @DefaultValue("/media") String publicBaseUrl,
                       @DefaultValue("./media") Path directory, @DefaultValue S3 s3) {

    enum Kind { LOCAL, S3 }

    /** Leave {@code endpoint} empty for AWS. Credentials come from the usual AWS places, such as the task's role. */
    record S3(String bucket, @DefaultValue("ap-south-1") String region, URI endpoint) {
    }
}
