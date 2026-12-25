package com.meterian.factory.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.state.StatusComment;
import com.meterian.factory.testing.RecordStates;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FactoryCommentTest {

    @Test
    void recognizesEachCommentOfAFactory() {
        assertThat(List.of(StatusComment.render(RecordStates.queued(7), Map.of(), List.of()),
                QuestionComment.render("Which greeting?"), LiveComment.render("https://claude.ai/code/session_7"),
                FactoryComment.renderStop("factory-bot")))
                .allMatch(FactoryComment::isFromAFactory);
    }

    @Test
    void aCommentOfAPersonIsNotFromAFactory() {
        assertThat(List.of("Use a formal greeting.", "The factory of `factory-bot` is slow.",
                DecisionsComment.render("Use a formal greeting."),
                "I answer: The agent asks this question:\n\nWhich greeting?"))
                .noneMatch(FactoryComment::isFromAFactory);
    }
}
