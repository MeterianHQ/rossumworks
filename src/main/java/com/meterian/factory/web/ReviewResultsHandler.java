package com.meterian.factory.web;

import com.meterian.factory.reviews.ReviewResultsStore;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Serves the review results of an issue at /reviews/&lt;issue number&gt;. */
final class ReviewResultsHandler implements HttpHandler {

    static final String READ_FAILURE = "The worker cannot read the review results.";

    private static final System.Logger LOGGER = System.getLogger(ReviewResultsHandler.class.getName());
    /** Only digits, so an address cannot select a file outside the folder. Nine digits always fit an int. */
    private static final Pattern ADDRESS = Pattern.compile("/reviews/([1-9][0-9]{0,8})");

    private final PageLogin login;
    private final ReviewResultsStore store;
    private final ReviewResultsPage page;

    ReviewResultsHandler(PageLogin login, ReviewResultsStore store, ReviewResultsPage page) {
        this.login = login;
        this.store = store;
        this.page = page;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            Matcher address = ADDRESS.matcher(exchange.getRequestURI().getPath());
            if (!address.matches()) {
                HttpAnswers.sendStatus(exchange, 404);
            } else if (!"GET".equals(exchange.getRequestMethod())) {
                HttpAnswers.sendMethodNotAllowed(exchange, "GET");
            } else if (!login.isLoggedIn(exchange.getRequestHeaders())) {
                HttpAnswers.sendRedirect(exchange, "/login");
            } else {
                serveResults(exchange, Integer.parseInt(address.group(1)));
            }
        }
    }

    private void serveResults(HttpExchange exchange, int issueNumber) throws IOException {
        String html;
        try {
            html = page.render(issueNumber, store.read(issueNumber));
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The review results of the issue #" + issueNumber
                    + " cannot be read: " + exception);
            HttpAnswers.sendMessagePage(exchange, 500, READ_FAILURE);
            return;
        }
        HttpAnswers.sendHtml(exchange, 200, html);
    }
}
