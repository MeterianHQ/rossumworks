package com.meterian.factory.agent;

import java.util.Comparator;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The version of the claude program that ran a phase, for example 2.1.277. */
public record ClaudeVersion(int major, int minor, int patch) implements Comparable<ClaudeVersion> {

    /** Measured: 2.1.276 reports the cost of the phase, and 2.1.277 reports the total cost of the session. */
    public static final ClaudeVersion FIRST_WITH_SESSION_TOTAL = new ClaudeVersion(2, 1, 277);

    private static final Pattern VERSION_PATTERN = Pattern.compile("(\\d{1,9})\\.(\\d{1,9})\\.(\\d{1,9})");
    private static final Comparator<ClaudeVersion> ORDER = Comparator.comparingInt(ClaudeVersion::major)
            .thenComparingInt(ClaudeVersion::minor)
            .thenComparingInt(ClaudeVersion::patch);

    /** Gives empty for a text that is not three numbers. */
    public static Optional<ClaudeVersion> parse(String text) {
        Matcher matcher = VERSION_PATTERN.matcher(text);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        return Optional.of(new ClaudeVersion(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)),
                Integer.parseInt(matcher.group(3))));
    }

    public boolean reportsSessionTotal() {
        return compareTo(FIRST_WITH_SESSION_TOTAL) >= 0;
    }

    @Override
    public int compareTo(ClaudeVersion other) {
        return ORDER.compare(this, other);
    }
}
