package com.meterian.factory.web.floor;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.board.IssueCard;
import com.meterian.factory.definition.Condition;
import com.meterian.factory.testing.RecordStates;
import com.meterian.factory.web.PageModel;
import com.meterian.factory.web.PageModelBuilder;
import com.meterian.factory.workflow.WorkStop;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FloorRoomsTest {

    private static List<String> namesOf(PageModel model) {
        return FloorRooms.of(model).stream().map(FloorRoom::name).toList();
    }

    private static List<RoomKind> kindsOf(PageModel model) {
        return FloorRooms.of(model).stream().map(FloorRoom::kind).toList();
    }

    private static List<Integer> issuesOf(PageModel model, String stage) {
        return FloorRooms.of(model).stream().filter(room -> room.stage().equals(stage))
                .flatMap(room -> room.cards().stream()).map(IssueCard::issueNumber).toList();
    }

    @Test
    void theBuiltInStagesHaveTheirOwnRooms() {
        PageModel model = new PageModelBuilder().build();

        assertThat(namesOf(model)).containsExactly("Loading dock", "Workshop", "Inspection", "Shipping");
        assertThat(kindsOf(model)).containsExactly(RoomKind.DOCK, RoomKind.WORKSHOP, RoomKind.INSPECTION,
                RoomKind.SHIPPING);
    }

    @Test
    void anotherStageHasItsOwnNameAndTheLastStageIsShipping() {
        PageModel model = new PageModelBuilder().columns("queued", "design", "build", "live-test").build();

        assertThat(namesOf(model)).containsExactly("Loading dock", "Design", "Build", "Shipping");
        assertThat(kindsOf(model)).containsExactly(RoomKind.DOCK, RoomKind.OTHER, RoomKind.OTHER, RoomKind.SHIPPING);
    }

    @Test
    void oneStageGivesTheDockAndShipping() {
        assertThat(namesOf(new PageModelBuilder().columns("queued", "in-progress").build()))
                .containsExactly("Loading dock", "Shipping");
    }

    @Test
    void withoutADefinitionThereIsOnlyTheDockAndTheRoomsOfTheCards() {
        assertThat(namesOf(new PageModelBuilder().columns("queued").build())).containsExactly("Loading dock");

        PageModel withCard = new PageModelBuilder().columns("queued").cards(FloorCards.inStage(7, "blocked"))
                .stops(Map.of(7, new WorkStop(Condition.BLOCKED, "blocked", "blocked"))).build();

        assertThat(namesOf(withCard)).containsExactly("Loading dock", "Blocked");
        assertThat(kindsOf(withCard)).containsExactly(RoomKind.DOCK, RoomKind.OTHER);
    }

    @Test
    void aStageThatIsNotInTheDefinitionGetsARoomBeforeTheLastRoom() {
        PageModel model = new PageModelBuilder().cards(FloorCards.inStage(5, "old-stage")).build();

        assertThat(namesOf(model)).containsExactly("Loading dock", "Workshop", "Inspection", "Old stage", "Shipping");
        assertThat(issuesOf(model, "old-stage")).containsExactly(5);
    }

    @Test
    void aStoppedCardStaysInTheRoomOfItsWorkAndGoesFirst() {
        PageModel model = new PageModelBuilder()
                .cards(FloorCards.inState(3, "review"), FloorCards.inState(14, "waits-for-approval"))
                .stops(Map.of(14, FloorCards.WAITS_IN_REVIEW)).build();

        assertThat(issuesOf(model, "in-review")).containsExactly(14, 3);
    }

    @Test
    void theNewestDoneCardGoesFirst() {
        PageModel model = new PageModelBuilder().cards(doneCard(1, "2026-12-01T10:00:00Z"),
                doneCard(2, "2026-12-03T10:00:00Z"), doneCard(3, "2026-12-02T10:00:00Z")).build();

        assertThat(issuesOf(model, "done")).containsExactly(2, 3, 1);
    }

    private static IssueCard doneCard(int issueNumber, String doneAt) {
        return new IssueCard(issueNumber, "Title", Set.of("factory"),
                RecordStates.move(RecordStates.queued(issueNumber), "done"), Optional.of(Instant.parse(doneAt)));
    }
}
