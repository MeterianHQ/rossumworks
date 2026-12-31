package com.meterian.factory.web;

import com.meterian.factory.account.AvatarImage;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Serves the avatar of the factory. The browser loads an image without the headers of page.js, so this address needs
 * only the login.
 */
final class AvatarHandler implements HttpHandler {

    static final String ADDRESS = "/settings/avatar";

    private final PageLogin login;
    private final Supplier<Optional<AvatarImage>> avatar;

    AvatarHandler(PageLogin login, Supplier<Optional<AvatarImage>> avatar) {
        this.login = login;
        this.avatar = avatar;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!ADDRESS.equals(exchange.getRequestURI().getPath())) {
                HttpAnswers.sendStatus(exchange, 404);
            } else if (!"GET".equals(exchange.getRequestMethod())) {
                HttpAnswers.sendMethodNotAllowed(exchange, "GET");
            } else if (!login.isLoggedIn(exchange.getRequestHeaders())) {
                HttpAnswers.sendStatus(exchange, 401);
            } else {
                serveAvatar(exchange);
            }
        }
    }

    private void serveAvatar(HttpExchange exchange) throws IOException {
        Optional<AvatarImage> image = avatar.get();
        if (image.isPresent()) {
            sendImage(exchange, image.get());
        } else {
            HttpAnswers.sendStatus(exchange, 404);
        }
    }

    /** The browser keeps the image. The page gives a new image a new version in its address. */
    private static void sendImage(HttpExchange exchange, AvatarImage image) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", image.contentType());
        exchange.getResponseHeaders().set("Cache-Control", "private, max-age=3600");
        exchange.sendResponseHeaders(200, image.content().length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(image.content());
        }
    }
}
