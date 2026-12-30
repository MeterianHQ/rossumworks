package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class BoardViewTest {

    @Test
    void eachValueGivesItsView() {
        assertThat(BoardView.find("stages")).contains(BoardView.STAGES);
        assertThat(BoardView.find("classic")).contains(BoardView.CLASSIC);
        assertThat(BoardView.find("factory-floor")).contains(BoardView.FACTORY_FLOOR);
    }

    @Test
    void anUnknownValueGivesNoView() {
        assertThat(BoardView.find("Classic")).isEmpty();
        assertThat(BoardView.find("")).isEmpty();
        assertThat(BoardView.find("my-work")).isEmpty();
    }

    @Test
    void eachViewHasItsValueAndItsDisplayName() {
        assertThat(BoardView.STAGES.value()).isEqualTo("stages");
        assertThat(BoardView.STAGES.displayName()).isEqualTo("Stages");
        assertThat(BoardView.CLASSIC.value()).isEqualTo("classic");
        assertThat(BoardView.CLASSIC.displayName()).isEqualTo("Classic");
        assertThat(BoardView.FACTORY_FLOOR.value()).isEqualTo("factory-floor");
        assertThat(BoardView.FACTORY_FLOOR.displayName()).isEqualTo("Factory floor");
    }

    @Test
    void theSettingsPageShowsTheViewsInThisOrder() {
        assertThat(BoardView.values()).containsExactly(BoardView.STAGES, BoardView.CLASSIC,
                BoardView.FACTORY_FLOOR);
    }
}
