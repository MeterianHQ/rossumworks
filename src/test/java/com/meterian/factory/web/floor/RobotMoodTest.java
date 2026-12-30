package com.meterian.factory.web.floor;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.board.IssueCard;
import com.meterian.factory.definition.Condition;
import com.meterian.factory.web.BoardViewSelection;
import com.meterian.factory.web.CardActions;
import com.meterian.factory.web.PageModel;
import com.meterian.factory.web.PageModelBuilder;
import com.meterian.factory.workflow.WorkStop;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RobotMoodTest {

    private static final String BLOCK_LABEL = "factory:block";

    private static RobotMood moodOf(PageModelBuilder builder, IssueCard card) {
        PageModel model = builder.cards(card).build();
        FloorRoom room = FloorRooms.of(model).stream().filter(found -> found.cards().contains(card)).findFirst()
                .orElseThrow();
        return RobotMood.of(card, room, model, new CardActions(card, model, BoardViewSelection.DEFAULT));
    }

    private static RobotMood moodOfStopped(IssueCard card, WorkStop stop) {
        return moodOf(new PageModelBuilder().stops(Map.of(card.issueNumber(), stop)), card);
    }

    @Test
    void aCardThatWaitsForApprovalAsksForIt() {
        RobotMood mood = moodOfStopped(FloorCards.inState(1, "waits-for-approval"), FloorCards.WAITS_IN_REVIEW);

        assertThat(mood).isEqualTo(RobotMood.APPROVAL);
        assertThat(mood.bubble()).isEqualTo("Please approve!");
    }

    @Test
    void aCardThatWaitsWithoutTheButtonApproveNeedsYou() {
        RobotMood mood = moodOfStopped(FloorCards.inStage(1, "waits-for-you"),
                new WorkStop(Condition.WAITING, "question", "in-progress"));

        assertThat(mood).isEqualTo(RobotMood.WAITING);
        assertThat(mood.bubble()).isEqualTo("I need you!");
    }

    @Test
    void aLiveCardAndABlockedCardTellTheirCondition() {
        RobotMood live = moodOfStopped(FloorCards.inState(1, "live"), FloorCards.LIVE_IN_PROGRESS);
        RobotMood blocked = moodOfStopped(FloorCards.inState(1, "blocked"), FloorCards.BLOCKED_IN_PROGRESS);

        assertThat(live).isEqualTo(RobotMood.LIVE);
        assertThat(live.bubble()).isEqualTo("Let us talk!");
        assertThat(blocked).isEqualTo(RobotMood.BLOCKED);
        assertThat(blocked.bubble()).isEqualTo("Blocked!");
    }

    @Test
    void aCardWithoutAStopShowsTheWorkOfItsRoom() {
        assertThat(moodOf(new PageModelBuilder(), FloorCards.queued(1))).isEqualTo(RobotMood.SLEEPS);
        assertThat(moodOf(new PageModelBuilder(), FloorCards.inState(1, "implement"))).isEqualTo(RobotMood.WORKS);
        assertThat(moodOf(new PageModelBuilder(), FloorCards.inState(1, "review"))).isEqualTo(RobotMood.CHECKS);
        assertThat(moodOf(new PageModelBuilder(), FloorCards.inState(1, "done"))).isEqualTo(RobotMood.DELIVERED);
        assertThat(moodOf(new PageModelBuilder(), FloorCards.inStage(1, "old-stage"))).isEqualTo(RobotMood.WORKS);

        assertThat(RobotMood.SLEEPS.bubble()).isEqualTo("Zzz…");
        assertThat(RobotMood.WORKS.bubble()).isEqualTo("I work…");
        assertThat(RobotMood.CHECKS.bubble()).isEqualTo("I check it…");
        assertThat(RobotMood.DELIVERED.bubble()).isEqualTo("Delivered!");
    }

    @Test
    void aSentRequestHasPriorityOverTheCondition() {
        IssueCard card = FloorCards.withLabel(FloorCards.recordInState(1, "waits-for-approval"), BLOCK_LABEL);
        PageModelBuilder builder = new PageModelBuilder().stops(Map.of(1, FloorCards.WAITS_IN_REVIEW))
                .rememberedLabels(Map.of(1, Set.of(BLOCK_LABEL)));

        RobotMood mood = moodOf(builder, card);

        assertThat(mood).isEqualTo(RobotMood.SENT);
        assertThat(mood.bubble()).isEqualTo("Message received");
    }

    @Test
    void theStyleClassHasTheNameOfTheMood() {
        assertThat(RobotMood.BLOCKED.styleClass()).isEqualTo("mood-blocked");
    }
}
