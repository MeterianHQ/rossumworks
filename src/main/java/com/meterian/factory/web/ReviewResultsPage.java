package com.meterian.factory.web;

import com.meterian.factory.prompt.Finding;
import com.meterian.factory.reviews.RecordedReview;
import com.meterian.factory.state.Verdict;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The HTML of the page with the review results of one issue, the newest round first. It needs no script. */
public final class ReviewResultsPage {

    static final int MAXIMUM_ROUNDS = 10;

    private final String repositoryFullName;
    private final DateTimeFormatter timeFormat;

    public ReviewResultsPage(String repositoryFullName, ZoneId zone) {
        this.repositoryFullName = repositoryFullName;
        this.timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone);
    }

    /** The address of the newest result of one review. */
    public static String addressOf(int issueNumber, String reviewName) {
        return "/reviews/" + issueNumber + "#" + anchorOf(reviewName);
    }

    /** @param reviews the results in the order of their ends */
    String render(int issueNumber, List<RecordedReview> reviews) {
        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="color-scheme" content="dark">
                <title>Reviews of #%1$d</title>
                <link rel="stylesheet" href="/page.css">
                </head>
                <body>
                <main class="review-results">
                <p><a href="/">Back to the board</a></p>
                <h1>Reviews of <a href="https://github.com/%2$s/issues/%1$d">#%1$d</a></h1>
                %3$s
                </main>
                </body>
                </html>
                """.formatted(issueNumber, Html.escape(repositoryFullName), renderRounds(reviews));
    }

    private String renderRounds(List<RecordedReview> reviews) {
        if (reviews.isEmpty()) {
            return "<p class=\"empty\">No review results yet</p>";
        }
        StringBuilder html = new StringBuilder();
        Set<String> namesWithAnchor = new HashSet<>();
        findNewestRounds(reviews).forEach((roundStart, round) -> {
            html.append("<section><h2>Round of ").append(timeFormat.format(roundStart)).append("</h2>");
            round.forEach(review -> appendReview(html, review, namesWithAnchor.add(review.reviewName())));
            html.append("</section>");
        });
        return html.toString();
    }

    /** The newest round is first, and the reviews of a round keep their order. */
    private static Map<Instant, List<RecordedReview>> findNewestRounds(List<RecordedReview> reviews) {
        Map<Instant, List<RecordedReview>> newestRounds = new LinkedHashMap<>();
        reviews.stream().map(RecordedReview::roundStart).distinct().toList().reversed().stream()
                .limit(MAXIMUM_ROUNDS)
                .forEach(roundStart -> newestRounds.put(roundStart, new ArrayList<>()));
        reviews.stream().filter(review -> newestRounds.containsKey(review.roundStart()))
                .forEach(review -> newestRounds.get(review.roundStart()).add(review));
        return newestRounds;
    }

    /** Only the newest result of a review has the anchor, so the link of the card goes to it. */
    private static void appendReview(StringBuilder html, RecordedReview review, boolean hasAnchor) {
        boolean approves = review.verdict() == Verdict.APPROVE;
        html.append("<article class=\"review-result\"");
        if (hasAnchor) {
            html.append(" id=\"").append(Html.escape(anchorOf(review.reviewName()))).append('"');
        }
        html.append("><h3><span class=\"review ").append(approves ? "positive" : "negative").append("\">")
                .append(Html.escape(review.reviewName())).append("</span> ")
                .append(approves ? "Approved" : "Rejected").append("</h3>");
        appendFindings(html, "Findings", review.findings());
        appendFindings(html, "Review notes", review.notes());
        html.append("</article>");
    }

    private static void appendFindings(StringBuilder html, String heading, List<Finding> findings) {
        if (findings.isEmpty()) {
            return;
        }
        html.append("<h4>").append(heading).append("</h4><ul>");
        findings.forEach(finding -> html.append("<li><strong>").append(Html.escape(finding.title()))
                .append("</strong><p class=\"review-detail\">").append(Html.escape(finding.detail()))
                .append("</p></li>"));
        html.append("</ul>");
    }

    private static String anchorOf(String reviewName) {
        return "review-" + reviewName;
    }
}
