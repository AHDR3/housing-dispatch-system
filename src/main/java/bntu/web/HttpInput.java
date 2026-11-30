package bntu.web;

import bntu.dto.RequestFilter;
import bntu.exception.ValidationException;
import bntu.model.RequestStatus;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class HttpInput {
    private static final int MAX_BODY_BYTES = 64 * 1024;

    private HttpInput() {
    }

    static <T> T json(HttpExchange exchange, Gson gson, Class<T> type) throws IOException {
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null
                || !contentType.split(";", 2)[0].strip().equalsIgnoreCase("application/json")) {
            throw new HttpError(415, "Ожидаются данные в формате JSON.");
        }

        byte[] bytes = exchange.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
        if (bytes.length > MAX_BODY_BYTES) {
            throw new HttpError(413, "Слишком большой объём данных.");
        }

        try {
            String body = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            T value = gson.fromJson(body, type);
            if (value != null) {
                return value;
            }
        } catch (JsonParseException | CharacterCodingException e) {
            throw new ValidationException("Не удалось прочитать данные формы.");
        }
        throw new ValidationException("Тело запроса пустое.");
    }

    static Map<String, String> query(HttpExchange exchange) {
        Map<String, String> values = new HashMap<>();
        String raw = exchange.getRequestURI().getRawQuery();
        if (raw != null && !raw.isEmpty()) {
            for (String part : raw.split("&")) {
                String[] pair = part.split("=", 2);
                String key = decode(pair[0]);
                String value = pair.length == 2 ? decode(pair[1]) : "";
                if (values.putIfAbsent(key, value) != null) {
                    throw new ValidationException("Параметр «" + key + "» передан несколько раз.");
                }
            }
        }
        return values;
    }

    static RequestFilter filter(HttpExchange exchange) {
        Map<String, String> query = query(exchange);
        return new RequestFilter(query.get("q"),
                enumValue(query.get("status"), RequestStatus.class, null, "статус"),
                optionalLong(query.get("buildingId"), "дом"),
                optionalLong(query.get("categoryId"), "тип проблемы"),
                bool(query.getOrDefault("overdue", "false")),
                enumValue(query.get("sort"), RequestFilter.Sort.class, RequestFilter.Sort.NEWEST, "сортировка"),
                integer(query.getOrDefault("page", "1"), "страница"),
                integer(query.getOrDefault("size", "10"), "размер страницы"));
    }

    static long number(String value, String name) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new ValidationException("Параметр «" + name + "» должен быть целым числом.");
        }
    }

    static <E extends Enum<E>> E enumValue(String value, Class<E> type, E fallback, String name) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ValidationException("Неизвестное значение параметра «" + name + "».");
        }
    }

    private static Long optionalLong(String value, String name) {
        return value == null || value.isBlank() ? null : number(value, name);
    }

    private static int integer(String value, String name) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new ValidationException("Параметр «" + name + "» должен быть целым числом.");
        }
    }

    private static boolean bool(String value) {
        return switch (value) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new ValidationException("Неверное значение фильтра просрочки.");
        };
    }

    private static String decode(String encoded) {
        try {
            return URLDecoder.decode(encoded, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new ValidationException("Неверный формат параметров запроса.");
        }
    }
}
