package bntu.web;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class WebServer implements AutoCloseable {
    private final HttpServer server;
    private final ExecutorService workers;

    public WebServer(int port, int workerCount, ApiHandler api) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        workers = Executors.newFixedThreadPool(workerCount);
        server.setExecutor(workers);
        server.createContext("/api/", api);
        server.createContext("/", new StaticHandler());
    }

    public void start() {
        server.start();
    }

    @Override
    public void close() {
        server.stop(2);
        workers.shutdown();
        try {
            if (!workers.awaitTermination(5, TimeUnit.SECONDS)) {
                workers.shutdownNow();
            }
        } catch (InterruptedException e) {
            workers.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
