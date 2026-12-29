package com.meterian.factory.github;

import java.util.Optional;
import java.util.Set;

/** An issue of GitHub. The parent number names a parent in the same repository only. */
public record Issue(int number, String title, String body, Set<String> labels, Set<String> assignees,
                    Optional<Integer> parentNumber) {

    public Issue {
        assignees = Set.copyOf(assignees);
    }

    public Issue(int number, String title, String body, Set<String> labels, Set<String> assignees) {
        this(number, title, body, labels, assignees, Optional.empty());
    }

    public Issue(int number, String title, String body, Set<String> labels) {
        this(number, title, body, labels, Set.of());
    }
}
