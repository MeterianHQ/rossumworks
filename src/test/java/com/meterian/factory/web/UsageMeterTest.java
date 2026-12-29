package com.meterian.factory.web;

import static com.meterian.factory.web.PageModelBuilder.NOW;
import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.agent.UsageWindow;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class UsageMeterTest {

    private final UsageMeter meter = new UsageMeter(ZoneOffset.UTC);

    @Test
    void theMeterStartsHiddenFromTheScreenReadersBecauseThePercentFollowsIt() {
        String html = meter.renderShort(window("five_hour", 0.5));

        assertThat(html).contains("<meter aria-hidden=\"true\" min=\"0\" max=\"100\" ").contains("</meter> 50%");
    }

    @Test
    void aUtilizationAbove100PercentShowsAs100() {
        String html = meter.renderShort(window("five_hour", 1.5));

        assertThat(html).contains("value=\"100\"").contains("</meter> 100%");
    }

    @Test
    void aNegativeUtilizationShowsAs0() {
        String html = meter.renderShort(window("five_hour", -0.2));

        assertThat(html).contains("value=\"0\"").contains("</meter> 0%");
    }

    @Test
    void anUnknownNameIsEscapedInTheShortForm() {
        String html = meter.renderShort(window("<x>", 0.5));

        assertThat(html).contains("&lt;x&gt;").doesNotContain("<x>");
    }

    @Test
    void anUnknownNameIsEscapedInTheLongForm() {
        String html = meter.renderLong(window("<x>", 0.5));

        assertThat(html).contains("&lt;x&gt;").doesNotContain("<x>");
    }

    @Test
    void theTooltipUsesTheZoneOfThePage() {
        UsageMeter romeMeter = new UsageMeter(ZoneId.of("Europe/Rome"));

        assertThat(romeMeter.renderShort(window("five_hour", 0.5))).contains("title=\"Read at 2026-11-02 11:00\"");
    }

    @Test
    void theShortNamesAreFiveHoursAndWeek() {
        assertThat(meter.renderShort(window("five_hour", 0.5))).contains("<span class=\"usage-name\">5h</span>");
        assertThat(meter.renderShort(window("seven_day", 0.5))).contains("<span class=\"usage-name\">Week</span>");
    }

    @Test
    void theLongNamesAreTheFiveHourUsageAndTheWeeklyUsage() {
        assertThat(meter.renderLong(window("five_hour", 0.5))).startsWith("<dt>5-hour usage</dt>");
        assertThat(meter.renderLong(window("seven_day", 0.5))).startsWith("<dt>Weekly usage</dt>");
    }

    @Test
    void aWindowDescribesItselfAsTextForTheScreenReaders() {
        assertThat(meter.describe(window("five_hour", 0.954))).isEqualTo("5h 95%");
    }

    private static UsageWindow window(String name, double utilization) {
        return new UsageWindow(name, utilization, NOW.plus(Duration.ofHours(1)), "allowed", NOW);
    }
}
