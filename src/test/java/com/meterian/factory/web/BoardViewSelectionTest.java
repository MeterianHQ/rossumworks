package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.Headers;
import java.net.URI;
import org.junit.jupiter.api.Test;

class BoardViewSelectionTest {

    private static Headers cookies(String value) {
        Headers headers = new Headers();
        headers.add("Cookie", value);
        return headers;
    }

    @Test
    void withoutAParameterAndACookieTheViewIsStages() {
        BoardViewSelection selection = BoardViewSelection.read(URI.create("/board"), new Headers());

        assertThat(selection).isEqualTo(BoardViewSelection.DEFAULT);
        assertThat(selection.boardContentAddress()).isEqualTo("/board");
    }

    @Test
    void theCookieGivesTheShownViewAndTheSavedView() {
        BoardViewSelection selection = BoardViewSelection.read(URI.create("/"),
                cookies("factory-session=abc; board-view=classic"));

        assertThat(selection.shown()).isEqualTo(BoardView.CLASSIC);
        assertThat(selection.saved()).isEqualTo(BoardView.CLASSIC);
        assertThat(selection.inAddress()).isFalse();
        assertThat(selection.boardContentAddress()).isEqualTo("/board");
    }

    @Test
    void theParameterHasPriorityOverTheCookieAndDoesNotChangeTheSavedView() {
        BoardViewSelection selection = BoardViewSelection.read(URI.create("/?view=stages"),
                cookies("board-view=classic"));

        assertThat(selection.shown()).isEqualTo(BoardView.STAGES);
        assertThat(selection.saved()).isEqualTo(BoardView.CLASSIC);
        assertThat(selection.boardContentAddress()).isEqualTo("/board?view=stages");
    }

    @Test
    void anUnknownParameterGivesStages() {
        BoardViewSelection selection = BoardViewSelection.read(URI.create("/?view=other"),
                cookies("board-view=classic"));

        assertThat(selection.shown()).isEqualTo(BoardView.STAGES);
        assertThat(selection.boardContentAddress()).isEqualTo("/board?view=stages");
    }

    @Test
    void anUnknownCookieGivesStages() {
        BoardViewSelection selection = BoardViewSelection.read(URI.create("/"), cookies("board-view=other"));

        assertThat(selection.shown()).isEqualTo(BoardView.STAGES);
        assertThat(selection.saved()).isEqualTo(BoardView.STAGES);
    }

    @Test
    void theParameterCanComeAfterOtherParameters() {
        BoardViewSelection selection = BoardViewSelection.read(URI.create("/board?x=1&view=classic"), new Headers());

        assertThat(selection.shown()).isEqualTo(BoardView.CLASSIC);
    }

    @Test
    void theCookieHasTheAttributesOfTheLoginCookieAndLastsOneYear() {
        assertThat(BoardViewSelection.writeCookie(BoardView.CLASSIC))
                .isEqualTo("board-view=classic; Max-Age=31536000; Path=/; HttpOnly; SameSite=Strict");
    }

    @Test
    void theCookieCanComeInASecondCookieHeader() {
        Headers headers = cookies("factory-session=abc");
        headers.add("Cookie", "other=1; board-view=classic");

        assertThat(BoardViewSelection.read(URI.create("/"), headers).shown()).isEqualTo(BoardView.CLASSIC);
    }

    @Test
    void anEmptyCookieOrAnEmptyParameterGivesStages() {
        assertThat(BoardViewSelection.read(URI.create("/"), cookies("board-view=")).shown()).isEqualTo(BoardView.STAGES);
        assertThat(BoardViewSelection.read(URI.create("/?view="), cookies("board-view=classic")).shown())
                .isEqualTo(BoardView.STAGES);
    }
}
