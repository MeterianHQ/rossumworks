package com.meterian.factory.workflow;

import com.meterian.factory.github.IssueComment;
import java.util.List;

/**
 * The owner comments for one coding session, the oldest first.
 *
 * @param given  the comments that the prompt gives to the agent
 * @param unread the comments of these that the agent session did not read before
 */
record SessionComments(List<IssueComment> given, List<IssueComment> unread) {
}
