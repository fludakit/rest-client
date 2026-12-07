package io.github.fludakit.rest;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * A media type with case-insensitive names, parameters, and structured-suffix matching.
 *
 * @param type media type, stored in lower case
 * @param subtype media subtype, stored in lower case
 * @param parameters media parameters, stored with lower-case names
 */
public record MediaType(String type, String subtype, Map<String, String> parameters) {

    private static final String TOKEN = "[!#$%&'*+.^_`|~0-9A-Za-z-]+";

    public static final MediaType APPLICATION_JSON = parse("application/json");

    public static final MediaType APPLICATION_OCTET_STREAM = parse("application/octet-stream");

    public static final MediaType TEXT_PLAIN = parse("text/plain");

    /**
     * Validates and normalizes the media type.
     *
     * @param type media type
     * @param subtype media subtype
     * @param parameters media parameters
     */
    public MediaType {
        type = Objects.requireNonNull(type, "type").toLowerCase(Locale.ROOT);
        subtype = Objects.requireNonNull(subtype, "subtype").toLowerCase(Locale.ROOT);
        if (!type.matches(TOKEN) || !subtype.matches(TOKEN)) {
            throw new IllegalArgumentException("Invalid media type: " + type + "/" + subtype);
        }
        var copy = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
        parameters.forEach((key, value) -> {
            if (!key.matches(TOKEN)) {
                throw new IllegalArgumentException("Invalid media parameter: " + key);
            }
            HttpHeaders.validateValue(value);
            copy.put(key.toLowerCase(Locale.ROOT), value);
        });
        parameters = Collections.unmodifiableMap(copy);
    }

    /**
     * Parses a {@code Content-Type} or {@code Accept} value.
     *
     * @param value media type text
     * @return the parsed media type
     */
    public static MediaType parse(String value) {
        Objects.requireNonNull(value, "media type");
        var parts = new ArrayList<String>();
        boolean quoted = false;
        boolean escaped = false;
        int start = 0;
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (escaped) {
                escaped = false;
                continue;
            }
            if (quoted && character == '\\') {
                escaped = true;
                continue;
            }
            if (character == '"') {
                quoted = !quoted;
            }
            if (character == ';' && !quoted) {
                parts.add(value.substring(start, index).trim());
                start = index + 1;
            }
        }
        if (quoted || escaped) {
            throw new IllegalArgumentException("Unterminated media type parameter");
        }
        parts.add(value.substring(start).trim());
        String[] main = parts.getFirst().split("/", -1);
        if (main.length != 2) {
            throw new IllegalArgumentException("Invalid media type: " + value);
        }
        var params = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
        for (String part : parts.subList(1, parts.size())) {
            int equals = part.indexOf('=');
            if (equals <= 0) {
                throw new IllegalArgumentException("Invalid media parameter: " + part);
            }
            String parameter = part.substring(equals + 1).trim();
            if (parameter.startsWith("\"") && parameter.endsWith("\"") && parameter.length() >= 2) {
                parameter = parameter.substring(1, parameter.length() - 1).replaceAll("\\\\(.)", "$1");
            } else if (!parameter.matches(TOKEN)) {
                throw new IllegalArgumentException("Invalid media parameter: " + part);
            }
            params.put(part.substring(0, equals).trim(), parameter);
        }
        return new MediaType(main[0], main[1], params);
    }

    /**
     * @return the charset parameter, or UTF-8 when it is absent
     */
    public Charset charset() {
        String charset = parameters.get("charset");
        return charset == null ? StandardCharsets.UTF_8 : Charset.forName(charset);
    }

    /**
     * Reports whether either type accepts the other, including {@code *+suffix} subtypes.
     *
     * @param other the other media type
     * @return {@code true} when the types are compatible
     */
    public boolean isCompatibleWith(MediaType other) {
        return (type.equals(other.type) || type.equals("*") || other.type.equals("*"))
                && (subtype.equals(other.subtype) || subtype.equals("*") || other.subtype.equals("*")
                || suffixMatches(subtype, other.subtype) || suffixMatches(other.subtype, subtype));
    }

    private static boolean suffixMatches(String pattern, String value) {
        return pattern.startsWith("*+") && value.endsWith(pattern.substring(1));
    }

    @Override
    public String toString() {
        var result = new StringBuilder(type).append('/').append(subtype);
        parameters.forEach((key, value) -> result.append("; ").append(key).append('=')
                .append(value.matches(TOKEN) ? value : "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""));
        return result.toString();
    }
}
