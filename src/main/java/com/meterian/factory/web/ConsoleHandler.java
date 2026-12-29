package com.meterian.factory.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;

/** Serves the lines of the console at /console/lines. page.js reads them only on the Console page. */
final class ConsoleHandler implements HttpHandler {

    static final String LINES_ADDRESS = "/console/lines";

    private final PageLogin login;
    private final ConsoleRenderer renderer;

    ConsoleHandler(PageLogin login, ConsoleRenderer renderer) {
        this.login = login;
        this.renderer = renderer;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!LINES_ADDRESS.equals(exchange.getRequestURI().getPath())) {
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
