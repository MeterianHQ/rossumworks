package com.meterian.factory.container;

/**
 * Shows a text that can come from the agent as code. A note can show the text on GitHub, and a mention, a link, or
 * an HTML tag has no effect in code.
 */
final class CodeText {

    private static final String EMPTY_TEXT = "(no text)";

    private CodeText() {
    }

    /** Gives one line, because an empty line ends the code. */
    static String format(String text) {
        String line = text.replaceAll("[\\s\\p{Cntrl}]+", " ").strip();
        if (line.isEmpty()) {
            return EMPTY_TEXT;
        }
        // Only a longer row of backticks than the rows in the text cannot end in the text.
        String fence = "`".repeat(findLongestRowOfBackticks(line) + 1);
        return fence + " " + line + " " + fence;
    }

    private static int findLongestRowOfBackticks(String line) {
        int longest = 0;
        int current = 0;
        for (char character : line.toCharArray()) {
            current = character == '`' ? current + 1 : 0;
            longest = Math.max(longest, current);
        }
        return longest;
    }
}
