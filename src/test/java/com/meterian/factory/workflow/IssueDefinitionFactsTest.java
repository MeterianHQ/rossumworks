package com.meterian.factory.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.definition.BuiltInDefinition;
import com.meterian.factory.definition.Condition;
import com.meterian.factory.definition.DefinitionLookup;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.testing.RecordStates;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class IssueDefinitionFactsTest {

    private static final int ISSUE_NUMBER = 12;

    private final IssueDefinitionFacts facts =
            new IssueDefinitionFacts(DefinitionLookup.builtInOnly(BuiltInDefinition.load()));

    private static IssueRecord stoppedRecord(String workState, String stoppedState) {
        return RecordStates.move(RecordStates.move(RecordStates.queued(ISSUE_NUMBER), workState), stoppedState);
    }

    @ParameterizedTest
    @CsvSource({
            "merge, waits-for-approval, WAITING, in-review",
            "merge, factory-change-approval, WAITING, in-review",
            "implement, text-changed, WAITING, in-progress",
            "implement, live, LIVE, in-progress",
            "review, blocked, BLOCKED, in-review"})
    void findsTheConditionAndThePlaceOfTheStop(String workState, String stoppedState, Condition condition, String stage) {
        assertThat(facts.findStop(stoppedRecord(workState, stoppedState)))
                .contains(new WorkStop(condition, workState, stage));
    }

    @Test
    void anIssueThatStopsBeforeItsFirstActionStopsInTheStartState() {
        IssueRecord blocked = RecordStates.move(RecordStates.queued(ISSUE_NUMBER), "blocked");

        assertThat(facts.findStop(blocked)).contains(new WorkStop(Condition.BLOCKED, "prepare", "in-progress"));
    }

    @ParameterizedTest
    @CsvSource({"implement", "review", "merge", "done"})
    void aStateThatWorksHasNoStop(String stateName) {
        assertThat(facts.findStop(RecordStates.move(RecordStates.queued(ISSUE_NUMBER), stateName))).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "waits-for-approval, WAITING, waits-for-you",
            "live, LIVE, waits-for-you",
            "blocked, BLOCKED, blocked"})
    void aStopKeepsItsConditionWhenTheDefinitionDoesNotLoad(String stoppedState, Condition condition, String stage) {
        assertThat(factsWithoutDefinition().findStop(stoppedRecord("review", stoppedState)))
                .contains(new WorkStop(condition, "review", stage));
    }

    @Test
    void aStateThatWorksHasNoStopWhenTheDefinitionDoesNotLoad() {
        IssueRecord inReview = RecordStates.move(RecordStates.queued(ISSUE_NUMBER), "review");

        assertThat(factsWithoutDefinition().findStop(inReview)).isEmpty();
    }

    @Test
    void aBlockWithoutADefinitionIsAStop() {
        IssueRecord blocked = RecordStates.blockWithoutDefinition(
                RecordStates.move(RecordStates.queued(ISSUE_NUMBER), "review"));

        assertThat(factsWithoutDefinition().findStop(blocked))
                .contains(new WorkStop(Condition.BLOCKED, "review", "blocked"));
        assertThat(facts.findStop(blocked)).contains(new WorkStop(Condition.BLOCKED, "review", "in-review"));
    }

    @Test
    void aStopKeepsItsConditionWhenTheDefinitionDoesNotHaveTheStates() {
        IssueRecord unknownState = stoppedRecord("implement", "blocked")
                .withMove("removed-state", Optional.empty(), "removed-stage");
        IssueRecord unknownWorkState = stoppedRecord("implement", "blocked").withPreviousState("removed-state");

        assertThat(facts.findStop(unknownState)).contains(new WorkStop(Condition.WAITING, "implement", "in-progress"));
        assertThat(facts.findStop(unknownWorkState))
                .contains(new WorkStop(Condition.BLOCKED, "removed-state", "blocked"));
    }

    private static IssueDefinitionFacts factsWithoutDefinition() {
        return new IssueDefinitionFacts(record -> {
            throw new IllegalStateException("The definition does not load.");
        });
    }
}
