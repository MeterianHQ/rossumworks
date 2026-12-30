package com.meterian.factory.web.floor;

import com.meterian.factory.agent.ContextUsage;
import com.meterian.factory.agent.TmuxLiveSessions;
import com.meterian.factory.board.IssueCard;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.state.LivePlace;
import com.meterian.factory.state.LiveSession;
import com.meterian.factory.state.Verdict;
import com.meterian.factory.web.CardActions;
import com.meterian.factory.web.Html;
import com.meterian.factory.web.PageAction;
import com.meterian.factory.web.PageModel;
import com.meterian.factory.web.ReviewResultsPage;
import com.meterian.factory.workflow.WorkStop;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** Writes the content of the dialog of one robot: all the data and all the buttons of its issue. */
final class RobotDetails {

    private static final String GITHUB = "https://github.com/";

    private final DateTimeFormatter dateFormat;

    RobotDetails(ZoneId zone) {
        this.dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(zone);
    }

    String render(IssueCard card, PageModel model, CardActions actions) {
        IssueRecord record = card.record();
        StringBuilder html = new StringBuilder("<div class=\"floor-facts\">");
        appendTitle(html, card, model.repositoryFullName());
        appendState(html, record, model.findStop(card.issueNumber()));
        actions.requestLines().forEach(line -> appendParagraph(html, "floor-request", line));
        record.newestNote().ifPresent(note -> appendParagraph(html, "floor-note", note));
        record.live().ifPresent(live -> appendLiveConversation(html, live, actions));
        appendFacts(html, card, model);
        appendButtons(html, actions);
        return html.append("</div>").toString();
    }

    private static void appendTitle(StringBuilder html, IssueCard card, String repositoryFullName) {
        html.append("<h3>").append(createLink(GITHUB + repositoryFullName + "/issues/" + card.issueNumber(),
                "#" + card.issueNumber() + " " + card.title())).append("</h3>");
    }

    private static void appendState(StringBuilder html, IssueRecord record, Optional<WorkStop> stop) {
        appendParagraph(html, "floor-state", stop.map(found -> "Stopped in the state " + found.state())
                .orElse("In the state " + record.state()));
    }

    /** Only a full match of the Remote Control pattern becomes a link. Any other value is text. */
    private static void appendLiveConversation(StringBuilder html, LiveSession live, CardActions actions) {
        if (live.link().isEmpty()) {
            return;
        }
        String link = live.link().get();
        html.append("<div class=\"floor-live\"><p>Live conversation open. ").append(describePlace(live.place()))
                .append("</p>");
        if (actions.isPossible(PageAction.OPEN_TERMINAL)) {
            html.append(actions.renderForm(PageAction.OPEN_TERMINAL, live.place() == LivePlace.TERMINAL));
        }
        html.append(TmuxLiveSessions.isRemoteControlLink(link) ? createLink(link, "Browser")
                : "<p>Remote Control: " + Html.escape(link) + "</p>").append("</div>");
    }

    private static String describePlace(LivePlace place) {
        return switch (place) {
            case TERMINAL -> "You opened it in a terminal on this machine.";
            case BROWSER -> "You opened it in a tab of this browser.";
            case GITHUB_COMMENT -> "The link is in a comment of the issue on GitHub.";
        };
    }

    private void appendFacts(StringBuilder html, IssueCard card, PageModel model) {
        IssueRecord record = card.record();
        int issueNumber = card.issueNumber();
        html.append("<dl>");
        appendFact(html, "Reviews", describeReviews(record, model.reviewNamesOf(issueNumber)));
        appendFact(html, "Entries", describeEntries(record, model.limitsOf(issueNumber)));
        appendFact(html, "Risk", record.risk().map(risk -> toLowerCase(risk.name())
                + (record.small() ? ", small" : ", not small")).orElse(""));
        appendFact(html, "Context", Optional.ofNullable(model.contexts().get(issueNumber))
                .map(RobotDetails::describeContext).orElse(""));
        appendFact(html, "Pull request", record.pullRequestNumber().map(number -> createLink(
                GITHUB + model.repositoryFullName() + "/pull/" + number, "#" + number)).orElse(""));
        appendFact(html, "Done on", card.doneAt().map(dateFormat::format).orElse(""));
        html.append("</dl>");
    }

    /** The description is HTML. A fact without a description does not show. */
    private static void appendFact(StringBuilder html, String name, String description) {
        if (!description.isEmpty()) {
            html.append("<div><dt>").append(name).append("</dt><dd>").append(description).append("</dd></div>");
        }
    }

    private static String describeReviews(IssueRecord record, List<String> reviewNames) {
        return reviewNames.stream().map(name -> createLink(ReviewResultsPage.addressOf(record.issueNumber(), name),
                capitalize(name)) + ": " + describeVerdict(record.reviews().get(name)))
                .collect(Collectors.joining("<br>"));
    }

    private static String describeVerdict(Verdict verdict) {
        if (verdict == null) {
            return "no result";
        }
        return verdict == Verdict.APPROVE ? "passed" : "failed";
    }

    private static String describeEntries(IssueRecord record, Map<String, Integer> limits) {
        return limits.entrySet().stream()
                .map(limit -> Html.escape(limit.getKey()) + " " + record.entriesOf(limit.getKey()) + "/"
                        + limit.getValue())
                .collect(Collectors.joining(", "));
    }

    private static String describeContext(ContextUsage context) {
        return Math.clamp(Math.round(context.fraction() * 100), 0, 100) + "% used";
    }

    private static void appendButtons(StringBuilder html, CardActions actions) {
        html.append("<div class=\"floor-buttons\">");
        actions.possibleActions().forEach(action -> html.append(actions.renderForm(action)));
        html.append("</div>");
    }

    private static void appendParagraph(StringBuilder html, String styleClass, String text) {
        html.append("<p class=\"").append(styleClass).append("\">").append(Html.escape(text)).append("</p>");
    }

    /** The link opens in a new tab. The other page gets no access to the board and no referrer. */
    private static String createLink(String address, String text) {
        return "<a href=\"" + Html.escape(address) + "\" target=\"_blank\" rel=\"noopener noreferrer\">"
                + Html.escape(text) + "</a>";
    }

    private static String capitalize(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static String toLowerCase(String text) {
        return text.toLowerCase(Locale.ROOT);
    }
}
