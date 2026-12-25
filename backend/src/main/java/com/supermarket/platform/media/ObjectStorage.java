package com.supermarket.platform.media;

/** Where uploaded files live. Keys never change content, so whatever serves them can cache for ever. */
interface ObjectStorage {

    /** Files below this are never served to the public. Only {@link #get} reads them. */
    String PRIVATE = "private/";

    void put(String key, byte[] content, String contentType);

    byte[] get(String key);

    void delete(String key);
}
