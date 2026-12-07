package io.github.fludakit.rest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Immutable, case-insensitive, multi-value HTTP headers.
 */
public final class HttpHeaders {

    private static final HttpHeaders EMPTY = new HttpHeaders(Map.of());

    private final Map<String, List<String>> values;

    /**
     * Copies and validates the supplied headers.
     *
     * @param values header names mapped to their values
     */
    public HttpHeaders(Map<String, List<String>> values) {
        var copy = new TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER);
        values.forEach((name, entries) -> {
            validateName(name);
            var checked = List.copyOf(entries);
            checked.forEach(HttpHeaders::validateValue);
            copy.merge(name, checked, (left, right) -> {
                var combined = new ArrayList<>(left);
                combined.addAll(right);
                return List.copyOf(combined);
            });
        });
        this.values = Collections.unmodifiableMap(copy);
    }

    /**
     * @return the shared empty header map
     */
    public static HttpHeaders empty() {
        return EMPTY;
    }

    /**
     * @param name header name
     * @return the values for that name, or an empty list
     */
    public List<String> get(String name) {
        return values.getOrDefault(name, List.of());
    }

    /**
     * @param name header name
     * @return the first value, or {@code null} when the header is absent
     */
    public String first(String name) {
        return get(name).isEmpty() ? null : get(name).getFirst();
    }

    /**
     * @return an unmodifiable view of the headers
     */
    public Map<String, List<String>> asMap() {
        return values;
    }

    static void validateName(String name) {
        if (name == null || !name.matches("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) {
            throw new IllegalArgumentException("Invalid HTTP header name: " + name);
        }
    }

    static void validateValue(String value) {
        Objects.requireNonNull(value, "header value");
        if (value.chars().anyMatch(character -> character == 127 || (character < 32 && character != '\t'))) {
            throw new IllegalArgumentException("Invalid control character in HTTP header");
        }
    }

    @Override
    public String toString() {
        return values.toString();
    }
}
