package bntu.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

public final class FileLogging implements AutoCloseable {
    private final Logger logger = Logger.getLogger("bntu");
    private final FileHandler handler;

    public FileLogging(Path directory) throws IOException {
        Files.createDirectories(directory);
        String folder = directory.toAbsolutePath().toString().replace("%", "%%");
        handler = new FileHandler(folder + "/dispatch-%g.log", 512 * 1024, 3, true);
        handler.setEncoding(StandardCharsets.UTF_8.name());
        handler.setFormatter(new SimpleFormatter());
        handler.setLevel(Level.INFO);
        logger.setLevel(Level.INFO);
        logger.addHandler(handler);
    }

    @Override
    public void close() {
        logger.removeHandler(handler);
        handler.close();
    }
}
