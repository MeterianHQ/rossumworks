package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.board.IssueCard;
import com.meterian.factory.definition.Condition;
import com.meterian.factory.definition.StageNames;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.testing.RecordStates;
import com.meterian.factory.workflow.WorkStop;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BoardColumnsTest {

    private static final WorkStop WAITING_IN_REVIEW = new WorkStop(Condition.WAITING, "review", "in-review");
    private static final WorkStop LIVE_IN_PROGRESS = new WorkStop(Condition.LIVE, "implement", "in-progress");
    private static final WorkStop BLOCKED_IN_REVIEW = new WorkStop(Condition.BLOCKED, "review", "in-review");

    private static IssueCard queuedCard(int issueNumber) {
        IssueRecord record = RecordStates.queued(issueNumber);
        return new IssueCard(issueNumber, "Title " + issueNumber, Set.of("factory"), record, Optional.empty());
    }

    @Test
    void stagesShowsQueuedAndTheStages() {
        PageModel model = new PageModelBuilder().build();

        assertThat(new BoardColumns(model, BoardView.STAGES).columns())
                .containsExactly("queued", "in-progress", "in-review", "done");
    }

    @Test
    void classicPutsWaitsForYouAndBlockedBeforeTheLastStage() {
        PageModel model = new PageModelBuilder().build();

        assertThat(new BoardColumns(model, BoardView.CLASSIC).columns()).containsExactly("queued", "in-progress",
                "in-review", BoardColumns.WAITS_FOR_YOU, BoardColumns.BLOCKED, "done");
    }

    @Test
    void classicWithOneStagePutsTheTwoColumnsBeforeIt() {
        PageModel model = new PageModelBuilder().columns("queued", "finished").build();

        assertThat(new BoardColumns(model, BoardView.CLASSIC).columns())
                .containsExactly("queued", BoardColumns.WAITS_FOR_YOU, BoardColumns.BLOCKED, "finished");
    }

    @Test
    void classicWithoutADefinitionPutsTheTwoColumnsAfterQueued() {
        PageModel model = new PageModelBuilder().columns("queued").build();

        assertThat(new BoardColumns(model, BoardView.CLASSIC).columns())
                .containsExactly("queued", BoardColumns.WAITS_FOR_YOU, BoardColumns.BLOCKED);
    }

    @Test
    void stagesPutsAStoppedCardInTheColumnOfItsStage() {
        PageModel model = new PageModelBuilder().cards(queuedCard(1), queuedCard(2), queuedCard(3))
                .stops(Map.of(1, WAITING_IN_REVIEW, 2, LIVE_IN_PROGRESS, 3, BLOCKED_IN_REVIEW)).build();
        BoardColumns columns = new BoardColumns(model, BoardView.STAGES);

        assertThat(columns.columnOf(model.board().cards().get(0))).isEqualTo("in-review");
        assertThat(columns.columnOf(model.board().cards().get(1))).isEqualTo("in-progress");
        assertThat(columns.columnOf(model.board().cards().get(2))).isEqualTo("in-review");
    }

    @Test
    void classicPutsWaitingAndLiveInWaitsForYouAndBlockedInBlocked() {
        PageModel model = new PageModelBuilder().cards(queuedCard(1), queuedCard(2), queuedCard(3))
                .stops(Map.of(1, WAITING_IN_REVIEW, 2, LIVE_IN_PROGRESS, 3, BLOCKED_IN_REVIEW)).build();
        BoardColumns columns = new BoardColumns(model, BoardView.CLASSIC);

        assertThat(columns.columnOf(model.board().cards().get(0))).isEqualTo(BoardColumns.WAITS_FOR_YOU);
        assertThat(columns.columnOf(model.board().cards().get(1))).isEqualTo(BoardColumns.WAITS_FOR_YOU);
        assertThat(columns.columnOf(model.board().cards().get(2))).isEqualTo(BoardColumns.BLOCKED);
    }

    @Test
    void aCardThatWorksHasTheColumnOfItsStageInEachView() {
        PageModel model = new PageModelBuilder().cards(queuedCard(4)).build();
        IssueCard card = model.board().cards().getFirst();

        assertThat(new BoardColumns(model, BoardView.STAGES).columnOf(card)).isEqualTo("queued");
        assertThat(new BoardColumns(model, BoardView.CLASSIC).columnOf(card)).isEqualTo("queued");
    }

    @Test
    void aStageThatIsNotInTheNewestDefinitionGetsAnExtraColumnAtTheEndInEachView() {
        WorkStop stopInOldStage = new WorkStop(Condition.WAITING, "check", "old-stage");
        PageModel model = new PageModelBuilder().cards(queuedCard(5)).stops(Map.of(5, stopInOldStage)).build();

        assertThat(new BoardColumns(model, BoardView.STAGES).columns()).endsWith("done", "old-stage");
        assertThat(new BoardColumns(model, BoardView.CLASSIC).columns()).endsWith("done")
                .doesNotContain("old-stage");
    }

    @Test
    void aStageNamedBlockedKeepsItsOwnColumnNextToTheClassicColumn() {
        PageModel model = new PageModelBuilder().columns("queued", "blocked", "done").build();

        assertThat(new BoardColumns(model, BoardView.CLASSIC).columns())
                .containsExactly("queued", "blocked", BoardColumns.WAITS_FOR_YOU, BoardColumns.BLOCKED, "done");
    }

    @Test
    void theClassicColumnsHaveTheNamesAndTheStylesOfVersionOne() {
        assertThat(BoardColumns.displayName(BoardColumns.WAITS_FOR_YOU)).isEqualTo("Waits for you");
        assertThat(BoardColumns.displayName(BoardColumns.BLOCKED)).isEqualTo("Blocked");
        assertThat(BoardColumns.displayName("in-review")).isEqualTo("In review");
        assertThat(BoardColumns.styleName(BoardColumns.WAITS_FOR_YOU)).isEqualTo("waits-for-you");
        assertThat(BoardColumns.styleName(BoardColumns.BLOCKED)).isEqualTo("blocked");
        assertThat(BoardColumns.styleName("in-review")).isEqualTo("in-review");
    }

    @Test
    void classicGivesAnExtraColumnAfterTheLastStageToACardThatWorksInAStageThatIsNotInTheDefinition() {
        IssueRecord record = RecordStates.queued(6).withMove("old-state", Optional.empty(), "old-stage");
        IssueCard card = new IssueCard(6, "Title 6", Set.of("factory"), record, Optional.empty());
        PageModel model = new PageModelBuilder().cards(card).build();

        assertThat(new BoardColumns(model, BoardView.CLASSIC).columns()).containsExactly("queued", "in-progress",
                "in-review", BoardColumns.WAITS_FOR_YOU, BoardColumns.BLOCKED, "done", "old-stage");
    }

    @Test
    void theKeysOfTheClassicColumnsAreNotValidStageNames() {
        assertThat(StageNames.isValid(BoardColumns.WAITS_FOR_YOU)).isFalse();
        assertThat(StageNames.isValid(BoardColumns.BLOCKED)).isFalse();
    }

    @Test
    void classicPutsABlockedCardWithoutItsDefinitionInBlockedWithNoExtraColumn() {
        IssueRecord record = RecordStates.queued(7).withMove("blocked", Optional.empty(), "blocked");
        IssueCard card = new IssueCard(7, "Title 7", Set.of("factory"), record, Optional.empty());
        WorkStop stopWithoutDefinition = new WorkStop(Condition.BLOCKED, "blocked", "blocked");
        PageModel model = new PageModelBuilder().columns("queued").cards(card).stops(Map.of(7, stopWithoutDefinition))
                .build();
        BoardColumns columns = new BoardColumns(model, BoardView.CLASSIC);

        assertThat(columns.columnOf(card)).isEqualTo(BoardColumns.BLOCKED);
        assertThat(columns.columns()).containsExactly("queued", BoardColumns.WAITS_FOR_YOU, BoardColumns.BLOCKED);
    }
}
