package com.meterian.factory.web;

import com.meterian.factory.agent.ContextUsage;
import com.meterian.factory.agent.TmuxLiveSessions;
import com.meterian.factory.board.IssueCard;
import com.meterian.factory.definition.StageNames;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.state.LivePlace;
import com.meterian.factory.state.Verdict;
import com.meterian.factory.workflow.WorkStop;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** Writes the HTML of one card. All text from GitHub and from the agents goes through {@link Html#escape}. */
final class CardRenderer {

    private static final String NO_VALUE = "—";
    private static final String BROWSER_TOOLTIP = "Opens the same conversation in a new tab of this browser.";

    private final DateTimeFormatter dateFormat;

    CardRenderer(ZoneId zone) {
        this.dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(zone);
    }

    String render(IssueCard card, PageModel model, BoardViewSelection selection) {
        IssueRecord record = card.record();
        boolean waits = record.action().filter(ActionType::waitsForYou).isPresent();
        Optional<WorkStop> stop = model.findStop(card.issueNumber());
        CardActions actions = new CardActions(card, model, selection);
        boolean suspended = actions.isSuspended();
        StringBuilder html = new StringBuilder();
        html.append("<article class=\"").append(describeCardClass(waits, stop, suspended)).append("\" data-key=\"")
                .append(card.issueNumber()).append("\">");
        appendHead(html, stop.map(WorkStop::state).orElse(record.state()), stop);
        appendTitle(html, card, model.repositoryFullName());
        if (selection.shown() == BoardView.CLASSIC) {
            stop.filter(CardRenderer::knowsTheStage).ifPresent(found -> appendStoppedIn(html, found));
        }
        appendRequests(html, actions.requestLines());
        boolean showsTheReason = (waits || stop.isPresent()) && !suspended;
        if (showsTheReason) {
            appendReason(html, record);
        }
        appendLiveBox(html, card, actions);
        appendReviews(html, record, model.reviewNamesOf(record.issueNumber()));
        appendFacts(html, record, model.limitsOf(record.issueNumber()));
        appendContext(html, Optional.ofNullable(model.contexts().get(card.issueNumber())));
        appendPullRequestLink(html, record, model.repositoryFullName());
        if (!showsTheReason) {
            appendNewestNote(html, record);
        }
        card.doneAt().ifPresent(doneAt -> appendDoneDate(html, doneAt));
        appendActions(html, actions);
        html.append("</article>");
        return html.toString();
    }

    /** A card with a sent request is suspended: it is gray, and its buttons are disabled until the worker acts. */
    private static String describeCardClass(boolean waits, Optional<WorkStop> stop, boolean suspended) {
        String cardClass = stop.map(found -> "card stopped " + ConditionBadge.findStyleClass(found.condition()))
                .orElse(waits ? "card waits" : "card");
        return suspended ? cardClass + " pending" : cardClass;
    }

    /** A stopped card shows the state where its work stopped, and a badge with its condition. */
    private static void appendHead(StringBuilder html, String stateName, Optional<WorkStop> stop) {
        html.append("<div class=\"card-head\"><span class=\"phase\">").append(Html.escape(stateName))
                .append("</span>");
        stop.ifPresent(found -> html.append("<span class=\"badge\">").append(ConditionBadge.describe(found.condition()))
                .append("</span>"));
        html.append("</div>");
    }

    private void appendTitle(StringBuilder html, IssueCard card, String repositoryFullName) {
        String issueLink = "https://github.com/" + repositoryFullName + "/issues/" + card.issueNumber();
        html.append("<h3>");
        appendExternalLink(html, issueLink, "#" + card.issueNumber() + " " + card.title());
        html.append("</h3>");
    }

    /**
     * In Classic, the column of a stopped card gives its condition, so the card tells the stage where its work
     * stopped.
     */
    /** Without its definition, the stop has the stage of its condition, which the column of the card already gives. */
    private static boolean knowsTheStage(WorkStop stop) {
        return !stop.stage().equals(stop.condition().stage());
    }

    private static void appendStoppedIn(StringBuilder html, WorkStop stop) {
        html.append("<p class=\"stopped-in\">Stopped in: ").append(Html.escape(StageNames.displayName(stop.stage())))
                .append("</p>");
    }

    /** The link opens in a new tab. The other page gets no access to the board and no referrer. */
    private void appendExternalLink(StringBuilder html, String address, String text) {
        appendExternalLinkStart(html, address, "");
        html.append(Html.escape(text)).append("</a>");
    }

    /** The attributes come after the attributes of the new tab, and they must be escaped already. */
    private static void appendExternalLinkStart(StringBuilder html, String address, String attributes) {
        html.append("<a href=\"").append(Html.escape(address))
                .append("\" target=\"_blank\" rel=\"noopener noreferrer\"").append(attributes).append('>');
    }

    /** A request of the page replaces the reason of the wait, so that the owner sees that the click arrived. */
    private void appendRequests(StringBuilder html, List<String> requestLines) {
        for (String line : requestLines) {
            html.append("<p class=\"request\">").append(Html.escape(line)).append("</p>");
        }
    }

    /** The newest note of a stopped card tells why it stopped. */
    private void appendReason(StringBuilder html, IssueRecord record) {
        record.newestNote().ifPresent(note ->
                html.append("<p class=\"reason\">").append(Html.escape(note)).append("</p>"));
    }

    /** The box shows where the owner opened the live conversation, and the places where it opens again. */
    private void appendLiveBox(StringBuilder html, IssueCard card, CardActions actions) {
        Optional<String> link = card.record().live().flatMap(live -> live.link());
        if (link.isEmpty()) {
            return;
        }
        LivePlace chosenPlace = card.record().live().orElseThrow().place();
        String openGroup = createOpenGroup(actions, link.get(), chosenPlace);
        html.append("<div class=\"live-box\"><p class=\"live-title\">Live conversation open</p>")
                .append("<p class=\"open-label\">").append(describeChosenPlace(chosenPlace));
        if (!openGroup.isEmpty()) {
            html.append(" Open it again or somewhere else:");
        }
        html.append("</p>");
        if (!TmuxLiveSessions.isRemoteControlLink(link.get())) {
            html.append("<p class=\"open-label\">Remote Control: ").append(Html.escape(link.get())).append("</p>");
        }
        if (!openGroup.isEmpty()) {
            html.append("<div class=\"open-group\">").append(openGroup).append("</div>");
        }
        html.append("</div>");
    }

    private static String describeChosenPlace(LivePlace place) {
        return switch (place) {
            case TERMINAL -> "You opened it in a terminal on this machine.";
            case BROWSER -> "You opened it in a tab of this browser.";
            case GITHUB_COMMENT -> "The link is in a comment of the issue on GitHub.";
        };
    }

    /** Only a full match of the Remote Control pattern becomes the Browser link. Any other value is text. */
    private String createOpenGroup(CardActions actions, String link, LivePlace chosenPlace) {
        StringBuilder group = new StringBuilder();
        if (actions.isPossible(PageAction.OPEN_TERMINAL)) {
            group.append(actions.renderForm(PageAction.OPEN_TERMINAL, chosenPlace == LivePlace.TERMINAL));
        }
        if (TmuxLiveSessions.isRemoteControlLink(link)) {
            appendExternalLinkStart(group, link, CardActions.createPlaceAttributes(chosenPlace == LivePlace.BROWSER,
                    "Browser", BROWSER_TOOLTIP));
            group.append("Browser</a>");
        }
        return group.toString();
    }

    /** Each review is a chip with a link to its results. Its class gives the color, and its title the result. */
    private void appendReviews(StringBuilder html, IssueRecord record, List<String> reviewNames) {
        html.append("<ul class=\"reviews\">");
        for (String reviewName : reviewNames) {
            Optional<String> result = Optional.ofNullable(record.reviews().get(reviewName)).map(this::describeVerdict);
            String name = Html.escape(capitalize(reviewName));
            html.append("<li class=\"review ").append(result.orElse("none")).append("\" title=\"").append(name)
                    .append(": ").append(result.orElse(NO_VALUE)).append("\">");
            appendExternalLink(html, ReviewResultsPage.addressOf(record.issueNumber(), reviewName),
                    capitalize(reviewName));
            html.append("</li>");
        }
        html.append("</ul>");
    }

    private String describeVerdict(Verdict verdict) {
        return verdict == Verdict.APPROVE ? "positive" : "negative";
    }

    private void appendFacts(StringBuilder html, IssueRecord record, Map<String, Integer> limits) {
        html.append("<p class=\"entries\" title=\"Entries into each state with a limit\">")
                .append(Html.escape(describeShortEntries(record, limits)))
                .append("</p>");
        appendRiskLine(html, record);
    }

    /** The short form "implement 1/3" keeps the entries on one line of the card. */
    private String describeShortEntries(IssueRecord record, Map<String, Integer> limits) {
        if (limits.isEmpty()) {
            return NO_VALUE;
        }
        return limits.entrySet().stream()
                .map(limit -> limit.getKey() + " " + record.entriesOf(limit.getKey()) + "/" + limit.getValue())
                .collect(Collectors.joining(", "));
    }

    /** The reasons of the risk check are in the status comment of the issue, so the card shows only the line. */
    private void appendRiskLine(StringBuilder html, IssueRecord record) {
        record.risk().ifPresent(level -> {
            String levelName = toLowerCase(level.name());
            String size = record.small() ? "small" : "not small";
            html.append("<p class=\"risk-line risk-").append(levelName).append("\">Risk: ").append(levelName)
                    .append(", ").append(size).append("</p>");
        });
    }

    /** The policy of the page forbids an inline style, so the bar is a meter element. */
    private void appendContext(StringBuilder html, Optional<ContextUsage> context) {
        if (context.isEmpty()) {
            return;
        }
        long percent = Math.clamp(Math.round(context.get().fraction() * 100), 0, 100);
        html.append("<p class=\"context\"><span class=\"context-label\">Context</span>")
                .append("<meter min=\"0\" max=\"100\" value=\"").append(percent).append("\"></meter>")
                .append("<span class=\"context-value\">").append(percent).append("%</span></p>");
    }

    private void appendPullRequestLink(StringBuilder html, IssueRecord record, String repositoryFullName) {
        record.pullRequestNumber().ifPresent(number -> {
            String pullRequestLink = "https://github.com/" + repositoryFullName + "/pull/" + number;
            html.append("<p class=\"pull-request\">");
            appendExternalLink(html, pullRequestLink, "Pull request #" + number);
            html.append("</p>");
        });
    }

    private void appendNewestNote(StringBuilder html, IssueRecord record) {
        if (!record.notes().isEmpty()) {
            String newestNote = record.notes().get(record.notes().size() - 1);
            html.append("<p class=\"note\">").append(Html.escape(newestNote)).append("</p>");
        }
    }

    private void appendDoneDate(StringBuilder html, Instant doneAt) {
        html.append("<p class=\"done\">Done on ").append(dateFormat.format(doneAt)).append("</p>");
    }

    /**
     * The forms work without JavaScript. The Enter buttons are one group after the other forms. When an Enter becomes
     * possible, the other buttons do not move.
     */
    private void appendActions(StringBuilder html, CardActions actions) {
        List<PageAction> enterActions = actions.possibleActions().stream()
                .filter(action -> action.enterPlace().isPresent())
                .toList();
        html.append("<div class=\"actions\">");
        actions.possibleActions().stream().filter(action -> action.enterPlace().isEmpty())
                .forEach(action -> html.append(actions.renderForm(action)));
        if (!enterActions.isEmpty()) {
            html.append("<div class=\"enter-group\">");
            enterActions.forEach(action -> html.append(actions.renderForm(action)));
            html.append("</div>");
        }
        html.append("</div>");
    }

    private static String capitalize(String text) {
        String lowerCase = toLowerCase(text);
        return Character.toUpperCase(lowerCase.charAt(0)) + lowerCase.substring(1);
    }

    private static String toLowerCase(String text) {
        return text.toLowerCase(Locale.ROOT);
    }
}
