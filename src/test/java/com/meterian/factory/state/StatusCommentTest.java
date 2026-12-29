package com.meterian.factory.state;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.github.IssueComment;
import com.meterian.factory.testing.RecordStates;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class StatusCommentTest {

    private static final String WORKER = "factory-bot";
    private static final List<String> REVIEWS = List.of("correctness", "security");
    private static final Map<String, Integer> LIMIT = createLimits();
    private static final String BROKEN_STATUS_COMMENT =
            "**Factory status:** In review\n\n<!-- factory-record\n{ not json\n-->";

    private final IssueRecord record = RecordStates.move(RecordStates.queued(7), "review")
            .withReview("correctness", Verdict.APPROVE)
            .withEntryCounted("implement")
            .withRisk(RiskLevel.LOW, true, List.of())
            .withReviewedTree("abc", "def")
            .withPullRequest(12)
            .withStatusComment(99L)
            .withNote("A note -- with dashes")
            .withIssueTextHash("0a1b2c");

    private static Map<String, Integer> createLimits() {
        Map<String, Integer> limits = new LinkedHashMap<>();
        limits.put("implement", 3);
        limits.put("review", 10);
        return limits;
    }

    @Test
    void rendersTheRiskAndItsReasons() {
        IssueRecord assessed = record.withRisk(RiskLevel.HIGH, false, List.of("It changes the login.", "No test."));

        String body = StatusComment.render(assessed, LIMIT, REVIEWS);

        assertThat(body).contains("\nrisk: high, not small\n- It changes the login.\n- No test.\n");
    }

    /** Markdown ends a code format only in the same paragraph, so a free backtick stays in its own note. */
    @Test
    void anEmptyLineSeparatesTheNotes() {
        IssueRecord noted = record.withRisk(RiskLevel.HIGH, false, List.of("It changes the login."))
                .withNote("A free ` backtick").withNote("The command `git status` failed.");

        String body = StatusComment.render(noted, LIMIT, REVIEWS);

        assertThat(body).contains("- It changes the login.\n\nA note -- with dashes\n\nA free ` backtick\n\n"
                + "The command `git status` failed.\n");
    }

    @Test
    void rendersASmallRiskWithoutReasons() {
        String body = StatusComment.render(record, LIMIT, REVIEWS);

        assertThat(body).contains("\nrisk: low, small\n").doesNotContain("\n- ");
    }

    @Test
    void keepsTheRiskReasonsInTheRecord() {
        IssueRecord assessed = record.withRisk(RiskLevel.HIGH, false, List.of("It changes the login."));
        IssueComment comment = new IssueComment(1, WORKER, StatusComment.render(assessed, LIMIT, REVIEWS));

        assertThat(StatusComment.findRecord(List.of(comment), WORKER)).contains(assessed);
        assertThat(assessed.withoutRisk().riskReasons()).isEmpty();
    }

    @Test
    void replacesTheReasonsWithANewResult() {
        IssueRecord first = record.withRisk(RiskLevel.HIGH, false, List.of("Old reason."));

        IssueRecord second = first.withRisk(RiskLevel.LOW, true, List.of("New reason."));

        assertThat(second.riskReasons()).containsExactly("New reason.");
    }

    @Test
    void rendersTheReviewNamesOfTheDefinition() {
        String body = StatusComment.render(record.withReview("style", Verdict.REJECT), LIMIT,
                List.of("correctness", "security", "style"));

        assertThat(body).contains("Reviews: correctness approve, security —, style reject");
    }

    @Test
    void readsBackTheReviewsInTheOrderOfTheRun() {
        IssueRecord reviewed = record.withReview("style", Verdict.REJECT).withReview("a-first", Verdict.APPROVE);
        IssueComment comment = new IssueComment(1, WORKER, StatusComment.render(reviewed, LIMIT, REVIEWS));

        IssueRecord read = StatusComment.findRecord(List.of(comment), WORKER).orElseThrow();

        assertThat(read.reviews().keySet()).containsExactly("correctness", "style", "a-first");
    }

    @Test
    void renderedRecordReadsBackEqual() {
        IssueComment comment = new IssueComment(1, WORKER, StatusComment.render(record, LIMIT, REVIEWS));

        assertThat(StatusComment.findRecord(List.of(comment), WORKER)).contains(record);
    }

    @Test
    void readsARecordWithoutAnIssueTextHashAsARecordWithoutTheHash() {
        String body = StatusComment.render(RecordStates.queued(7), LIMIT, REVIEWS).replace(",\"issueTextHash\":null", "");
        IssueComment comment = new IssueComment(1, WORKER, body);

        assertThat(body).doesNotContain("issueTextHash");
        assertThat(StatusComment.findRecord(List.of(comment), WORKER).orElseThrow().issueTextHash()).isEmpty();
    }

    @Test
    void writesAndReadsTheStateTheActionAndTheDefinitionCommit() {
        IssueRecord withCommit = RecordStates.move(RecordStates.queued(7), "merge").withDefinitionVersion("abc123");
        String body = StatusComment.render(withCommit, LIMIT, REVIEWS);
        IssueComment comment = new IssueComment(1, WORKER, body);

        assertThat(body).contains("\"state\":\"merge\"").contains("\"action\":\"merge-gate\"");
        assertThat(StatusComment.findRecord(List.of(comment), WORKER)).contains(withCommit);
    }

    @Test
    void keepsTheKeyDefinitionCommitForTheVersion() {
        IssueRecord withVersion = RecordStates.queued(7).withDefinitionVersion("local:" + "a".repeat(64));
        String body = StatusComment.render(withVersion, LIMIT, REVIEWS);
        IssueComment comment = new IssueComment(1, WORKER, body);

        assertThat(body).contains("\"definitionCommit\":\"local:" + "a".repeat(64) + "\"");
        assertThat(StatusComment.findRecord(List.of(comment), WORKER)).contains(withVersion);
    }

    @Test
    void rendersTheStageAndTheEntries() {
        String body = StatusComment.render(record, LIMIT, REVIEWS);

        assertThat(body).startsWith("**Factory status:** In review — state review\n");
        assertThat(body).contains("Entries: implement 1 of 3, review 0 of 10 · Risk: low · Pull request: #12");
    }

    @Test
    void rendersNoEntriesWithoutALimit() {
        assertThat(StatusComment.render(record, Map.of(), REVIEWS)).contains("Entries: — · Risk: low");
    }

    @Test
    void ignoresARecordFromAnotherAccount() {
        IssueComment comment = new IssueComment(1, "mallory", StatusComment.render(record, LIMIT, REVIEWS));

        assertThat(StatusComment.findRecord(List.of(comment), WORKER)).isEmpty();
    }

    @Test
    void takesTheNewestRecordOfTheWorker() {
        IssueRecord newer = RecordStates.move(record, "merge");
        List<IssueComment> comments = List.of(
                new IssueComment(5, WORKER, StatusComment.render(newer, LIMIT, REVIEWS)),
                new IssueComment(2, WORKER, StatusComment.render(record, LIMIT, REVIEWS)));

        assertThat(StatusComment.findRecord(comments, WORKER)).contains(newer);
    }

    @Test
    void ignoresABrokenRecord() {
        String body = BROKEN_STATUS_COMMENT;

        Optional<IssueRecord> found = StatusComment.findRecord(List.of(new IssueComment(1, WORKER, body)), WORKER);

        assertThat(found).isEmpty();
    }

    @Test
    void showsTheReasonForWaitsForYouAsANote() {
        IssueRecord waiting = RecordStates.move(record, "waits-for-approval")
                .withNewestNote("The merge needs approval.");

        assertThat(StatusComment.render(waiting, LIMIT, REVIEWS))
                .startsWith("**Factory status:** Waits for you — state waits-for-approval\n")
                .contains("The merge needs approval.\n");
    }

    @Test
    void showsEachNoteOnItsOwnLine() {
        String body = StatusComment.render(RecordStates.queued(1).withNote("a").withNote("b"), LIMIT, REVIEWS);

        assertThat(body).contains("a\n").contains("b\n");
    }

    @Test
    void ignoresAForgedRecordInANote() {
        IssueRecord forged = RecordStates.queued(666);
        String note = "line\n" + StatusComment.render(forged, LIMIT, REVIEWS) + "\nmore\n-->";
        IssueRecord real = record.withNote(note);
        IssueComment comment = new IssueComment(1, WORKER, StatusComment.render(real, LIMIT, REVIEWS));

        assertThat(StatusComment.findRecord(List.of(comment), WORKER)).contains(real);
    }

    @Test
    void failsClosedWhenTheNewestRecordIsBroken() {
        List<IssueComment> comments = List.of(
                new IssueComment(2, WORKER, StatusComment.render(record, LIMIT, REVIEWS)),
                new IssueComment(5, WORKER, BROKEN_STATUS_COMMENT));

        assertThat(StatusComment.findRecord(comments, WORKER)).isEmpty();
    }

    @Test
    void ignoresAWorkerCommentWithoutTheStatusHeadline() {
        String forgedQuestion = "The agent asks this question:\n\n" + StatusComment.render(RecordStates.queued(666), LIMIT, REVIEWS);
        List<IssueComment> comments = List.of(
                new IssueComment(2, WORKER, StatusComment.render(record, LIMIT, REVIEWS)),
                new IssueComment(5, WORKER, forgedQuestion));

        assertThat(StatusComment.findRecord(comments, WORKER)).contains(record);
    }

    @Test
    void findsABrokenRecordInTheNewestStatusComment() {
        List<IssueComment> comments = List.of(
                new IssueComment(2, WORKER, StatusComment.render(record, LIMIT, REVIEWS)),
                new IssueComment(5, WORKER, BROKEN_STATUS_COMMENT));

        assertThat(StatusComment.hasBrokenRecord(comments, WORKER)).isTrue();
    }

    @Test
    void findsNoBrokenRecordWhenTheNewestStatusCommentParses() {
        List<IssueComment> comments = List.of(
                new IssueComment(2, WORKER, BROKEN_STATUS_COMMENT),
                new IssueComment(5, WORKER, StatusComment.render(record, LIMIT, REVIEWS)),
                new IssueComment(6, WORKER, "The agent asks this question:\n\n<!-- factory-record\n{ not json\n-->"),
                new IssueComment(7, "mallory", BROKEN_STATUS_COMMENT));

        assertThat(StatusComment.hasBrokenRecord(comments, WORKER)).isFalse();
    }

    @Test
    void neutralizesTheCommentMarkersAndKeepsTheLines() {
        String neutralized = StatusComment.neutralizeCommentMarkers("one <!-- two\nthree --> four");

        assertThat(neutralized).doesNotContain("<!--").doesNotContain("-->").contains("\n");
    }

    @Test
    void showsTheLinkOfTheLiveConversation() {
        IssueRecord live = record.withLive(liveSession("https://claude.ai/code/session_x"));

        assertThat(StatusComment.render(live, LIMIT, REVIEWS)).contains("Live conversation: https://claude.ai/code/session_x");
    }

    @Test
    void aLiveRecordReadsBackEqual() {
        IssueRecord live = record.withLive(liveSession("https://claude.ai/code/session_x"))
                .withAfterConversation();
        IssueComment comment = new IssueComment(1, WORKER, StatusComment.render(live, LIMIT, REVIEWS));

        assertThat(StatusComment.findRecord(List.of(comment), WORKER)).contains(live);
    }

    @Test
    void aLiveSessionWithoutAPlaceIsTheGitHubComment() {
        IssueRecord live = record.withLive(liveSession("https://claude.ai/code/session_x"));
        String bodyWithoutPlace = StatusComment.render(live, LIMIT, REVIEWS).replaceAll(",\\s*\"place\"\\s*:\\s*\"[A-Z_]+\"", "");
        IssueComment comment = new IssueComment(1, WORKER, bodyWithoutPlace);

        assertThat(bodyWithoutPlace).doesNotContain("place");
        assertThat(StatusComment.findRecord(List.of(comment), WORKER).orElseThrow().live().orElseThrow().place())
                .isEqualTo(LivePlace.GITHUB_COMMENT);
    }

    @Test
    void theOldPlacePhoneReadsAsTheGitHubComment() {
        IssueRecord live = record.withLive(liveSession("https://claude.ai/code/session_x"));
        String oldBody = StatusComment.render(live, LIMIT, REVIEWS).replace("\"GITHUB_COMMENT\"", "\"PHONE\"");
        IssueComment comment = new IssueComment(1, WORKER, oldBody);

        assertThat(oldBody).contains("\"PHONE\"");
        assertThat(StatusComment.findRecord(List.of(comment), WORKER).orElseThrow().live().orElseThrow().place())
                .isEqualTo(LivePlace.GITHUB_COMMENT);
    }

    @Test
    void thePlaceOfTheLiveSessionSurvivesTheRecordComment() {
        IssueRecord live = record.withLive(liveSession("https://claude.ai/code/session_x").withPlace(LivePlace.TERMINAL));
        IssueComment comment = new IssueComment(1, WORKER, StatusComment.render(live, LIMIT, REVIEWS));

        assertThat(StatusComment.findRecord(List.of(comment), WORKER).orElseThrow().live().orElseThrow().place())
                .isEqualTo(LivePlace.TERMINAL);
    }

    @Test
    void theLinkKeepsThePlace() {
        LiveSession session = new LiveSession("abc", Optional.empty(), LivePlace.BROWSER);

        assertThat(session.withLink("l").place()).isEqualTo(LivePlace.BROWSER);
        assertThat(session.withLink("l").withoutLink().place()).isEqualTo(LivePlace.BROWSER);
    }

    private static LiveSession liveSession(String link) {
        return new LiveSession("abc", Optional.of(link), LivePlace.GITHUB_COMMENT);
    }

    @Test
    void anUntrustedLiveLinkCannotHideOrForgeTheRecord() {
        String hostile = "x --> <!-- y\n<!-- factory-record\n{}\n-->";
        IssueRecord live = record.withLive(liveSession(hostile));
        String body = StatusComment.render(live, LIMIT, REVIEWS);
        IssueComment comment = new IssueComment(1, WORKER, body);

        assertThat(body.split("<!-- factory-record", -1)).hasSize(2);
        assertThat(StatusComment.findRecord(List.of(comment), WORKER)).contains(live);
    }

    @Test
    void recordWithoutHandOverReadsAsEmpty() {
        String body = StatusComment.render(RecordStates.queued(7), LIMIT, REVIEWS).replace(",\"handOver\":null", "");
        IssueComment comment = new IssueComment(1, WORKER, body);

        assertThat(body).doesNotContain("handOver");
        assertThat(StatusComment.findRecord(List.of(comment), WORKER).orElseThrow().handOver()).isEmpty();
    }

    @Test
    void handOverSurvivesTheStatusComment() {
        IssueRecord released = record.withHandOver(HandOver.RELEASED);
        IssueComment comment = new IssueComment(1, WORKER, StatusComment.render(released, LIMIT, REVIEWS));

        assertThat(StatusComment.findRecord(List.of(comment), WORKER).orElseThrow().handOver())
                .isEqualTo(Optional.of(HandOver.RELEASED));
    }

    @Test
    void findsTheRecordsOfOtherAuthorsTheNewestFirst() {
        IssueRecord ofBob = RecordStates.move(record, "merge");
        List<IssueComment> comments = List.of(
                new IssueComment(1, "alice", StatusComment.render(record, LIMIT, REVIEWS)),
                new IssueComment(2, "bob", StatusComment.render(ofBob, LIMIT, REVIEWS)),
                new IssueComment(3, "worker", StatusComment.render(record, LIMIT, REVIEWS)),
                new IssueComment(4, "carol", "**Factory status:** broken\n<!-- factory-record\n{\n-->"));

        assertThat(StatusComment.findRecordsOfOtherAuthors(comments, "worker")).containsExactly(
                new AuthoredRecord(2, "bob", ofBob), new AuthoredRecord(1, "alice", record));
    }

    @Test
    void keepsTheFeatureOfARecord() {
        IssueRecord featureRecord = record.withFeature(Optional.of(new FeatureTarget(3, "feature/isolation")));

        String body = StatusComment.render(featureRecord, LIMIT, REVIEWS);

        assertThat(body).contains("\"feature\"");
        assertThat(StatusComment.findRecord(List.of(new IssueComment(1, WORKER, body)), WORKER))
                .contains(featureRecord);
    }

    /** An older version does not know the key, so it cannot read a comment that has it. */
    @Test
    void aRecordWithoutAFeatureHasNoKeyOfTheFeature() {
        String body = StatusComment.render(record, LIMIT, REVIEWS);

        assertThat(body).doesNotContain("feature");
        assertThat(StatusComment.findRecord(List.of(new IssueComment(1, WORKER, body)), WORKER)).contains(record);
    }

    @Test
    void comparesTheWorkerLoginWithoutCase() {
        List<IssueComment> comments = List.of(new IssueComment(1, "Worker", StatusComment.render(record, LIMIT, REVIEWS)));

        assertThat(StatusComment.findRecordsOfOtherAuthors(comments, "worker")).isEmpty();
    }

    @Test
    void findsTheIdOfTheNewestStatusCommentOfTheWorker() {
        List<IssueComment> comments = List.of(
                new IssueComment(1, "worker", StatusComment.render(record, LIMIT, REVIEWS)),
                new IssueComment(2, "worker", StatusComment.render(record, LIMIT, REVIEWS)),
                new IssueComment(3, "worker", "A plain comment."),
                new IssueComment(4, "alice", StatusComment.render(record, LIMIT, REVIEWS)));

        assertThat(StatusComment.findNewestStatusCommentId(comments, "worker")).contains(2L);
    }

    @Test
    void readsTheRecordOfMainInAStatusComment() {
        String json = "{\"issueNumber\":7,\"sessionId\":\"7c1f3b0e-1111-4222-8333-944455556666\","
                + "\"status\":\"IN_REVIEW\",\"phase\":\"REVIEW\",\"reviews\":{\"CORRECTNESS\":\"APPROVE\"},"
                + "\"fixLoops\":0,\"risk\":null,\"small\":false,\"reviewedTreeHash\":null,"
                + "\"reviewedPatchId\":null,\"builtTreeHash\":null,\"waitReason\":null,"
                + "\"pullRequestNumber\":null,\"statusCommentId\":null,\"notes\":[],"
                + "\"agentSessionStarted\":false,\"failedReviewRounds\":0,\"conflictedPaths\":[],"
                + "\"issueTextHash\":null,\"reviewedHeadCommit\":null,\"failedForwardChecks\":0,"
                + "\"failedForwardTree\":null,\"live\":null,\"afterConversation\":false}";
        IssueComment comment = new IssueComment(1, WORKER,
                "**Factory status:** In review\n\n<!-- factory-record\n" + json + "\n-->");

        IssueRecord read = StatusComment.findRecord(List.of(comment), WORKER).orElseThrow();

        assertThat(read.state()).isEqualTo("review");
        assertThat(read.stage()).isEqualTo("in-review");
        assertThat(read.reviews()).containsEntry("correctness", Verdict.APPROVE);
        assertThat(StatusComment.hasBrokenRecord(List.of(comment), WORKER)).isFalse();
    }

    @Test
    void readsTheStageOfARecordOfAnEarlierVersion() {
        IssueRecord record = RecordStates.move(RecordStates.queued(12), "review");
        String body = StatusComment.render(record, LIMIT, REVIEWS).replace("\"stage\":", "\"column\":");
        IssueComment comment = new IssueComment(1, WORKER, body);

        assertThat(body).contains("\"column\":\"in-review\"");
        assertThat(StatusComment.findRecord(List.of(comment), WORKER)).contains(record);
    }
}
