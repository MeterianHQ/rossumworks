package com.meterian.factory.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.util.Map;

/**
 * Serves the forms of the two controls of the Settings page: the state of the factory, and the collection of new
 * issues. After an action, the browser goes back to the Settings page.
 */
final class SwitchHandler implements HttpHandler {

    private static final System.Logger LOGGER = System.getLogger(SwitchHandler.class.getName());
    private static final String FAILED_MESSAGE = "The action failed. See the log of the worker.";

    private final PageLogin login;
    private final Map<String, Runnable> actionsByPath;

    SwitchHandler(PageLogin login, PageActions actions) {
        this.login = login;
        this.actionsByPath = Map.of(
                "/factory/stop", actions::stopFactory,
                "/factory/start", actions::startFactory,
                "/collection/pause", actions::pauseCollection,
                "/collection/resume", actions::resumeCollection);
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            Runnable action = actionsByPath.get(exchange.getRequestURI().getPath());
            if (action == null) {
                HttpAnswers.sendStatus(exchange, 404);
            } else if (!"POST".equals(exchange.getRequestMethod())) {
                HttpAnswers.sendMethodNotAllowed(exchange, "POST");
            } else if (!login.isLoggedIn(exchange.getRequestHeaders())) {
                HttpAnswers.sendStatus(exchange, 401);
            } else {
                runAction(exchange, action);
            }
        }
    }

    /** An unexpected failure goes to the log. The page shows only a fixed message. */
    private void runAction(HttpExchange exchange, Runnable action) throws IOException {
        try {
            action.run();
            HttpAnswers.sendRedirect(exchange, PageName.SETTINGS.address());
        } catch (RuntimeException exception) {
            LOGGER.log(System.Logger.Level.ERROR, "The action " + exchange.getRequestURI().getPath() + " failed.",
                    exception);
            HttpAnswers.sendMessagePage(exchange, 500, FAILED_MESSAGE);
        }
    }
}
