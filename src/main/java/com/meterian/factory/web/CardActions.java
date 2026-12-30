package com.meterian.factory.web;

import com.meterian.factory.board.FactoryState;
import com.meterian.factory.board.IssueCard;
import com.meterian.factory.state.LivePlace;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The buttons of one card: the possible buttons, their forms, and the sent requests. Each view of the board uses it,
 * because the server checks the same rules and reads the same forms. It gives no look and no place to a button.
 */
public final class CardActions {

    private static final String GITHUB_ENTER_SENTENCE = "Enter received. The worker stops the current action,"
            + " and the link goes to a comment of the issue in a few seconds.";
    private static final String CONTINUE_AFTER_START_SENTENCE =
            "Continue sent. The factory stops or is stopped, so the issue continues after you click Start.";
    private static final List<PageAction> BUTTONS = List.of(PageAction.APPROVE, PageAction.BLOCK,
            PageAction.START_AGAIN, PageAction.CONTINUE, PageAction.ENTER_TERMINAL, PageAction.ENTER_BROWSER);

    private final IssueCard card;
    private final PageModel model;
    private final BoardViewSelection selection;
    private final List<String> requestLines;

    public CardActions(IssueCard card, PageModel model, BoardViewSelection selection) {
        this.card = card;
        this.model = model;
        this.selection = selection;
        this.requestLines = findRequestLines();
    }

    /** The possible buttons in their order. Open Terminal is not here: it belongs to an open live conversation. */
    public List<PageAction> possibleActions() {
        return BUTTONS.stream().filter(this::isPossible).toList();
    }

    public boolean isPossible(PageAction action) {
        return action.isPossible(card, isContinueRequested(), findRememberedLabels(), model.viewerOnThisMachine(),
                model.liveModeAvailable(), model.isInBlockTarget(card.issueNumber()));
    }

    /** One sentence for each sent request that the worker did not act on yet. */
    public List<String> requestLines() {
        return requestLines;
    }

    /** A card with a sent request is suspended: its buttons are disabled until the worker acts. */
    public boolean isSuspended() {
        return !requestLines.isEmpty();
    }

    public String renderForm(PageAction action) {
        return renderForm(action, false);
    }

    /**
     * The form works without JavaScript. page.js finds the forms of Block and Start again by their class and asks for
     * a confirm. The form sends the fingerprint of the card, so that the server refuses a form from an old page.
     *
     * @param current true for the place where the owner opened the live conversation
     */
    public String renderForm(PageAction action, boolean current) {
        String placeAttributes = action.tooltip().isEmpty() ? ""
                : createPlaceAttributes(current, action.buttonText(), action.tooltip());
        return renderFormStart(action) + "<button" + placeAttributes + (isSuspended() ? " disabled>" : ">")
                + action.buttonText() + "</button></form>";
    }

    /** A button of a place has a tooltip. Its accessible name has the name of the button and the tooltip. */
    static String createPlaceAttributes(boolean current, String name, String tooltip) {
        String tooltipText = Html.escape(tooltip);
        return (current ? " class=\"current\"" : "") + " data-tip=\"" + tooltipText + "\" aria-label=\""
                + Html.escape(name) + ". " + tooltipText + "\"";
    }

    /**
     * The form of Enter in Browser opens the wait page in a new tab, so that the browser does not block it.
     * The key lets page.js remove the form of an action that goes away, so the focus does not go to another action.
     */
    private String renderFormStart(PageAction action) {
        int issueNumber = card.issueNumber();
        String address = selection.keepViewOfAddress("/issues/" + issueNumber + "/" + action.pathName());
        return "<form method=\"post\" action=\"" + address + "\" data-key=\"" + action.pathName() + "\""
                + createBehaviorAttributes(action) + "><input type=\"hidden\" name=\"" + CardFingerprint.FIELD_NAME
                + "\" value=\"" + CardFingerprint.of(card) + "\">";
    }

    private String createBehaviorAttributes(PageAction action) {
        return switch (action) {
            case BLOCK -> " class=\"confirm-block\" data-issue=\"" + card.issueNumber() + "\"";
            case START_AGAIN -> " class=\"confirm-start-again\" data-issue=\"" + card.issueNumber() + "\"";
            case ENTER_BROWSER -> " target=\"_blank\"";
            default -> "";
        };
    }

    /**
     * The two Enter buttons share one label, so only the button of the remembered place shows its line. An Enter
     * from the GitHub app has the place GITHUB_COMMENT and no button, so it gets its own line.
     */
    private List<String> findRequestLines() {
        Set<String> rememberedLabels = findRememberedLabels();
        Optional<LivePlace> enterPlace = model.findEnterPlace(card.issueNumber());
        boolean inBlockTarget = model.isInBlockTarget(card.issueNumber());
        List<String> lines = new ArrayList<>(Arrays.stream(PageAction.values())
                .filter(action -> action.enterPlace().isEmpty() || action.enterPlace().equals(enterPlace))
                .filter(action -> action.isRequestPending(card, isContinueRequested(), rememberedLabels, inBlockTarget))
                .flatMap(action -> describeRequest(action).stream())
                .toList());
        if (enterPlace.equals(Optional.of(LivePlace.GITHUB_COMMENT))
                && PageAction.isEnterRequestPending(card, isContinueRequested(), rememberedLabels)) {
            lines.addFirst(GITHUB_ENTER_SENTENCE);
        }
        return List.copyOf(lines);
    }

    /** The factory starts no issue while it stops or is stopped, so a continue then waits for Start. */
    private Optional<String> describeRequest(PageAction action) {
        if (action == PageAction.CONTINUE && model.factoryState() != FactoryState.RUNNING) {
            return Optional.of(CONTINUE_AFTER_START_SENTENCE);
        }
        return action.requestSentence();
    }

    private boolean isContinueRequested() {
        return model.continueRequested().contains(card.issueNumber());
    }

    private Set<String> findRememberedLabels() {
        return model.findRememberedLabels(card.issueNumber());
    }
}
