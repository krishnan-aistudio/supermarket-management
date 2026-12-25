package com.supermarket.platform.media;

/** Where uploaded files live. Keys never change content, so whatever serves them can cache for ever. */
interface ObjectStorage {

    void put(String key, byte[] content, String contentType);

    void delete(String key);
}
