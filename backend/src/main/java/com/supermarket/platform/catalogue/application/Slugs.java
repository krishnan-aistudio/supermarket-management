package com.supermarket.platform.catalogue.application;

import java.text.Normalizer;
import java.util.Locale;
import java.util.function.Predicate;

/** Makes the readable part of a web address from a name. */
final class Slugs {

    private static final int MAX_LENGTH = 80;

    private Slugs() {
    }

    static String unique(String name, Predicate<String> taken) {
        String base = of(name);
        String slug = base;
        for (int n = 2; taken.test(slug); n++) {
            slug = base + "-" + n;
        }
        return slug;
    }

    static String of(String name) {
        String slug = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT)
                .replace("&", " and ").replaceAll("[^a-z0-9]+", "-");
        slug = slug.substring(0, Math.min(MAX_LENGTH, slug.length())).replaceAll("^-+|-+$", "");
        return slug.isEmpty() ? "item" : slug;
    }
}
