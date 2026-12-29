package com.meterian.factory.web;

import com.meterian.factory.web.ActionFormReader.BodyTooLargeException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.util.Optional;

/** Takes the form of the board view on the Settings page, and keeps the chosen view in a cookie of the browser. */
final class BoardViewHandler implements HttpHandler {

    static final String ADDRESS = "/board-view";

    private final PageLogin login;
    private final ActionFormReader formReader = new ActionFormReader();

    BoardViewHandler(PageLogin login) {
        this.login = login;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!ADDRESS.equals(exchange.getRequestURI().getPath())) {
                HttpAnswers.sendStatus(exchange, 404);
            } else if (!"POST".equals(exchange.getRequestMethod())) {
                HttpAnswers.sendMethodNotAllowed(exchange, "POST");
            } else if (!login.isLoggedIn(exchange.getRequestHeaders())) {
                HttpAnswers.sendStatus(exchange, 401);
            } else {
                saveView(exchange);
            }
        }
    }

    /** After the change, the browser goes back to the Settings page, as after the other controls. */
    private void saveView(HttpExchange exchange) throws IOException {
        Optional<BoardView> view;
        try {
            view = formReader.readField(exchange.getRequestBody(), BoardViewSelection.PARAMETER_NAME)
                    .flatMap(BoardView::find);
        } catch (BodyTooLargeException exception) {
            HttpAnswers.sendMessagePage(exchange, 413, exception.getMessage());
            return;
        }
        if (view.isEmpty()) {
            HttpAnswers.sendStatus(exchange, 400);
            return;
        }
        exchange.getResponseHeaders().set("Set-Cookie", BoardViewSelection.writeCookie(view.get()));
        HttpAnswers.sendRedirect(exchange, PageName.SETTINGS.address());
    }
}
