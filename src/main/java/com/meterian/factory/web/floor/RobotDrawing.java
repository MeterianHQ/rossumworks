package com.meterian.factory.web.floor;

import com.meterian.factory.board.IssueCard;
import com.meterian.factory.state.Verdict;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Draws a robot as inline SVG. floor.css gives the colors to the classes. */
final class RobotDrawing {

    private static final double LAMPS_CENTER = 60;
    private static final double LAMPS_WIDTH = 58;
    private static final double MAXIMUM_LAMP_DISTANCE = 14.6;
    private static final double MAXIMUM_LAMP_RADIUS = 5;

    private static final String FRAME = """
            <path class="line" d="M60 24V12M26 88L14 114M45 132v14M75 132v14"/>\
            <circle class="line signal" cx="60" cy="9" r="7"/>\
            <path class="line foot" d="M34 154q0-10 12-10h6v10zM86 154q0-10-12-10h-6v10z"/>\
            <rect class="line skin" x="32" y="24" width="56" height="45" rx="13"/>\
            <rect class="line skin" x="26" y="74" width="68" height="60" rx="11"/>\
            <path class="shade" d="M82 78v52"/>""";

    String render(IssueCard card, RobotMood mood, List<String> reviewNames) {
        return "<svg class=\"robot\" viewBox=\"0 0 142 158\" aria-hidden=\"true\"><g class=\"figure\">" + FRAME
                + drawFace(mood) + drawLamps(reviewNames, card.record().reviews())
                + "<text class=\"number\" x=\"60\" y=\"121\" text-anchor=\"middle\">" + card.issueNumber() + "</text>"
                + "<g class=\"tool\">" + drawTool(mood) + "</g></g></svg>";
    }

    private static String drawFace(RobotMood mood) {
        return switch (mood) {
            case SLEEPS -> "<path class=\"line\" d=\"M43 45q5 5 10 0M67 45q5 5 10 0M55 58h10\"/>";
            case BLOCKED -> "<path class=\"line\" d=\"M43 40l9 9M52 40l-9 9M68 40l9 9M77 40l-9 9M50 60q10-7 20 0\"/>";
            case DELIVERED -> "<path class=\"line\" d=\"M42 47q6-9 12 0M66 47q6-9 12 0M50 56q10 8 20 0\"/>";
            case APPROVAL, WAITING, LIVE, SENT, CHECKS, WORKS -> """
                    <circle class="eye" cx="48" cy="44" r="6"/><circle class="eye" cx="72" cy="44" r="6"/>\
                    <circle class="glint" cx="50" cy="42" r="2"/><circle class="glint" cx="74" cy="42" r="2"/>\
                    <path class="line" d="M50 56q10 8 20 0"/>""";
        };
    }

    /** The lamps are in one row on the chest. Many lamps are smaller, so that they stay on the chest. */
    private static String drawLamps(List<String> reviewNames, Map<String, Verdict> verdicts) {
        double distance = Math.min(MAXIMUM_LAMP_DISTANCE, LAMPS_WIDTH / Math.max(1, reviewNames.size()));
        double radius = Math.min(MAXIMUM_LAMP_RADIUS, distance * 0.4);
        double firstCenter = LAMPS_CENTER - distance * (reviewNames.size() - 1) / 2;
        return IntStream.range(0, reviewNames.size())
                .mapToObj(index -> String.format(Locale.ROOT,
                        "<circle class=\"lamp %s\" cx=\"%.1f\" cy=\"88\" r=\"%.1f\"/>",
                        findLampClass(verdicts.get(reviewNames.get(index))), firstCenter + distance * index, radius))
                .collect(Collectors.joining());
    }

    private static String findLampClass(Verdict verdict) {
        if (verdict == null) {
            return "lamp-none";
        }
        return verdict == Verdict.APPROVE ? "lamp-passed" : "lamp-failed";
    }

    private static String drawTool(RobotMood mood) {
        return switch (mood) {
            case APPROVAL, WAITING -> """
                    <path class="line" d="M94 88L112 56V22"/>\
                    <path class="line paint-yellow" d="M112 20h26l-8 9 8 9h-26z"/>""";
            case DELIVERED -> """
                    <path class="line" d="M94 90l10 16"/>\
                    <rect class="line paint-wood" x="86" y="104" width="40" height="32"/>\
                    <path class="line" d="M97 120l7 7 12-14"/>""";
            case CHECKS -> """
                    <path class="line" d="M94 88l20 2M114 86l-6 10"/>\
                    <circle class="line paint-sky" cx="124" cy="76" r="13"/>""";
            case WORKS -> """
                    <path class="line" d="M94 88l22 4V64"/>\
                    <rect class="line paint-steel" x="102" y="52" width="28" height="14" rx="3"/>""";
            case LIVE -> """
                    <path class="line" d="M94 88l18 12M33 44a27 27 0 0 1 54 0"/>\
                    <rect class="line paint-blue" x="26" y="38" width="10" height="17" rx="4"/>\
                    <rect class="line paint-blue" x="84" y="38" width="10" height="17" rx="4"/>""";
            case BLOCKED, SENT, SLEEPS -> "<path class=\"line\" d=\"M94 88l8 26\"/>";
        };
    }
}
