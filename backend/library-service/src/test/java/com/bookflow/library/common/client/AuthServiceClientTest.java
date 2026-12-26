package com.bookflow.library.common.client;

import com.bookflow.library.config.LibraryProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AuthServiceClientTest {

    private HttpServer stubAuthServer;

    @AfterEach
    void tearDown() {
        if (stubAuthServer != null) {
            stubAuthServer.stop(0);
        }
    }

    @Test
    void returnsFalseWhenAuthServiceReportsDisabledUser() throws Exception {
        UUID userId = UUID.randomUUID();
        stubAuthServer = startStub("{\"userId\":\"" + userId + "\",\"enabled\":false}");

        AuthServiceClient client = createClient("http://127.0.0.1:" + stubAuthServer.getAddress().getPort());
        assertThat(client.isUserActive(userId)).isFalse();
    }

    @Test
    void returnsTrueWhenAuthServiceReportsEnabledUser() throws Exception {
        UUID userId = UUID.randomUUID();
        stubAuthServer = startStub("{\"userId\":\"" + userId + "\",\"enabled\":true}");

        AuthServiceClient client = createClient("http://127.0.0.1:" + stubAuthServer.getAddress().getPort());
        assertThat(client.isUserActive(userId)).isTrue();
    }

    @Test
    void failsSafeReturningTrueWhenAuthServiceIsUnreachable() {
        AuthServiceClient client = createClient("http://127.0.0.1:1");
        assertThat(client.isUserActive(UUID.randomUUID())).isTrue();
    }

    private AuthServiceClient createClient(String baseUrl) {
        LibraryProperties props = new LibraryProperties();
        props.getAuthService().setBaseUrl(baseUrl);
        props.getAuthService().setConnectTimeoutMs(500);
        props.getAuthService().setReadTimeoutMs(500);
        return new AuthServiceClient(props);
    }

    private HttpServer startStub(String jsonBody) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/internal/users/", exchange -> {
            byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        return server;
    }
}
