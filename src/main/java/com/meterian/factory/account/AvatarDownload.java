package com.meterian.factory.account;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/** Downloads the avatar one time, and keeps it in memory. The request does not contain the GitHub token. */
public final class AvatarDownload implements Supplier<Optional<AvatarImage>> {

    static final int SIZE_LIMIT = 1024 * 1024;

    private static final System.Logger LOGGER = System.getLogger(AvatarDownload.class.getName());
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final int HTTP_OK = 200;
    /** SVG is not in the list, because an SVG file can contain a script. */
    private static final Set<String> IMAGE_TYPES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp");

    private final HttpClient httpClient;
    private volatile Optional<AvatarImage> avatar = Optional.empty();

    public AvatarDownload(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    /** Downloads in the background, so that a slow download does not delay the start of the worker. */
    public Thread start(URI address) {
        return Thread.ofVirtual().name("avatar-download").start(() -> download(address));
    }

    @Override
    public Optional<AvatarImage> get() {
        return avatar;
    }

    private void download(URI address) {
        try {
            avatar = Optional.of(requestImage(address));
        } catch (IOException | IllegalArgumentException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The worker cannot download the avatar: " + exception.getMessage());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private AvatarImage requestImage(URI address) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(address).timeout(REQUEST_TIMEOUT).GET().build();
        HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            if (response.statusCode() != HTTP_OK) {
                throw new IOException("the status is " + response.statusCode());
            }
            return new AvatarImage(readImageType(response), readContent(body));
        }
    }

    private static String readImageType(HttpResponse<?> response) throws IOException {
        String contentType = response.headers().firstValue("Content-Type").orElse("");
        if (!IMAGE_TYPES.contains(contentType)) {
            throw new IOException("the content type is \"" + contentType + "\"");
        }
        return contentType;
    }

    private static byte[] readContent(InputStream body) throws IOException {
        byte[] content = body.readNBytes(SIZE_LIMIT + 1);
        if (content.length > SIZE_LIMIT) {
            throw new IOException("the image has more than " + SIZE_LIMIT + " bytes");
        }
        return content;
    }
}
