package io.github.fludakit.rest;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Internal reflection and URI-template support. No public type-token abstraction is required.
 */
final class RequestTypes {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]+)}");

    private RequestTypes() {
    }

    static Class<?> rawClass(Type type) {
        return type instanceof Class<?> clazz ? clazz
                : type instanceof ParameterizedType parameterized && parameterized.getRawType() instanceof Class<?> clazz
                ? clazz
                : null;
    }

    static Class<?> boxed(Class<?> type) {
        if (!type.isPrimitive()) {
            return type;
        }
        return Map.of(
                int.class, Integer.class,
                long.class, Long.class,
                boolean.class, Boolean.class,
                double.class, Double.class,
                float.class, Float.class,
                short.class, Short.class,
                byte.class, Byte.class,
                char.class, Character.class,
                void.class, Void.class).get(type);
    }

    static Type listType(Class<?> elementType) {
        Objects.requireNonNull(elementType, "elementType");
        if (elementType.isPrimitive()) {
            throw new IllegalArgumentException("List element type must not be primitive");
        }
        return new ParameterizedType() {
            @Override
            public Type[] getActualTypeArguments() {
                return new Type[]{elementType};
            }

            @Override
            public Type getRawType() {
                return List.class;
            }

            @Override
            public Type getOwnerType() {
                return null;
            }

            @Override
            public String getTypeName() {
                return "java.util.List<" + elementType.getTypeName() + ">";
            }

            @Override
            public boolean equals(Object other) {
                return other instanceof ParameterizedType type
                        && type.getOwnerType() == null
                        && type.getRawType().equals(List.class)
                        && Arrays.equals(type.getActualTypeArguments(), getActualTypeArguments());
            }

            @Override
            public int hashCode() {
                return Arrays.hashCode(getActualTypeArguments()) ^ List.class.hashCode();
            }
        };
    }

    static URI expand(String template, Function<String, Object> variables) {
        Matcher matcher = PLACEHOLDER.matcher(Objects.requireNonNull(template, "template"));
        var expanded = new StringBuilder();
        while (matcher.find()) {
            String value = Objects.requireNonNull(variables.apply(matcher.group(1)), "URI variable").toString();
            matcher.appendReplacement(expanded, Matcher.quoteReplacement(encode(value)));
        }
        matcher.appendTail(expanded);
        return URI.create(expanded.toString());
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
}
