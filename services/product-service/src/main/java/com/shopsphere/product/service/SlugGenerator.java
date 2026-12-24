package com.shopsphere.product.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.function.Predicate;

/** Turns names into URL-friendly slugs and adds -2, -3, ... when a slug is already taken. */
final class SlugGenerator {

    private static final int MAX_LENGTH = 80;

    private SlugGenerator() {
    }

    static String slugify(String input) {
        String ascii = Normalizer.normalize(input, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String slug = ascii.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-+|-+$)", "");
        if (slug.length() > MAX_LENGTH) {
            slug = slug.substring(0, MAX_LENGTH).replaceAll("-+$", "");
        }
        return slug.isEmpty() ? "item" : slug;
    }

    static String uniqueSlug(String name, Predicate<String> isTaken) {
        String base = slugify(name);
        String candidate = base;
        for (int i = 2; isTaken.test(candidate); i++) {
            candidate = base + "-" + i;
        }
        return candidate;
    }
}
