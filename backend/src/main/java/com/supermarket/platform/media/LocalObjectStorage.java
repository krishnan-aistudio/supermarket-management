package com.supermarket.platform.media;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Keeps files on this computer's disk. Copies of the API cannot share it, so production refuses to start with it. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.media.storage", havingValue = "local", matchIfMissing = true)
class LocalObjectStorage implements ObjectStorage, WebMvcConfigurer {

    private final Path root;

    LocalObjectStorage(MediaProperties properties, Environment environment) {
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("Set MEDIA_STORAGE=s3 in production. Local files are lost when a container is replaced.");
        }
        this.root = properties.directory().toAbsolutePath().normalize();
    }

    @Override
    public void put(String key, byte[] content, String contentType) {
        try {
            Path file = resolve(key);
            Files.createDirectories(file.getParent());
            Files.write(file, content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public byte[] get(String key) {
        try {
            return Files.readAllBytes(resolve(key));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(resolve(key));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/media/**")
                .addResourceLocations(root.toUri() + (root.toUri().toString().endsWith("/") ? "" : "/"))
                .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
    }

    private Path resolve(String key) {
        Path file = root.resolve(key).normalize();
        if (!file.startsWith(root)) {
            throw new IllegalArgumentException("Key leaves the media folder: " + key);
        }
        return file;
    }
}
