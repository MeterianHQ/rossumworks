package com.meterian.factory.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.prompt.Finding;
import com.meterian.factory.reviews.RecordedReview;
import com.meterian.factory.state.Verdict;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ReviewResultsPageTest {

    private static final Instant FIRST_ROUND = Instant.parse("2026-12-23T12:00:52Z");
    private static final Instant SECOND_ROUND = Instant.parse("2026-12-23T12:23:56Z");

    private final ReviewResultsPage page = new ReviewResultsPage("MeterianHQ/target", ZoneOffset.UTC);

    private static RecordedReview approval(Instant roundStart, String reviewName) {
        return new RecordedReview(roundStart, roundStart, reviewName, Verdict.APPROVE, "eb74eac0", List.of(),
                List.of());
    }

    @Test
    void showsTheVerdictTheFindingsAndTheReviewNotes() {
        RecordedReview review = new RecordedReview(FIRST_ROUND, FIRST_ROUND, "security", Verdict.REJECT, "eb74eac0",
                List.of(new Finding("Missing input check", "Line one.\nLine two.")),
                List.of(new Finding("No new dependency", "The change adds none.")));

        String html = page.render(12, List.of(review));

        assertThat(html).contains("<a href=\"https://github.com/MeterianHQ/target/issues/12\">#12</a>",
                "<span class=\"review negative\">security</span> Rejected",
                "<h4>Findings</h4><ul><li><strong>Missing input check</strong>"
                        + "<p class=\"review-detail\">Line one.\nLine two.</p></li></ul>",
                "<h4>Review notes</h4><ul><li><strong>No new dependency</strong>");
    }

    @Test
    void showsTheNewestRoundFirstAndKeepsTheOrderOfItsReviews() {
        String html = page.render(12, List.of(approval(FIRST_ROUND, "correctness"),
                approval(SECOND_ROUND, "correctness"), approval(SECOND_ROUND, "security")));

        assertThat(html).containsSubsequence("Round of 2026-12-23 12:23:56", ">correctness<", ">security<",
                "Round of 2026-12-23 12:00:52", ">correctness<");
    }

    @Test
    void onlyTheNewestResultOfAReviewHasTheAnchorOfTheCard() {
        String html = page.render(12, List.of(approval(FIRST_ROUND, "correctness"), approval(FIRST_ROUND, "security"),
                approval(SECOND_ROUND, "correctness")));

        assertThat(html).containsOnlyOnce("id=\"review-correctness\"").containsOnlyOnce("id=\"review-security\"");
        assertThat(html.indexOf("id=\"review-correctness\"")).isLessThan(html.indexOf("Round of 2026-12-23 12:00:52"));
        assertThat(ReviewResultsPage.addressOf(12, "correctness")).isEqualTo("/reviews/12#review-correctness");
    }

    @Test
    void showsOnlyTheNewestRounds() {
        List<RecordedReview> reviews = IntStream.rangeClosed(0, ReviewResultsPage.MAXIMUM_ROUNDS)
                .mapToObj(hour -> approval(FIRST_ROUND.plus(Duration.ofHours(hour)), "correctness"))
                .toList();

        String html = page.render(12, reviews);

        assertThat(html.split("Round of ", -1)).hasSize(ReviewResultsPage.MAXIMUM_ROUNDS + 1);
        assertThat(html).doesNotContain("Round of 2026-12-23 12:00:52");
    }

    @Test
    void escapesTheTextOfTheAgent() {
        RecordedReview review = new RecordedReview(FIRST_ROUND, FIRST_ROUND, "security", Verdict.REJECT, "eb74eac0",
                List.of(new Finding("<script>title</script>", "<img src=x>")),
                List.of(new Finding("<b>note</b>", "100% %s")));

        String html = page.render(12, List.of(review));

        assertThat(html).contains("&lt;script&gt;title", "&lt;img src=x&gt;", "&lt;b&gt;note", "100% %s")
                .doesNotContain("<script", "<img", "<b>");
    }

    @Test
    void tellsThatThereAreNoResults() {
        assertThat(page.render(12, List.of())).contains("No review results yet");
    }
}
