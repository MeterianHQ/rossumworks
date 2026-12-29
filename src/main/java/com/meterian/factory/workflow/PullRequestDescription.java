package com.meterian.factory.workflow;

import com.meterian.factory.environment.ResultFiles;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Builds the body of a pull request from the texts of the agent and the notes of the reviews. */
final class PullRequestDescription {

    static final int MAXIMUM_CHARACTERS = 20_000;
    static final int MAXIMUM_NOTE_CHARACTERS = 1_000;
    /** GitHub accepts 65,536 characters in a body, so all the texts of a body together must stay below it. */
    static final int MAXIMUM_RETROSPECTIVE_CHARACTERS = 5_000;

    private static final String FALLBACK = "The agent wrote no description.";
    private static final String CUT_NOTE = "The description is too long; the factory cut it.";
    private static final Pattern CLOSING_KEYWORD = Pattern.compile(
            "\\b(close[sd]?|fix(?:e[sd])?|resolve[sd]?)\\b(?:\\s*:)?\\s+"
                    + "(?:#\\d+|GH-\\d+|[\\w.-]+/[\\w.-]+#\\d+|https?://github\\.com/[\\w.-]+/[\\w.-]+/issues/\\d+)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS);
    private static final String NOTES_HEADING = "\n\n## Notes of the reviews\n\n";
    private static final String NOTE_CUT = " (cut)";
    private static final String RETROSPECTIVE_HEADING = "\n\n## Retrospective\n\n";
    private static final String RETROSPECTIVE_CUT_NOTE = "The retrospective is too long; the factory cut it.";
    private static final Pattern FACTORY_HEADING = Pattern.compile(
            "^[ \\t]*#{1,6}[ \\t]*(Notes of the reviews|Retrospective)[ \\t]*$",
            Pattern.MULTILINE | Pattern.CASE_INSENSITIVE);
    private static final Pattern LINE_BREAKS = Pattern.compile("\\s*\\R\\s*");
    private static final Pattern TRAILING_NUMBER = Pattern.compile("\\d+$");

    private PullRequestDescription() {
    }

    static String bodyFor(int issueNumber, ResultFiles resultFiles, Path worktree) {
        return bodyIfDescribed(issueNumber, resultFiles, worktree)
                .orElseGet(() -> buildBody(issueNumber, FALLBACK));
    }

    /** The body, or empty when the agent wrote no usable description. */
    static Optional<String> bodyIfDescribed(int issueNumber, ResultFiles resultFiles, Path worktree) {
        String text = AgentTextFile.read(resultFiles, worktree, "description.md").strip();
        if (text.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(buildBody(issueNumber, neutralizeAgentText(cutToMaximum(text))));
    }

    /** Only the sections of the factory may have their headings, so such a heading of the agent loses its marks. */
    private static String neutralizeAgentText(String text) {
        return FACTORY_HEADING.matcher(neutralizeClosingKeywords(text)).replaceAll("$1");
    }

    /**
     * Replaces the retrospective section of the body with the answers of the agent. Without answers, the body has no
     * retrospective section. The section comes before the notes of the reviews.
     */
    static String withRetrospective(String body, Optional<String> answers) {
        String withoutNotes = removeNotesSection(body);
        String notesSection = body.substring(withoutNotes.length());
        String retrospectiveSection = answers
                .map(text -> RETROSPECTIVE_HEADING + neutralizeAgentText(cutRetrospectiveToMaximum(text)))
                .orElse("");
        return removeSection(withoutNotes, RETROSPECTIVE_HEADING) + retrospectiveSection + notesSection;
    }

    /**
     * Replaces the notes section of the body with the notes of the last review round. Without a note, the body has
     * no notes section. Each note is agent text, so it gets one line, a length cut, and no closing keyword.
     */
    static String withReviewNotes(String body, List<ReviewNote> notes) {
        String withoutNotes = removeNotesSection(body);
        if (notes.isEmpty()) {
            return withoutNotes;
        }
        String lines = notes.stream().map(PullRequestDescription::renderNoteLine).collect(Collectors.joining("\n"));
        return withoutNotes + NOTES_HEADING + cutToMaximum(lines);
    }

    private static String removeNotesSection(String body) {
        return removeSection(body, NOTES_HEADING);
    }

    /** Removes the text from the last heading to the end. */
    private static String removeSection(String body, String heading) {
        int sectionStart = body.lastIndexOf(heading);
        return sectionStart < 0 ? body : body.substring(0, sectionStart);
    }

    private static String renderNoteLine(ReviewNote reviewNote) {
        String reviewName = reviewNote.reviewName();
        String text = reviewNote.note().title() + ": " + reviewNote.note().detail();
        String oneLine = LINE_BREAKS.matcher(text.strip()).replaceAll(" ");
        return "- " + reviewName + ": " + neutralizeClosingKeywords(cutNoteToMaximum(oneLine));
    }

    private static String cutNoteToMaximum(String line) {
        return line.length() <= MAXIMUM_NOTE_CHARACTERS ? line : line.substring(0, MAXIMUM_NOTE_CHARACTERS) + NOTE_CUT;
    }

    private static String buildBody(int issueNumber, String description) {
        return "Fixes #" + issueNumber + "\n\n## The change\n\n" + description
                + "\n\nThe factory made this change for the issue #" + issueNumber + ".";
    }

    private static String cutToMaximum(String text) {
        return cutText(text, MAXIMUM_CHARACTERS, CUT_NOTE);
    }

    private static String cutRetrospectiveToMaximum(String answers) {
        return cutText(answers, MAXIMUM_RETROSPECTIVE_CHARACTERS, RETROSPECTIVE_CUT_NOTE);
    }

    private static String cutText(String text, int maximumCharacters, String cutNote) {
        return text.length() <= maximumCharacters ? text
                : text.substring(0, maximumCharacters) + "\n\n" + cutNote;
    }

    private static String neutralizeClosingKeywords(String text) {
        return CLOSING_KEYWORD.matcher(text)
                .replaceAll(match -> match.group(1) + " issue " + numberAtTheEnd(match.group()));
    }

    private static String numberAtTheEnd(String reference) {
        Matcher matcher = TRAILING_NUMBER.matcher(reference);
        matcher.find();
        return matcher.group();
    }
}
