package bntu.web;

import bntu.dto.Actor;
import bntu.dto.RequestEdit;
import bntu.dto.RequestInput;
import bntu.dto.StatusChange;
import bntu.exception.AccessDeniedException;
import bntu.exception.AppException;
import bntu.exception.AuthenticationException;
import bntu.exception.ConflictException;
import bntu.exception.EntityNotFoundException;
import bntu.exception.ValidationException;
import bntu.model.ReportType;
import bntu.service.AuthenticationService;
import bntu.service.ReportService;
import bntu.service.RequestService;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import com.google.gson.Strictness;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class ApiHandler implements HttpHandler {
    private static final Logger LOG = Logger.getLogger(ApiHandler.class.getName());
    private static final String COOKIE = "dispatch_session";

    private final Gson gson = new GsonBuilder()
            .setStrictness(Strictness.STRICT)
            .serializeNulls()
            .registerTypeAdapter(LocalDateTime.class, (JsonSerializer<LocalDateTime>)
                    (value, type, context) -> new JsonPrimitive(value.toString()))
            .create();

    private final AuthenticationService auth;
    private final RequestService requests;
    private final ReportService reports;
    private final Duration sessionLifetime;

    public ApiHandler(AuthenticationService auth, RequestService requests, ReportService reports,
                      Duration sessionLifetime) {
        this.auth = auth;
        this.requests = requests;
        this.reports = reports;
        this.sessionLifetime = sessionLifetime;
    }

    @Override
    public void handle(HttpExchange exchange) {
        try (exchange) {
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            try {
                checkOrigin(exchange);
                route(exchange);
            } catch (HttpError e) {
                json(exchange, e.status(), new ErrorResponse(e.getMessage()));
            } catch (AppException e) {
                int status = switch (e) {
                    case ValidationException ignored -> 400;
                    case AuthenticationException ignored -> 401;
                    case AccessDeniedException ignored -> 403;
                    case EntityNotFoundException ignored -> 404;
                    case ConflictException ignored -> 409;
                    default -> 500;
                };
                if (status == 500) {
                    LOG.log(Level.SEVERE, "Ошибка при обращении к данным.", e);
                }
                json(exchange, status, new ErrorResponse(e.getMessage()));
            } catch (RuntimeException e) {
                LOG.log(Level.SEVERE, "Не удалось выполнить запрос.", e);
                json(exchange, 500, new ErrorResponse("Не удалось выполнить запрос. Проверьте журнал приложения."));
            }
        } catch (IOException e) {
            LOG.log(Level.FINE, "HTTP-соединение прервано.", e);
        }
    }

    private void route(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String token = sessionToken(exchange);
        if (path.equals("/api/login")) {
            requireMethod(exchange, "POST");
            Credentials input = HttpInput.json(exchange, gson, Credentials.class);
            var result = auth.login(input.login(), input.password());
            auth.logout(token);
            setCookie(exchange, result.token(), sessionLifetime.toSeconds());
            json(exchange, 200, result.actor());
            return;
        }
        if (path.equals("/api/logout")) {
            requireMethod(exchange, "POST");
            auth.logout(token);
            setCookie(exchange, "", 0);
            exchange.sendResponseHeaders(204, -1);
            return;
        }

        Actor actor = auth.requireActor(token);
        switch (path) {
            case "/api/session" -> {
                requireMethod(exchange, "GET");
                json(exchange, 200, actor);
            }
            case "/api/catalog" -> {
                requireMethod(exchange, "GET");
                json(exchange, 200, requests.catalog(actor));
            }
            case "/api/requests" -> requestCollection(exchange, actor);
            case "/api/reports" -> {
                requireMethod(exchange, "GET");
                json(exchange, 200, reports.load(actor));
            }
            case "/api/reports/export" -> {
                requireMethod(exchange, "GET");
                var type = HttpInput.enumValue(HttpInput.query(exchange).get("type"), ReportType.class,
                        ReportType.STATUS, "вид отчёта");
                export(exchange, actor, type);
            }
            default -> requestItem(exchange, actor, path);
        }
    }

    private void requestCollection(HttpExchange exchange, Actor actor) throws IOException {
        switch (exchange.getRequestMethod()) {
            case "GET" -> json(exchange, 200, requests.list(actor, HttpInput.filter(exchange)));
            case "POST" -> {
                var details = requests.create(actor, HttpInput.json(exchange, gson, RequestInput.class));
                exchange.getResponseHeaders().set("Location", "/api/requests/" + details.request().id());
                json(exchange, 201, details);
            }
            default -> throw methodNotAllowed(exchange, "GET, POST");
        }
    }

    private void requestItem(HttpExchange exchange, Actor actor, String path) throws IOException {
        String[] parts = path.split("/", -1);
        if (parts.length < 4 || !parts[2].equals("requests") || parts[3].isBlank()) {
            throw new HttpError(404, "Страница не найдена.");
        }
        if (parts.length == 5 && parts[4].equals("status")) {
            requireMethod(exchange, "POST");
            long id = HttpInput.number(parts[3], "номер заявки");
            StatusChange change = HttpInput.json(exchange, gson, StatusChange.class);
            json(exchange, 200, requests.changeStatus(actor, id, change));
            return;
        }
        if (parts.length != 4) {
            throw new HttpError(404, "Страница не найдена.");
        }

        long id = HttpInput.number(parts[3], "номер заявки");
        switch (exchange.getRequestMethod()) {
            case "GET" -> json(exchange, 200, requests.get(actor, id));
            case "PUT" -> {
                RequestEdit edit = HttpInput.json(exchange, gson, RequestEdit.class);
                json(exchange, 200, requests.edit(actor, id, edit));
            }
            case "DELETE" -> {
                String version = HttpInput.query(exchange).get("version");
                requests.delete(actor, id, version == null ? null : HttpInput.number(version, "версия"));
                exchange.sendResponseHeaders(204, -1);
            }
            default -> throw methodNotAllowed(exchange, "GET, PUT, DELETE");
        }
    }

    private void json(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] bytes = gson.toJson(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private void export(HttpExchange exchange, Actor actor, ReportType type) throws IOException {
        String csv = reports.csv(actor, type);
        Path file = null;
        long length;
        try {
            file = Files.createTempFile("dispatch-report-", ".csv");
            Files.writeString(file, csv, StandardCharsets.UTF_8);
            length = Files.size(file);
        } catch (IOException e) {
            deleteExport(file);
            LOG.log(Level.WARNING, "Не удалось создать файл отчёта.", e);
            throw new HttpError(500, "Не удалось подготовить файл отчёта.");
        }

        try {
            exchange.getResponseHeaders().set("Content-Type", "text/csv; charset=utf-8");
            exchange.getResponseHeaders().set("Content-Disposition",
                    "attachment; filename=\"" + type.fileName() + "\"");
            exchange.sendResponseHeaders(200, length);
            Files.copy(file, exchange.getResponseBody());
        } finally {
            deleteExport(file);
        }
    }

    private static void deleteExport(Path file) {
        if (file != null) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Не удалось удалить временный файл отчёта.", e);
            }
        }
    }

    private static String sessionToken(HttpExchange exchange) {
        for (String header : exchange.getRequestHeaders().getOrDefault("Cookie", List.of())) {
            for (String item : header.split(";")) {
                String cookie = item.strip();
                if (cookie.startsWith(COOKIE + "=")) {
                    return cookie.substring(COOKIE.length() + 1);
                }
            }
        }
        return null;
    }

    private static void setCookie(HttpExchange exchange, String value, long maxAge) {
        exchange.getResponseHeaders().add("Set-Cookie",
                COOKIE + "=" + value + "; Max-Age=" + maxAge + "; Path=/; HttpOnly; SameSite=Strict");
    }

    private static void checkOrigin(HttpExchange exchange) {
        String host = exchange.getRequestHeaders().getFirst("Host");
        int port = exchange.getLocalAddress().getPort();
        String suffix = port == 80 ? "" : ":" + port;
        if (!("127.0.0.1" + suffix).equalsIgnoreCase(host) && !("localhost" + suffix).equalsIgnoreCase(host)
                && !(port == 80 && ("127.0.0.1:80".equalsIgnoreCase(host) || "localhost:80".equalsIgnoreCase(host)))) {
            throw new HttpError(403, "Интерфейс работает только по локальному адресу.");
        }
        String origin = exchange.getRequestHeaders().getFirst("Origin");
        if (origin != null && !origin.equalsIgnoreCase("http://" + host)) {
            throw new HttpError(403, "Запрос получен со сторонней страницы.");
        }
    }

    private static void requireMethod(HttpExchange exchange, String method) {
        if (!exchange.getRequestMethod().equals(method)) {
            throw methodNotAllowed(exchange, method);
        }
    }

    private static HttpError methodNotAllowed(HttpExchange exchange, String methods) {
        exchange.getResponseHeaders().set("Allow", methods);
        return new HttpError(405, "Этот способ запроса не поддерживается.");
    }

    private record Credentials(String login, String password) {
    }

    private record ErrorResponse(String message) {
    }
}
