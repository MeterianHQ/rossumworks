package com.meterian.factory.web;

import com.meterian.factory.account.FactoryAccount;
import com.meterian.factory.board.FactoryState;
import com.meterian.factory.definition.Condition;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.workflow.WorkStop;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Writes the Settings page: the controls of the factory, the details of the worker, the capacity, and the version.
 * The forms work also without page.js.
 */
public final class SettingsPage {

    private static final String GITHUB_ADDRESS = "https://github.com/";
    private static final String SOURCE_ADDRESS = "https://github.com/MeterianHQ/rossumworks";

    private final PageHeader header;
    private final PageFrame frame = new PageFrame();
    private final UsageMeter usageMeter;
    private final DateTimeFormatter timeFormat;
    private final String version;
    private final FactoryAccount account;

    public SettingsPage(ZoneId zone, String version, FactoryAccount account) {
        this.header = new PageHeader(zone);
        this.usageMeter = new UsageMeter(zone);
        this.timeFormat = PageTime.createFormat(zone);
        this.version = version;
        this.account = account;
    }

    public String renderPage(PageModel model) {
        return renderPage(model, BoardViewSelection.DEFAULT);
    }

    String renderPage(PageModel model, BoardViewSelection selection) {
        return frame.render(model, PageName.SETTINGS, renderContent(model, selection));
    }

    public String renderContent(PageModel model) {
        return renderContent(model, BoardViewSelection.DEFAULT);
    }

    String renderContent(PageModel model, BoardViewSelection selection) {
        StringBuilder html = new StringBuilder(header.render(model))
                .append("<main class=\"settings\"><h1>Settings</h1><div class=\"panels\">");
        appendFactoryPanel(html, model);
        appendBoardViewPanel(html, selection.saved());
        appendWorkerPanel(html, model);
        appendCapacityPanel(html, model);
        appendAboutPanel(html);
        return html.append("</div></main>").toString();
    }

    private void appendFactoryPanel(StringBuilder html, PageModel model) {
        FactoryStateText state = FactoryStateText.describe(model.factoryState(), model.issuesInWork());
        html.append("<section class=\"panel\"><h2>Factory</h2><div class=\"panel-row\">")
                .append("<span class=\"state-value state-").append(state.className()).append("\">")
                .append(state.label()).append("</span>");
        if (model.factoryState() == FactoryState.RUNNING) {
            html.append("<form method=\"post\" action=\"/factory/stop\" data-key=\"factory-stop\" ")
                    .append("class=\"confirm-stop-factory\"><button>Stop</button></form>");
        } else {
            html.append("<form method=\"post\" action=\"/factory/start\" data-key=\"factory-start\">")
                    .append("<button>Start</button></form>");
        }
        html.append("</div>");
        appendCollectionSwitch(html, model.collectionPaused());
        html.append("</section>");
    }

    /**
     * The switch posts the opposite of its state. The key of the form lets page.js replace the switch, so that the
     * focus does not go from one action to the other.
     */
    private void appendCollectionSwitch(StringBuilder html, boolean paused) {
        String action = paused ? "resume" : "pause";
        String help = paused
                ? "The factory finishes the issues on the board, and takes no new issue."
                : "The factory takes the new issues with the label factory.";
        html.append("<div class=\"panel-row\"><div class=\"switch-text\">")
                .append("<span id=\"collection-label\">Collect new issues</span>")
                .append("<span id=\"collection-note\" class=\"panel-note\">").append(help).append("</span></div>")
                .append("<form method=\"post\" action=\"/collection/").append(action)
                .append("\" data-key=\"collection-").append(action).append("\">")
                .append("<button class=\"switch\" role=\"switch\" aria-checked=\"").append(!paused)
                .append("\" aria-labelledby=\"collection-label\" aria-describedby=\"collection-note\"></button></form></div>");
    }

    /**
     * The options come from BoardView, so a new view needs no change here. The button Apply sends the form: a change
     * of the selection alone does nothing, so the arrow keys do not send a request at each view.
     */
    private static void appendBoardViewPanel(StringBuilder html, BoardView saved) {
        html.append("<section class=\"panel\"><h2>Board view</h2>")
                .append("<form method=\"post\" action=\"").append(BoardViewHandler.ADDRESS)
                .append("\" data-key=\"board-view\" class=\"panel-row\">")
                .append("<label for=\"board-view\">View of the board</label>")
                .append("<select id=\"board-view\" name=\"").append(BoardViewSelection.PARAMETER_NAME).append("\">");
        for (BoardView view : BoardView.values()) {
            html.append("<option value=\"").append(view.value()).append('"')
                    .append(view == saved ? " selected" : "").append('>')
                    .append(Html.escape(view.displayName())).append("</option>");
        }
        html.append("</select><button>Apply</button></form></section>");
    }

    private void appendWorkerPanel(StringBuilder html, PageModel model) {
        html.append("<section class=\"panel\"><h2>Worker</h2><dl>");
        appendAccount(html);
        model.feature().ifPresent(feature -> appendFeature(html, model.repositoryFullName(), feature));
        appendTerm(html, "Runs since", timeFormat.format(model.board().workerStartedAt()));
        appendTerm(html, "Last GitHub check", model.board().lastCheckAt().map(timeFormat::format).orElse("none yet"));
        appendTerm(html, "Isolation", describeIsolation(model));
        html.append("</dl></section>");
    }

    private void appendAccount(StringBuilder html) {
        String login = Html.escape(account.login());
        html.append("<dt>GitHub account</dt><dd><a class=\"account\" href=\"").append(GITHUB_ADDRESS).append(login)
                .append("\" target=\"_blank\" rel=\"noopener noreferrer\">");
        account.avatar().get().ifPresent(avatar -> html.append("<img src=\"").append(AvatarHandler.ADDRESS)
                .append("?version=").append(avatar.version()).append("\" alt=\"\" width=\"24\" height=\"24\">"));
        html.append(login).append("</a></dd>");
    }

    private static void appendFeature(StringBuilder html, String repositoryFullName, FeatureTarget feature) {
        html.append("<dt>Feature</dt><dd><a href=\"").append(GITHUB_ADDRESS).append(Html.escape(repositoryFullName))
                .append("/issues/").append(feature.issueNumber())
                .append("\" target=\"_blank\" rel=\"noopener noreferrer\">#").append(feature.issueNumber())
                .append("</a>, branch ").append(Html.escape(feature.branch())).append("</dd>");
    }

    private void appendCapacityPanel(StringBuilder html, PageModel model) {
        html.append("<section class=\"panel\"><h2>Capacity</h2><dl>")
                .append("<dt>Issues in work</dt><dd><meter aria-hidden=\"true\" min=\"0\" max=\"").append(model.parallelLimit())
                .append("\" value=\"").append(model.issuesInWork()).append("\"></meter> ")
                .append(model.issuesInWork()).append(" of ").append(model.parallelLimit()).append("</dd>");
        appendTerm(html, "Stopped cards", describeStops(model));
        model.usageWindows().forEach(window -> html.append(usageMeter.renderLong(window)));
        model.budget().ifPresent(budget -> appendTerm(html, "Cost today", CostText.describe(budget)));
        html.append("</dl></section>");
    }

    private void appendAboutPanel(StringBuilder html) {
        html.append("<section class=\"panel\"><h2>About</h2><dl>");
        appendTerm(html, "Version", "RossumWorks " + version);
        html.append("<dt>Source</dt><dd><a href=\"").append(SOURCE_ADDRESS)
                .append("\" target=\"_blank\" rel=\"noopener noreferrer\">github.com/MeterianHQ/rossumworks</a></dd>")
                .append("</dl><p class=\"panel-note\">")
                .append(Html.escape("The name comes from R.U.R. (Rossum's Universal Robots), the play by Karel "
                        + "Čapek from 1920."))
                .append("</p></section>");
    }

    private void appendTerm(StringBuilder html, String term, String value) {
        html.append("<dt>").append(Html.escape(term)).append("</dt><dd>").append(Html.escape(value)).append("</dd>");
    }

    /** For example "same-user". */
    private static String describeIsolation(PageModel model) {
        return model.isolationMode().name().toLowerCase(Locale.ROOT).replace('_', '-');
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
}
