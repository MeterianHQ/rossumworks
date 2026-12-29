package com.meterian.factory.web;

import com.meterian.factory.agent.UsageWindow;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Writes a usage window as a meter with its percent. The meter turns yellow at 70% and red at 90%, as the browser
 * shows the low and high ranges. The tooltip tells the time of the value.
 */
final class UsageMeter {

    private final DateTimeFormatter timeFormat;

    UsageMeter(ZoneId zone) {
        this.timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone);
    }

    /** The form of the header, for example "Week" and the meter. */
    String renderShort(UsageWindow window) {
        return "<span class=\"usage-item\" title=\"" + writeTooltip(window) + "\"><span class=\"usage-name\">"
                + Html.escape(findShortName(window.name())) + "</span>" + renderMeter(window) + "</span>";
    }

    /** The form of the Settings page: one term and its value in a description list. */
    String renderLong(UsageWindow window) {
        return "<dt>" + Html.escape(findLongName(window.name())) + "</dt><dd title=\"" + writeTooltip(window) + "\">"
                + renderMeter(window) + "</dd>";
    }

    private String renderMeter(UsageWindow window) {
        long percent = Math.clamp(Math.round(window.utilization() * 100), 0, 100);
        return "<meter min=\"0\" max=\"100\" low=\"70\" high=\"90\" optimum=\"0\" value=\"" + percent
                + "\"></meter> " + percent + "%";
    }

    private String writeTooltip(UsageWindow window) {
        return Html.escape("Read at " + timeFormat.format(window.reportedAt()));
    }

    private static String findShortName(String windowName) {
        return switch (windowName) {
            case "five_hour" -> "5h";
            case "seven_day" -> "Week";
            default -> windowName;
        };
    }

    private static String findLongName(String windowName) {
        return switch (windowName) {
            case "five_hour" -> "5-hour usage";
            case "seven_day" -> "Weekly usage";
            default -> windowName;
        };
    }
}
