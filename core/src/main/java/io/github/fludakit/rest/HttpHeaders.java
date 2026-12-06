package io.github.fludakit.rest;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Immutable, case-insensitive, multi-value HTTP headers. */
public final class HttpHeaders {
    private static final HttpHeaders EMPTY = new HttpHeaders(Map.of());
    private final Map<String, List<String>> values;

    public HttpHeaders(Map<String, List<String>> values) {
        var copy = new TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER);
        values.forEach((name, entries) -> {
            validateName(name);
            var checked = List.copyOf(entries);
            checked.forEach(HttpHeaders::validateValue);
            copy.merge(name, checked, (left, right) -> {
                var combined = new java.util.ArrayList<>(left);
                combined.addAll(right);
                return List.copyOf(combined);
            });
        });
        this.values = Collections.unmodifiableMap(copy);
    }

    public static HttpHeaders empty() { return EMPTY; }
    public List<String> get(String name) { return values.getOrDefault(name, List.of()); }
    public String first(String name) { return get(name).isEmpty() ? null : get(name).getFirst(); }
    public Map<String, List<String>> asMap() { return values; }

    static void validateName(String name) {
        if (name == null || !name.matches("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) {
            throw new IllegalArgumentException("Invalid HTTP header name: " + name);
        }
    }

    static void validateValue(String value) {
        Objects.requireNonNull(value, "header value");
        if (value.chars().anyMatch(c -> c == 127 || (c < 32 && c != '\t'))) {
            throw new IllegalArgumentException("Invalid control character in HTTP header");
        }
    }

    @Override public String toString() { return values.toString(); }
}
