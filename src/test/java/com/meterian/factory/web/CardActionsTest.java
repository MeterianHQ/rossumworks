package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.board.IssueCard;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.testing.RecordStates;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CardActionsTest {

    private static final int ISSUE_NUMBER = 12;
    private static final String APPROVE_LABEL = "factory:approve";

    private static IssueCard card(String stateName, String... labels) {
        IssueRecord record = RecordStates.queued(ISSUE_NUMBER).withAgentSessionStarted();
        IssueRecord working = RecordStates.move(record, "implement");
        return new IssueCard(ISSUE_NUMBER, "Title", Set.of(labels), RecordStates.move(working, stateName),
                Optional.empty());
    }

    private static CardActions actionsOf(IssueCard card, PageModel model) {
        return new CardActions(card, model, BoardViewSelection.DEFAULT);
    }

    @Test
    void anIssueThatWaitsForApprovalHasApproveBlockAndTheTwoEnterButtons() {
        IssueCard card = card("waits-for-approval");

        CardActions actions = actionsOf(card, new PageModelBuilder().cards(card).build());

        assertThat(actions.possibleActions()).containsExactly(PageAction.APPROVE, PageAction.BLOCK,
                PageAction.ENTER_TERMINAL, PageAction.ENTER_BROWSER);
        assertThat(actions.isSuspended()).isFalse();
        assertThat(actions.requestLines()).isEmpty();
    }

    @Test
    void aBlockedIssueHasStartAgainAndContinue() {
        IssueCard card = card("blocked");

        CardActions actions = actionsOf(card, new PageModelBuilder().cards(card).inBlockTarget(ISSUE_NUMBER).build());

        assertThat(actions.possibleActions()).contains(PageAction.START_AGAIN, PageAction.CONTINUE)
                .doesNotContain(PageAction.APPROVE, PageAction.BLOCK);
    }

    @Test
    void aSentRequestSuspendsTheCardAndDisablesItsButtons() {
        IssueCard card = card("waits-for-approval", APPROVE_LABEL);
        PageModel model = new PageModelBuilder().cards(card)
                .rememberedLabels(Map.of(ISSUE_NUMBER, Set.of(APPROVE_LABEL))).build();

        CardActions actions = actionsOf(card, model);

        assertThat(actions.isSuspended()).isTrue();
        assertThat(actions.requestLines()).containsExactly(PageAction.APPROVE.requestSentence().orElseThrow());
        assertThat(actions.possibleActions()).doesNotContain(PageAction.APPROVE);
        assertThat(actions.renderForm(PageAction.BLOCK)).contains("<button disabled>Block</button>");
    }

    @Test
    void theFormOfBlockAsksForAConfirmationAndSendsTheFingerprint() {
        IssueCard card = card("waits-for-approval");

        String form = actionsOf(card, new PageModelBuilder().cards(card).build()).renderForm(PageAction.BLOCK);

        assertThat(form).isEqualTo("<form method=\"post\" action=\"/issues/12/block\" data-key=\"block\""
                + " class=\"confirm-block\" data-issue=\"12\"><input type=\"hidden\" name=\"state\" value=\""
                + CardFingerprint.of(card) + "\"><button>Block</button></form>");
    }

    @Test
    void theFormOfAPlaceHasATooltipAndMarksTheCurrentPlace() {
        IssueCard card = card("waits-for-approval");
        CardActions actions = actionsOf(card, new PageModelBuilder().cards(card).build());

        assertThat(actions.renderForm(PageAction.ENTER_BROWSER)).contains(" target=\"_blank\">")
                .contains("<button data-tip=\"" + PageAction.ENTER_BROWSER.tooltip() + "\"");
        assertThat(actions.renderForm(PageAction.OPEN_TERMINAL, true)).contains("<button class=\"current\" data-tip=");
    }
}
