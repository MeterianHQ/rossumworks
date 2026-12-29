package com.meterian.factory.web;

import com.meterian.factory.agent.UsageWindow;
import com.meterian.factory.board.BoardSnapshot;
import com.meterian.factory.board.FactoryState;
import com.meterian.factory.board.IssueCard;
import com.meterian.factory.definition.Condition;
import com.meterian.factory.definition.StageNames;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.usage.DollarAmount;
import com.meterian.factory.workflow.WorkStop;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Writes the HTML of the page and of its board. The board has the header and the columns, so that one
 * fetch of /board updates all the values. The page has no inline script and no inline style.
 */
public final class BoardPage {

    private static final int OLD_CHECK_POLL_INTERVALS = 3;
    /** page.js shows the button and opens the panel. The stylesheet hides both without the script. */
    private static final String CONSOLE_BUTTON = "<button type=\"button\" id=\"console-button\" "
            + "class=\"console-button\" aria-expanded=\"false\" aria-controls=\"console\">Console</button>";
    /** An update of the board does not change an element with data-keep, so the lines stay. */
    private static final String CONSOLE_PANEL = "<aside id=\"console\" class=\"console\" aria-label=\"Console\" "
            + "data-keep><div class=\"console-head\"><h2>Console</h2><button type=\"button\" id=\"console-close\" "
            + "class=\"console-close\" aria-label=\"Close the console\">×</button></div>"
            + "<div id=\"console-content\" class=\"console-content\"></div></aside>";

    private final DateTimeFormatter timeFormat;
    private final CardRenderer cardRenderer;

    public BoardPage(ZoneId zone) {
        this.timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone);
        this.cardRenderer = new CardRenderer(zone);
    }

    public String renderPage(PageModel model) {
        return "<!DOCTYPE html>"
                + "<html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<meta name=\"color-scheme\" content=\"dark\">"
                + "<title>" + writeTitle(model) + "</title>"
                + "<link rel=\"stylesheet\" href=\"/page.css\">"
                + "<script src=\"/page.js\" defer></script>"
                + "</head><body><div id=\"board\">" + renderBoard(model) + "</div></body></html>";
    }

    /** The number tells the tabs of the feature factories apart. */
    private static String writeTitle(PageModel model) {
        return "Factory" + model.feature().map(feature -> ", feature #" + feature.issueNumber()).orElse("");
    }

    public String renderBoard(PageModel model) {
        StringBuilder html = new StringBuilder();
        appendHeader(html, model);
        html.append("<div class=\"workspace\"><main class=\"columns\">");
        for (String column : findColumnsToShow(model)) {
            appendColumn(html, column, model);
        }
        html.append("</main>").append(CONSOLE_PANEL).append("</div>");
        return html.toString();
    }

    private void appendHeader(StringBuilder html, PageModel model) {
        html.append("<header class=\"topbar\"><div class=\"brand\"><h1>RossumWorks</h1>")
                .append("<span class=\"repository\">").append(Html.escape(model.repositoryFullName()))
                .append("</span>");
        model.feature().ifPresent(feature -> appendFeature(html, feature));
        html.append("</div>");
        appendHealth(html, model);
        appendControls(html, model);
        html.append("</header>");
        model.warning().ifPresent(warning -> html.append("<p class=\"warning\">")
                .append(Html.escape(warning)).append("</p>"));
        if (isLastCheckOld(model)) {
            html.append("<p class=\"warning\">The last GitHub check is old.</p>");
        }
        describeFactoryState(model.factoryState())
                .ifPresent(notice -> html.append("<p class=\"notice\">").append(notice).append("</p>"));
        describePausedCollection(model)
                .ifPresent(notice -> html.append("<p class=\"notice\">").append(notice).append("</p>"));
        model.phasesResumeAt().ifPresent(resumesAt -> html.append("<p class=\"notice\">")
                .append(Html.escape("New phases start again at " + formatTime(resumesAt) + "."))
                .append("</p>"));
    }

    private void appendFeature(StringBuilder html, FeatureTarget feature) {
        html.append("<span class=\"feature\">")
                .append(Html.escape("Feature #" + feature.issueNumber() + ", branch " + feature.branch()))
                .append("</span>");
    }

    private void appendHealth(StringBuilder html, PageModel model) {
        BoardSnapshot board = model.board();
        html.append("<div class=\"health\">");
        appendTile(html, "Worker runs since", formatTime(board.workerStartedAt()));
        appendTile(html, "Last GitHub check", board.lastCheckAt().map(this::formatTime).orElse("none yet"));
        appendTile(html, "Issues in work", model.issuesInWork() + " of " + model.parallelLimit());
        appendTile(html, "Stopped cards", describeStops(model));
        appendTile(html, "Isolation", describeIsolation(model));
        model.usageWindows().forEach(window -> appendUsageTile(html, window));
        model.budget().ifPresent(budget -> appendTile(html, "Cost today",
                DollarAmount.format(budget.costToday()) + " of " + DollarAmount.format(budget.dailyBudget())));
        html.append("</div>");
    }

    private void appendTile(StringBuilder html, String label, String value) {
        html.append("<div class=\"tile\"><span class=\"tile-label\">").append(Html.escape(label))
                .append("</span><span class=\"tile-value\">").append(Html.escape(value)).append("</span></div>");
    }

    /** The state of the factory is the last item of the header, so it shows in the top right corner. */
    private void appendControls(StringBuilder html, PageModel model) {
        html.append("<div class=\"controls\">").append(CONSOLE_BUTTON);
        appendCollection(html, model.collectionPaused());
        appendFactoryState(html, model.factoryState());
        html.append("</div>");
    }

    private void appendCollection(StringBuilder html, boolean paused) {
        String state = paused ? "off" : "on";
        html.append("<div class=\"collection collection-").append(state).append("\">")
                .append("<span class=\"collection-value\">New issues: ").append(paused ? "Off" : "On")
                .append("</span>");
        if (paused) {
            appendControlButton(html, "collection", "resume", "Resume");
        } else {
            appendControlButton(html, "collection", "pause", "Pause");
        }
        html.append("</div>");
    }

    private void appendFactoryState(StringBuilder html, FactoryState state) {
        html.append("<div class=\"factory-state state-").append(toClassName(state)).append("\">")
                .append("<span class=\"factory-state-value\">").append(state.displayName()).append("</span>");
        if (state == FactoryState.RUNNING) {
            appendControlButton(html, "factory", "stop", "Stop");
        } else {
            appendControlButton(html, "factory", "start", "Start");
        }
        html.append("</div>");
    }

    /**
     * The key of the form lets page.js replace the button with its opposite, for example Stop with Start, so that
     * the focus does not go from one action to the other.
     */
    private void appendControlButton(StringBuilder html, String control, String action, String label) {
        html.append("<form method=\"post\" action=\"/").append(control).append("/").append(action)
                .append("\" data-key=\"").append(control).append("-").append(action).append("\"><button>")
                .append(label).append("</button></form>");
    }

    /** The cards of a stopped factory do not continue, so the notice does not tell it. */
    private Optional<String> describePausedCollection(PageModel model) {
        if (!model.collectionPaused()) {
            return Optional.empty();
        }
        String notice = "The collection of new issues is paused.";
        return Optional.of(model.factoryState() == FactoryState.RUNNING
                ? notice + " The cards on the board continue." : notice);
    }

    private Optional<String> describeFactoryState(FactoryState state) {
        return switch (state) {
            case RUNNING -> Optional.empty();
            case STOPPING -> Optional.of("The factory is stopping. Each issue in work ends its current action, "
                    + "moves to the next state, and stops. No issue starts. New issues stay free for other factories.");
            case STOPPED -> Optional.of("The factory is stopped. No issue starts or continues. "
                    + "New issues stay free for other factories.");
        };
    }

    /**
     * The meter turns yellow at 70% and red at 90%, as the browser shows the low and high ranges. The time of
     * the report is in the tooltip of the tile.
     */
    private void appendUsageTile(StringBuilder html, UsageWindow window) {
        long percent = Math.clamp(Math.round(window.utilization() * 100), 0, 100);
        html.append("<div class=\"tile usage\" title=\"")
                .append(Html.escape("Read at " + formatTime(window.reportedAt())))
                .append("\"><span class=\"tile-label\">").append(Html.escape(describeWindowName(window.name())))
                .append("</span><span class=\"tile-value\"><meter min=\"0\" max=\"100\" low=\"70\" high=\"90\" ")
                .append("optimum=\"0\" value=\"").append(percent).append("\"></meter> ").append(percent)
                .append("%</span></div>");
    }

    private String describeWindowName(String windowName) {
        return switch (windowName) {
            case "five_hour" -> "5-hour usage";
            case "seven_day" -> "Weekly usage";
            default -> windowName;
        };
    }

    /** Without a check, the start of the worker is the reference time. */
    private boolean isLastCheckOld(PageModel model) {
        Instant lastCheck = model.board().lastCheckAt().orElse(model.board().workerStartedAt());
        Duration limit = model.pollInterval().multipliedBy(OLD_CHECK_POLL_INTERVALS);
        return Duration.between(lastCheck, model.renderedAt()).compareTo(limit) > 0;
    }

    /** For example "2 wait for you, 1 live, 1 blocked". */
    private static String describeStops(PageModel model) {
        Map<Condition, Long> totals = model.stops().values().stream().collect(Collectors.groupingBy(
                WorkStop::condition, () -> new EnumMap<>(Condition.class), Collectors.counting()));
        if (totals.isEmpty()) {
            return "none";
        }
        return totals.entrySet().stream()
                .map(total -> ConditionBadge.describeTotal(total.getKey(), total.getValue()))
                .collect(Collectors.joining(", "));
    }

    private String describeIsolation(PageModel model) {
        return model.isolationMode().name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** The columns of the definition, then an extra column for each other column of a card, by issue number. */
    private List<String> findColumnsToShow(PageModel model) {
        List<String> columns = new ArrayList<>(model.columns());
        model.board().cards().stream()
                .sorted(Comparator.comparingInt(IssueCard::issueNumber))
                .map(model::columnOf)
                .filter(column -> !columns.contains(column))
                .forEach(columns::add);
        return columns;
    }

    /** The key lets page.js find the same column in the next board, so that the column keeps its scroll position. */
    private void appendColumn(StringBuilder html, String column, PageModel model) {
        List<IssueCard> cards = findCardsOfColumn(column, model);
        html.append("<section class=\"column status-").append(Html.escape(column)).append("\" data-key=\"")
                .append(Html.escape(column)).append("\"><h2>")
                .append("<span class=\"column-name\">").append(Html.escape(StageNames.displayName(column)))
                .append("</span>")
                .append("<span class=\"count\">").append(cards.size()).append("</span></h2>")
                .append("<div class=\"cards\">");
        if (cards.isEmpty()) {
            html.append("<p class=\"empty\">No issues</p>");
        }
        for (IssueCard card : cards) {
            html.append(cardRenderer.render(card, model));
        }
        html.append("</div></section>");
    }

    private static String toClassName(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }


    /** The stopped cards go first, then the cards with a done date, the newest first. The other cards go by issue number. */
    private List<IssueCard> findCardsOfColumn(String column, PageModel model) {
        Comparator<IssueCard> newestDoneFirst = Comparator.comparing(
                (IssueCard card) -> card.doneAt().orElse(Instant.MIN)).reversed();
        Comparator<IssueCard> order = Comparator
                .comparing((IssueCard card) -> model.findStop(card.issueNumber()).isEmpty())
                .thenComparing(card -> card.doneAt().isEmpty())
                .thenComparing(newestDoneFirst)
                .thenComparingInt(IssueCard::issueNumber);
        return model.board().cards().stream()
                .filter(card -> model.columnOf(card).equals(column))
                .sorted(order)
                .toList();
    }

    private String formatTime(Instant instant) {
        return timeFormat.format(instant);
    }
}
