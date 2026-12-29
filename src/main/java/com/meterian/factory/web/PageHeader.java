package com.meterian.factory.web;

import com.meterian.factory.board.FactoryState;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.usage.BudgetStatus;
import com.meterian.factory.usage.DollarAmount;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Writes the header of each page in one line: the repository, the state of the factory, and the usage. The state
 * and the usage open the Settings page. The warnings and the notices go under the header.
 */
final class PageHeader {

    private static final int OLD_CHECK_POLL_INTERVALS = 3;
    private static final String PAUSED_NOTE = "new issues paused";
    private static final String OPEN_THE_SETTINGS = "Open the settings";

    private final DateTimeFormatter timeFormat;
    private final UsageMeter usageMeter;

    PageHeader(ZoneId zone) {
        this.timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone);
        this.usageMeter = new UsageMeter(zone);
    }

    String render(PageModel model) {
        StringBuilder html = new StringBuilder("<header class=\"topbar\"><div class=\"brand\">")
                .append("<span class=\"repository\">").append(Html.escape(model.repositoryFullName()))
                .append("</span>");
        model.feature().ifPresent(feature -> appendFeature(html, feature));
        html.append("</div>");
        appendState(html, model);
        appendUsage(html, model);
        html.append("</header>");
        appendWarnings(html, model);
        appendNotices(html, model);
        return html.toString();
    }

    private void appendFeature(StringBuilder html, FeatureTarget feature) {
        html.append("<span class=\"feature\">")
                .append(Html.escape("Feature #" + feature.issueNumber() + ", branch " + feature.branch()))
                .append("</span>");
    }

    private void appendState(StringBuilder html, PageModel model) {
        FactoryStateText state = FactoryStateText.describe(model.factoryState(), model.issuesInWork());
        String name = model.collectionPaused() ? state.label() + ", " + PAUSED_NOTE : state.label();
        html.append("<a class=\"state state-").append(state.className()).append("\" ")
                .append(writeSettingsLink(name)).append("<span class=\"state-value\">").append(state.label())
                .append("</span>");
        if (model.collectionPaused()) {
            html.append("<span class=\"state-note\">").append(PAUSED_NOTE).append("</span>");
        }
        html.append("</a>");
    }

    private void appendUsage(StringBuilder html, PageModel model) {
        if (model.usageWindows().isEmpty() && model.budget().isEmpty()) {
            return;
        }
        html.append("<a class=\"usage-summary\" ").append(writeSettingsLink(describeUsage(model)));
        model.usageWindows().forEach(window -> html.append(usageMeter.renderShort(window)));
        model.budget().ifPresent(budget -> appendCostOfToday(html, budget));
        html.append("</a>");
    }

    private void appendCostOfToday(StringBuilder html, BudgetStatus budget) {
        html.append("<span class=\"usage-item\"><span class=\"usage-name\">Today</span>")
                .append(Html.escape(describeCostOfToday(budget))).append("</span>");
    }

    private static String describeCostOfToday(BudgetStatus budget) {
        return DollarAmount.format(budget.costToday()) + " of " + DollarAmount.format(budget.dailyBudget());
    }

    /** The name of the link starts with its visible text, so the voice control finds the link by that text. */
    private String describeUsage(PageModel model) {
        List<String> parts = new ArrayList<>(model.usageWindows().stream().map(usageMeter::describe).toList());
        model.budget().ifPresent(budget -> parts.add("Today " + describeCostOfToday(budget)));
        return "Usage: " + String.join(", ", parts);
    }

    private static String writeSettingsLink(String name) {
        return "href=\"" + PageName.SETTINGS.address() + "\" aria-label=\"" + Html.escape(name + ". "
                + OPEN_THE_SETTINGS) + "\" title=\"" + OPEN_THE_SETTINGS + "\">";
    }

    private void appendWarnings(StringBuilder html, PageModel model) {
        model.warning().ifPresent(warning -> html.append("<p class=\"warning\">")
                .append(Html.escape(warning)).append("</p>"));
        if (isLastCheckOld(model)) {
            html.append("<p class=\"warning\">The last GitHub check is old.</p>");
        }
    }

    private void appendNotices(StringBuilder html, PageModel model) {
        describeFactoryState(model.factoryState())
                .ifPresent(notice -> html.append("<p class=\"notice\">").append(notice).append("</p>"));
        describePausedCollection(model)
                .ifPresent(notice -> html.append("<p class=\"notice\">").append(notice).append("</p>"));
        model.phasesResumeAt().ifPresent(resumesAt -> html.append("<p class=\"notice\">")
                .append(Html.escape("New phases start again at " + timeFormat.format(resumesAt) + "."))
                .append("</p>"));
    }

    /** Without a check, the start of the worker is the reference time. */
    private boolean isLastCheckOld(PageModel model) {
        Instant lastCheck = model.board().lastCheckAt().orElse(model.board().workerStartedAt());
        Duration limit = model.pollInterval().multipliedBy(OLD_CHECK_POLL_INTERVALS);
        return Duration.between(lastCheck, model.renderedAt()).compareTo(limit) > 0;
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

    /** The cards of a stopped factory do not continue, so the notice does not tell it. */
    private Optional<String> describePausedCollection(PageModel model) {
        if (!model.collectionPaused()) {
            return Optional.empty();
        }
        String notice = "The collection of new issues is paused.";
        return Optional.of(model.factoryState() == FactoryState.RUNNING
                ? notice + " The cards on the board continue." : notice);
    }
}
