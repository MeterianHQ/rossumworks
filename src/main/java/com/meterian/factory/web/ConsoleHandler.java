package com.meterian.factory.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;

/** Serves the lines of the console at /console. page.js reads them only when the console is open. */
final class ConsoleHandler implements HttpHandler {

    private static final String CONSOLE_PATH = "/console";

    private final PageLogin login;
    private final ConsoleRenderer renderer;

    ConsoleHandler(PageLogin login, ConsoleRenderer renderer) {
        this.login = login;
        this.renderer = renderer;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!CONSOLE_PATH.equals(exchange.getRequestURI().getPath())) {
                HttpAnswers.sendStatus(exchange, 404);
            } else if (!"GET".equals(exchange.getRequestMethod())) {
                HttpAnswers.sendMethodNotAllowed(exchange, "GET");
            } else if (!login.isLoggedIn(exchange.getRequestHeaders())) {
                HttpAnswers.sendStatus(exchange, 401);
            } else {
                HttpAnswers.sendHtml(exchange, 200, renderer.render());
            }
        }
    }
}
