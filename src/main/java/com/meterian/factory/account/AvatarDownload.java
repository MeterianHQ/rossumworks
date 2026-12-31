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
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/** Downloads the avatar one time, and keeps it in memory. The request does not contain the GitHub token. */
public final class AvatarDownload implements Supplier<Optional<AvatarImage>> {

    static final int SIZE_LIMIT = 1024 * 1024;

    private static final System.Logger LOGGER = System.getLogger(AvatarDownload.class.getName());
    private static final Duration DEFAULT_TIME_LIMIT = Duration.ofSeconds(30);
    private static final int HTTP_OK = 200;
    /** SVG is not in the list, because an SVG file can contain a script. */
    private static final Set<String> IMAGE_TYPES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp");

    private final HttpClient httpClient;
    private final Duration timeLimit;
    private volatile Optional<AvatarImage> avatar = Optional.empty();

    public AvatarDownload(HttpClient httpClient) {
        this(httpClient, DEFAULT_TIME_LIMIT);
    }

    AvatarDownload(HttpClient httpClient, Duration timeLimit) {
        this.httpClient = httpClient;
        this.timeLimit = timeLimit;
    }

    /** Downloads in the background, so that a slow download does not delay the start of the worker. */
    public Thread start(URI address) {
        return Thread.ofVirtual().name("avatar-download").start(() -> download(address));
    }

    @Override
    public Optional<AvatarImage> get() {
        return avatar;
    }

    /** The time limit includes the content of the image, because the timeout of a request ends at its headers. */
    private void download(URI address) {
        FutureTask<AvatarImage> request = new FutureTask<>(() -> requestImage(address));
        Thread.ofVirtual().name("avatar-request").start(request);
        try {
            avatar = Optional.of(request.get(timeLimit.toMillis(), TimeUnit.MILLISECONDS));
        } catch (TimeoutException exception) {
            request.cancel(true);
            reportFailure("the download did not end in " + timeLimit.toSeconds() + " seconds");
        } catch (ExecutionException exception) {
            reportFailure(exception.getCause().toString());
        } catch (InterruptedException exception) {
            request.cancel(true);
            Thread.currentThread().interrupt();
        }
    }

    private static void reportFailure(String reason) {
        LOGGER.log(System.Logger.Level.WARNING, "The worker cannot download the avatar: " + reason);
    }

    private AvatarImage requestImage(URI address) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(address).GET().build();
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
