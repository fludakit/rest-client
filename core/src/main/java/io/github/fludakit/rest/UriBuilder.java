package io.github.fludakit.rest;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Builds request URIs from path segments and query parameters.
 * Path segments and parameter names/values are encoded as data; already encoded
 * URIs supplied through {@link #from(URI)} or {@link #from(String)} are preserved.
 */
public final class UriBuilder {

    private final URI template;
    private final List<String> segments = new ArrayList<>();
    private final List<QueryParameter> parameters = new ArrayList<>();

    private UriBuilder(URI template) {
        this.template = Objects.requireNonNull(template, "template");
    }

    public static UriBuilder from(URI uri) {
        return new UriBuilder(uri);
    }

    public static UriBuilder from(String uri) {
        URI parsed = URI.create(Objects.requireNonNull(uri, "uri"));
        return from(parsed);
    }

    public static UriBuilder create() {
        return from(URI.create(""));
    }

    public UriBuilder path(String... segments) {
        Objects.requireNonNull(segments, "segments");
        for (String segment : segments) {
            this.segments.add(Objects.requireNonNull(segment, "segment"));
        }
        return this;
    }

    public UriBuilder pathSegment(String segment) {
        return path(segment);
    }

    public UriBuilder segment(String segment) {
        return path(segment);
    }

    public UriBuilder queryParam(String name, Object... values) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(values, "values");
        if (values.length == 0) {
            parameters.add(new QueryParameter(name, ""));
        } else if (values.length == 1 && values[0] instanceof Iterable<?> iterable) {
            return queryParams(name, iterable);
        } else if (values.length == 1 && values[0] instanceof Object[] array) {
            for (Object value : array) {
                parameters.add(new QueryParameter(name, value == null ? "" : value.toString()));
            }
        } else {
            for (Object value : values) {
                parameters.add(new QueryParameter(name,
                        value == null ? "" : value.toString()));
            }
        }
        return this;
    }

    public UriBuilder queryParams(String name, Iterable<?> values) {
        Objects.requireNonNull(values, "values");
        boolean found = false;
        for (Object value : values) {
            found = true;
            parameters.add(new QueryParameter(
                    Objects.requireNonNull(name, "name"),
                    value == null ? "" : value.toString()));
        }
        if (!found) {
            parameters.add(new QueryParameter(Objects.requireNonNull(name, "name"), ""));
        }
        return this;
    }

    public URI build() {
        String rawPath = template.getRawPath();
        if (rawPath == null) {
            rawPath = "";
        }
        var resultPath = new StringBuilder(rawPath);
        for (String segment : segments) {
            if (resultPath.length() == 0 || resultPath.charAt(resultPath.length() - 1) != '/') {
                if (resultPath.length() > 0) {
                    resultPath.append('/');
                }
            }
            resultPath.append(encodeSegment(segment));
        }

        String rawQuery = template.getRawQuery();
        var resultQuery = new StringBuilder(rawQuery == null ? "" : rawQuery);
        for (QueryParameter parameter : parameters) {
            if (!resultQuery.isEmpty()) {
                resultQuery.append('&');
            }
            resultQuery.append(encode(parameter.name()))
                    .append('=')
                    .append(encode(parameter.value()));
        }
        var result = new StringBuilder();
        if (template.getScheme() != null) {
            result.append(template.getScheme()).append(':');
        }
        if (template.getRawAuthority() != null) {
            result.append("//").append(template.getRawAuthority());
        }
        result.append(resultPath);
        if (!resultQuery.isEmpty()) {
            result.append('?').append(resultQuery);
        }
        if (template.getRawFragment() != null) {
            result.append('#').append(template.getRawFragment());
        }
        return URI.create(result.toString());
    }

    public URI toUri() {
        return build();
    }

    private static String encodeSegment(String value) {
        if (value.isEmpty()) {
            return "";
        }
        return encode(value);
    }

    private static String encode(String value) {
        var encoded = new StringBuilder();
        for (byte unit : value.getBytes(StandardCharsets.UTF_8)) {
            int character = unit & 255;
            if (character >= 'a' && character <= 'z'
                    || character >= 'A' && character <= 'Z'
                    || character >= '0' && character <= '9'
                    || "-._~".indexOf(character) >= 0) {
                encoded.append((char) character);
            } else {
                encoded.append('%')
                        .append("0123456789ABCDEF".charAt(character >>> 4))
                        .append("0123456789ABCDEF".charAt(character & 15));
            }
        }
        return encoded.toString();
    }

    private record QueryParameter(String name, String value) {
    }
}
