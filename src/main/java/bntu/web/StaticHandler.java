package bntu.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.util.Map;

final class StaticHandler implements HttpHandler {
    private static final Map<String, String> CONTENT_TYPES = Map.of(
            "index.html", "text/html; charset=utf-8",
            "styles.css", "text/css; charset=utf-8",
            "app.js", "text/javascript; charset=utf-8"
    );

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String method = exchange.getRequestMethod();
            if (!method.equals("GET") && !method.equals("HEAD")) {
                exchange.getResponseHeaders().set("Allow", "GET, HEAD");
                exchange.sendResponseHeaders(405, -1);
                return;
            }

            String path = exchange.getRequestURI().getPath();
            if (path.equals("/favicon.ico")) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            String name = path.equals("/") ? "index.html" : path.substring(1);
            String contentType = CONTENT_TYPES.get(name);
            if (contentType == null) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }

            try (var resource = StaticHandler.class.getResourceAsStream("/static/" + name)) {
                if (resource == null) {
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }
                byte[] bytes = resource.readAllBytes();
                var headers = exchange.getResponseHeaders();
                headers.set("Content-Type", contentType);
                headers.set("Cache-Control", "no-cache");
                headers.set("X-Content-Type-Options", "nosniff");
                headers.set("Content-Security-Policy", "default-src 'self'; object-src 'none'; "
                        + "base-uri 'none'; form-action 'self'; frame-ancestors 'none'");
                if (method.equals("HEAD")) {
                    headers.set("Content-Length", Integer.toString(bytes.length));
                    exchange.sendResponseHeaders(200, -1);
                } else {
                    exchange.sendResponseHeaders(200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                }
            }
        }
    }
}
