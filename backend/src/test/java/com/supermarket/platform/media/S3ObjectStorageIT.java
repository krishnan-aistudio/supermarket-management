package com.supermarket.platform.media;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/** Runs the real S3 client against a server that speaks the S3 protocol. */
class S3ObjectStorageIT {

    @Test
    void storesAndDeletesObjects() throws Exception {
        System.setProperty("aws.accessKeyId", "test");
        System.setProperty("aws.secretAccessKey", "test");
        try (var server = new GenericContainer<>("adobe/s3mock:5.1.0").withExposedPorts(9090)
                .withEnv("COM_ADOBE_TESTING_S3MOCK_STORE_INITIAL_BUCKETS", "pictures")
                .waitingFor(Wait.forHttp("/pictures?list-type=2").forPort(9090))) {
            server.start();
            URI endpoint = URI.create("http://" + server.getHost() + ":" + server.getMappedPort(9090));
            var storage = new S3ObjectStorage(new MediaProperties(MediaProperties.Kind.S3, "https://cdn.example", Path.of("."),
                    new MediaProperties.S3("pictures", "ap-south-1", endpoint)));
            storage.put("products/1/large.jpg", new byte[] {1, 2, 3}, "image/jpeg");

            HttpResponse<byte[]> stored = fetch(endpoint.resolve("/pictures/products/1/large.jpg"));
            assertThat(stored.body()).containsExactly(1, 2, 3);
            assertThat(stored.headers().firstValue("Content-Type")).contains("image/jpeg");
            assertThat(stored.headers().firstValue("Cache-Control").orElse("")).contains("immutable");

            storage.put("private/licences/1/large.jpg", new byte[] {4, 5}, "image/jpeg");
            assertThat(storage.get("private/licences/1/large.jpg")).containsExactly(4, 5);
            assertThat(fetch(endpoint.resolve("/pictures/private/licences/1/large.jpg")).headers().firstValue("Cache-Control")).contains("private, no-store");

            storage.delete("products/1/large.jpg");
            assertThat(fetch(endpoint.resolve("/pictures/products/1/large.jpg")).statusCode()).isEqualTo(404);
            storage.destroy();
        } finally {
            System.clearProperty("aws.accessKeyId");
            System.clearProperty("aws.secretAccessKey");
        }
    }

    private static HttpResponse<byte[]> fetch(URI uri) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofByteArray());
        }
    }
}
