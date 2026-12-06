package br.com.corpoario.catalogue.resource;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpServer;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/** A real HTTP server that plays the Users service's /internal/artist-authorisation endpoint. */
public class UsersStub implements QuarkusTestResourceLifecycleManager {
    private static final String PATH = "/internal/artist-authorisation";

    private static HttpServer server;
    private static int port;
    private static volatile int status;
    private static volatile long delayMillis;
    private static final List<String> authorizationHeaders = new CopyOnWriteArrayList<>();

    @Override
    public Map<String, String> start() {
        try {
            listen(0);
            return Map.of(
                "quarkus.rest-client.users.url", "http://127.0.0.1:" + port,
                "quarkus.rest-client.users.connect-timeout", "1000",
                "quarkus.rest-client.users.read-timeout", "1000");
        } catch (IOException exception) {
            throw new IllegalStateException("Could not start the Users stub", exception);
        }
    }

    @Override
    public void stop() {
        shutDown();
    }

    static void reset() throws IOException {
        status = 204;
        delayMillis = 0;
        authorizationHeaders.clear();
        if (server == null) {
            listen(port);
        }
    }

    static void respondWith(int newStatus) {
        status = newStatus;
    }

    static void delayAnswersBy(long millis) {
        delayMillis = millis;
    }

    static void shutDown() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    static List<String> receivedAuthorizationHeaders() {
        return List.copyOf(authorizationHeaders);
    }

    private static void listen(int requestedPort) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), requestedPort), 0);
        port = server.getAddress().getPort();
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext(PATH, exchange -> {
            authorizationHeaders.add(exchange.getRequestHeaders().getFirst("Authorization"));
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
    }
}
