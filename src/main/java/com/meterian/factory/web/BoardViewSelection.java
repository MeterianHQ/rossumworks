package com.meterian.factory.web;

import com.sun.net.httpserver.Headers;
import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * The view of the board for one request. The parameter view of the address has priority over the cookie board-view.
 * An unknown value gives Stages.
 *
 * @param shown     the view that the board shows
 * @param saved     the view of the cookie, which the Settings page shows as selected
 * @param inAddress true when the address has the parameter view
 */
record BoardViewSelection(BoardView shown, BoardView saved, boolean inAddress) {

    static final String PARAMETER_NAME = "view";
    static final String COOKIE_NAME = "board-view";
    static final BoardViewSelection DEFAULT = new BoardViewSelection(BoardView.STAGES, BoardView.STAGES, false);

    private static final Duration COOKIE_LIFETIME = Duration.ofDays(365);

    static BoardViewSelection read(URI address, Headers requestHeaders) {
        BoardView saved = readCookie(requestHeaders).flatMap(BoardView::find).orElse(BoardView.STAGES);
        Optional<String> parameter = readParameter(address);
        BoardView shown = parameter.map(value -> BoardView.find(value).orElse(BoardView.STAGES)).orElse(saved);
        return new BoardViewSelection(shown, saved, parameter.isPresent());
    }

    /** The live updates fetch this address, so that they keep the view of the address of the page. */
    String boardContentAddress() {
        String address = PageName.BOARD.contentAddress();
        return inAddress ? address + "?" + PARAMETER_NAME + "=" + shown.value() : address;
    }

    /** The cookie has the same attributes as the login cookie. */
    static String writeCookie(BoardView view) {
        return COOKIE_NAME + "=" + view.value() + "; Max-Age=" + COOKIE_LIFETIME.toSeconds()
                + "; Path=/; HttpOnly; SameSite=Strict";
    }

    private static Optional<String> readParameter(URI address) {
        String query = address.getRawQuery();
        if (query == null) {
            return Optional.empty();
        }
        String prefix = PARAMETER_NAME + "=";
        return Arrays.stream(query.split("&"))
                .filter(field -> field.startsWith(prefix))
                .map(field -> field.substring(prefix.length()))
                .findFirst();
    }

    private static Optional<String> readCookie(Headers requestHeaders) {
        String prefix = COOKIE_NAME + "=";
        List<String> cookieHeaders = Optional.ofNullable(requestHeaders.get("Cookie")).orElse(List.of());
        return cookieHeaders.stream()
                .flatMap(header -> Arrays.stream(header.split(";")))
                .map(String::trim)
                .filter(cookie -> cookie.startsWith(prefix))
                .map(cookie -> cookie.substring(prefix.length()))
                .findFirst();
    }
}
