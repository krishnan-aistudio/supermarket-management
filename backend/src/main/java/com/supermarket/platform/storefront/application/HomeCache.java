package com.supermarket.platform.storefront.application;

import com.supermarket.platform.storefront.application.StorefrontViews.HomeView;
import java.time.Duration;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Keeps the public home page in Redis for a short time, since every visitor asks for it. Prices there can be out of date by
 * that long; the product page and checkout always read the database.
 */
@Component
class HomeCache {

    private static final Logger log = LoggerFactory.getLogger(HomeCache.class);
    /** Raise the number when HomeView changes shape, so that old and new versions of the API do not share entries. */
    private static final String KEY = "storefront:home:v1";

    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final Duration lifetime;

    HomeCache(StringRedisTemplate redis, ObjectMapper json, @Value("${app.storefront.home-cache}") Duration lifetime) {
        this.redis = redis;
        this.json = json;
        this.lifetime = lifetime;
    }

    HomeView get(Supplier<HomeView> loader) {
        if (lifetime.isZero()) {
            return loader.get();
        }
        try {
            String cached = redis.opsForValue().get(KEY);
            if (cached != null) {
                return json.readValue(cached, HomeView.class);
            }
        } catch (DataAccessException | JacksonException e) {
            log.warn("Home page cache could not be read: {}", e.getMessage());
        }
        HomeView view = loader.get();
        try {
            redis.opsForValue().set(KEY, json.writeValueAsString(view), lifetime);
        } catch (DataAccessException e) {
            log.warn("Home page cache could not be written: {}", e.getMessage());
        }
        return view;
    }
}
