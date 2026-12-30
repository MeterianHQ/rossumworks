package com.meterian.factory.web.floor;

import com.meterian.factory.board.IssueCard;
import com.meterian.factory.definition.StageNames;
import com.meterian.factory.web.PageModel;
import com.meterian.factory.workflow.WorkStop;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The rooms of the factory floor, and the room of each card. It writes no HTML. */
final class FloorRooms {

    private static final String IN_PROGRESS = "in-progress";
    private static final String IN_REVIEW = "in-review";

    private final PageModel model;

    private FloorRooms(PageModel model) {
        this.model = model;
    }

    /** The rooms in the order of the belt. */
    static List<FloorRoom> of(PageModel model) {
        return new FloorRooms(model).createRooms();
    }

    private List<FloorRoom> createRooms() {
        return findStages().stream().map(this::createRoom).toList();
    }

    /** A card can have a stage that the newest definition does not have. Its room comes before the last room. */
    private List<String> findStages() {
        List<String> stages = new ArrayList<>(model.columns());
        List<String> otherStages = model.board().cards().stream()
                .sorted(Comparator.comparingInt(IssueCard::issueNumber))
                .map(this::findStage)
                .filter(stage -> !stages.contains(stage))
                .distinct()
                .toList();
        stages.addAll(hasShipping() ? stages.size() - 1 : stages.size(), otherStages);
        return stages;
    }

    /** Without a definition, Queued is the only column, and there is no last stage. */
    private boolean hasShipping() {
        return model.columns().size() > 1;
    }

    private FloorRoom createRoom(String stage) {
        RoomKind kind = findKind(stage);
        return new FloorRoom(stage, findName(stage, kind), kind, findCards(stage));
    }

    private RoomKind findKind(String stage) {
        if (hasShipping() && stage.equals(model.columns().getLast())) {
            return RoomKind.SHIPPING;
        }
        return switch (stage) {
            case StageNames.QUEUED -> RoomKind.DOCK;
            case IN_PROGRESS -> RoomKind.WORKSHOP;
            case IN_REVIEW -> RoomKind.INSPECTION;
            default -> RoomKind.OTHER;
        };
    }

    private static String findName(String stage, RoomKind kind) {
        return switch (kind) {
            case DOCK -> "Loading dock";
            case WORKSHOP -> "Workshop";
            case INSPECTION -> "Inspection";
            case SHIPPING -> "Shipping";
            case OTHER -> StageNames.displayName(stage);
        };
    }

    /** The stopped cards go first, then the cards with a done date, the newest first, then the issue number. */
    private List<IssueCard> findCards(String stage) {
        Comparator<IssueCard> newestDoneFirst = Comparator.comparing(
                (IssueCard card) -> card.doneAt().orElse(Instant.MIN)).reversed();
        return model.board().cards().stream()
                .filter(card -> findStage(card).equals(stage))
                .sorted(Comparator.comparing((IssueCard card) -> model.findStop(card.issueNumber()).isEmpty())
                        .thenComparing(newestDoneFirst)
                        .thenComparingInt(IssueCard::issueNumber))
                .toList();
    }

    /** A stopped card stays in the room where its work stopped. */
    private String findStage(IssueCard card) {
        return model.findStop(card.issueNumber()).map(WorkStop::stage).orElse(card.record().stage());
    }
}
