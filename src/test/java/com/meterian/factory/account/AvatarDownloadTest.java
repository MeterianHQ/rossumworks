package com.meterian.factory.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AvatarDownloadTest {

    private static final byte[] CONTENT = {1, 2, 3};

    private final AvatarDownload download = new AvatarDownload(HttpClient.newHttpClient());
    private final AtomicBoolean requestHadAToken = new AtomicBoolean();
    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private void answer(int statusCode, String contentType, byte[] content) {
        server.createContext("/avatar", exchange -> {
            try (exchange) {
                requestHadAToken.set(exchange.getRequestHeaders().containsKey("Authorization"));
                exchange.getResponseHeaders().set("Content-Type", contentType);
                exchange.sendResponseHeaders(statusCode, content.length);
                exchange.getResponseBody().write(content);
            }
        });
    }

    private void downloadAvatar() throws InterruptedException {
        download.start(avatarAddress()).join();
    }

    private URI avatarAddress() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/avatar");
    }

    @Test
    void keepsTheImageAndSendsNoToken() throws Exception {
        answer(200, "image/png", CONTENT);

        downloadAvatar();

        assertThat(download.get()).hasValueSatisfying(image -> {
            assertThat(image.contentType()).isEqualTo("image/png");
            assertThat(image.content()).isEqualTo(CONTENT);
        });
        assertThat(requestHadAToken).isFalse();
    }

    @Test
    void acceptsAnImageOfTheLargestSize() throws Exception {
        answer(200, "image/jpeg", new byte[AvatarDownload.SIZE_LIMIT]);

        downloadAvatar();

        assertThat(download.get()).isPresent();
    }

    @Test
    void refusesAnImageAboveTheSizeLimit() throws Exception {
        answer(200, "image/jpeg", new byte[AvatarDownload.SIZE_LIMIT + 1]);

        downloadAvatar();

        assertThat(download.get()).isEmpty();
    }

    @Test
    void refusesAnSvgFile() throws Exception {
        answer(200, "image/svg+xml", CONTENT);

        downloadAvatar();

        assertThat(download.get()).isEmpty();
    }

    @Test
    void anErrorStatusGivesNoAvatar() throws Exception {
        answer(500, "image/png", CONTENT);

        downloadAvatar();

        assertThat(download.get()).isEmpty();
    }

    /** The server sends one byte again and again, so only a limit of the full download ends the request. */
    @Test
    void aDownloadThatDoesNotEndStopsAtTheTimeLimit() throws Exception {
        CountDownLatch connectionClosed = new CountDownLatch(1);
        server.createContext("/avatar", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "image/png");
            exchange.sendResponseHeaders(200, 0);
            sendBytesUntilTheConnectionCloses(exchange.getResponseBody());
            connectionClosed.countDown();
        });
        AvatarDownload shortDownload = new AvatarDownload(HttpClient.newHttpClient(), Duration.ofMillis(300));

        shortDownload.start(avatarAddress()).join();

        assertThat(shortDownload.get()).isEmpty();
        assertThat(connectionClosed.await(10, TimeUnit.SECONDS)).isTrue();
    }

    private static void sendBytesUntilTheConnectionCloses(OutputStream body) {
        try {
            while (true) {
                body.write(1);
                body.flush();
                Thread.sleep(20);
            }
        } catch (IOException exception) {
            return;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void anAddressWithoutAHostGivesNoAvatar() throws Exception {
        download.start(URI.create("avatar.png")).join();

        assertThat(download.get()).isEmpty();
    }
}
