package com.meterian.factory.web;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * Serves the pages of the side bar and their contents. Without the login, a page goes to /login and a content
 * gives 401. page.js reads a content with fetch, and a redirect would put the login page into the content.
 */
final class PageHandler implements HttpHandler {

    /** The page.js of this version sends this header on each fetch. The value changes with the frame. */
    private static final String FRAME_MARKER_NAME = "X-Page-Frame";
    private static final String FRAME_MARKER_VALUE = "3";

    private final PageLogin login;
    private final PageModelSource models;
    private final Map<String, BiFunction<PageModel, BoardViewSelection, String>> pagesByAddress;
    private final Map<String, BiFunction<PageModel, BoardViewSelection, String>> contentsByAddress;

    PageHandler(PageLogin login, PageModelSource models, WebPages pages) {
        this.login = login;
        this.models = models;
        this.pagesByAddress = Map.of(
                PageName.BOARD.address(), pages.board()::renderPage,
                PageName.CONSOLE.address(), (model, selection) -> pages.console().renderPage(model),
                PageName.SETTINGS.address(), pages.settings()::renderPage);
        this.contentsByAddress = Map.of(
                PageName.BOARD.contentAddress(), pages.board()::renderBoard,
                PageName.CONSOLE.contentAddress(), (model, selection) -> pages.console().renderContent(model),
                PageName.SETTINGS.contentAddress(), pages.settings()::renderContent);
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String address = exchange.getRequestURI().getPath();
            if (pagesByAddress.containsKey(address)) {
                servePage(exchange, pagesByAddress.get(address));
            } else if (contentsByAddress.containsKey(address)) {
                serveContent(exchange, contentsByAddress.get(address));
            } else {
                HttpAnswers.sendStatus(exchange, 404);
            }
        }
    }

    private void servePage(HttpExchange exchange, BiFunction<PageModel, BoardViewSelection, String> page)
            throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            HttpAnswers.sendMethodNotAllowed(exchange, "GET");
        } else if (isFetchedByScript(exchange)) {
            HttpAnswers.sendStatus(exchange, 401);
        } else if (!login.isLoggedIn(exchange.getRequestHeaders())) {
            HttpAnswers.sendRedirect(exchange, "/login");
        } else {
            HttpAnswers.sendHtml(exchange, 200, page.apply(readModel(exchange), readSelection(exchange)));
        }
    }

    /**
     * An old page.js fetches a page address. The 401 makes it reload the tab with the new frame. A browser sends
     * Sec-Fetch-Mode only to a secure address, so over plain HTTP on the LAN the Accept header tells a fetch from a
     * navigation: only a navigation asks for text/html.
     */
    private static boolean isFetchedByScript(HttpExchange exchange) {
        Headers requestHeaders = exchange.getRequestHeaders();
        String fetchMode = requestHeaders.getFirst("Sec-Fetch-Mode");
        if (fetchMode != null) {
            return !"navigate".equals(fetchMode);
        }
        String accept = requestHeaders.getFirst("Accept");
        return accept != null && !accept.contains("text/html");
    }

    /** An old page.js fetches /board without the marker. The 401 makes it reload the tab with the new frame. */
    private static boolean hasCurrentFrameMarker(HttpExchange exchange) {
        return FRAME_MARKER_VALUE.equals(exchange.getRequestHeaders().getFirst(FRAME_MARKER_NAME));
    }

    private void serveContent(HttpExchange exchange, BiFunction<PageModel, BoardViewSelection, String> content)
            throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            HttpAnswers.sendMethodNotAllowed(exchange, "GET");
        } else if (isFetchedByScript(exchange) && !hasCurrentFrameMarker(exchange)) {
            HttpAnswers.sendStatus(exchange, 401);
        } else if (!login.isLoggedIn(exchange.getRequestHeaders())) {
            HttpAnswers.sendStatus(exchange, 401);
        } else {
            HttpAnswers.sendHtml(exchange, 200, content.apply(readModel(exchange), readSelection(exchange)));
        }
    }

    private PageModel readModel(HttpExchange exchange) {
        return models.read(ViewerLocation.isThisMachine(exchange));
    }

    private static BoardViewSelection readSelection(HttpExchange exchange) {
        return BoardViewSelection.read(exchange.getRequestURI(), exchange.getRequestHeaders());
    }
}
