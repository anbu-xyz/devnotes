package uk.anbu.devnotes.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Says where the running application is, for programs on this machine that want to use its API:
 * {@code <devnotes.discoveryDirectory>/<port>.json}, there while the application runs. A blank
 * directory turns it off. It holds no secrets.
 */
@Slf4j
@Component
public class ServerDiscoveryFile {

    /** @param certificate the file to trust for {@code url}; null when there is none to point at */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Server(String url, int port, String certificate, String docsDirectory, long pid,
                         String startedAt) {
    }

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private final Environment environment;
    private final ConfigService configService;
    private Path written;

    public ServerDiscoveryFile(Environment environment, ConfigService configService) {
        this.environment = environment;
        this.configService = configService;
    }

    @EventListener
    public void onStarted(WebServerInitializedEvent event) {
        // a separate management server would have a namespace
        if (event.getApplicationContext().getServerNamespace() == null) {
            write(event.getWebServer().getPort());
        }
    }

    void write(int port) {
        var directory = environment.getProperty("devnotes.discoveryDirectory",
                Path.of(System.getProperty("user.home"), ".devnotes", "servers").toString());
        if (directory.isBlank()) {
            return;
        }
        var ssl = environment.getProperty("server.ssl.enabled", Boolean.class,
                environment.containsProperty("server.ssl.bundle")
                        || environment.containsProperty("server.ssl.key-store")
                        || environment.containsProperty("server.ssl.certificate"));
        var server = new Server((ssl ? "https" : "http") + "://" + host() + ":" + port, port,
                ssl ? certificate() : null,
                Path.of(configService.getDocsDirectory()).toAbsolutePath().toString(),
                ProcessHandle.current().pid(), Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
        var file = Path.of(directory).resolve(port + ".json");
        try {
            Files.createDirectories(file.getParent());
            JSON.writeValue(file.toFile(), server);
            written = file;
            log.info("Server address written to {}", file);
        } catch (IOException e) {
            // the application works without it
            log.warn("Cannot write {}", file, e);
        }
    }

    /** {@code localhost} when the server can be reached that way, which is what a local certificate names. */
    private String host() {
        var address = environment.getProperty("server.address");
        if (address == null || address.isBlank()) {
            return "localhost";
        }
        try {
            var resolved = InetAddress.getByName(address);
            if (resolved.isLoopbackAddress() || resolved.isAnyLocalAddress()) {
                return "localhost";
            }
        } catch (UnknownHostException e) {
            log.debug("Cannot resolve {}", address, e);
        }
        return address.contains(":") ? "[" + address + "]" : address;
    }

    private String certificate() {
        var bundle = environment.getProperty("server.ssl.bundle");
        var location = bundle == null
                ? environment.getProperty("server.ssl.certificate")
                : environment.getProperty("spring.ssl.bundle.pem." + bundle + ".keystore.certificate");
        // it may instead be the certificate's text, or something inside the jar
        if (location == null || location.contains("-----") || location.startsWith("classpath:")) {
            return null;
        }
        var file = Path.of(location.replaceFirst("^file:", "")).toAbsolutePath().normalize();
        return Files.isRegularFile(file) ? file.toString() : null;
    }

    @PreDestroy
    void delete() {
        if (written == null) {
            return;
        }
        try {
            Files.deleteIfExists(written);
        } catch (IOException e) {
            log.warn("Cannot delete {}", written, e);
        }
    }
}
