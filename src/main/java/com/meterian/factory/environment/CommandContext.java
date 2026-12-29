package com.meterian.factory.environment;

import java.util.Optional;

/**
 * The facts of the workflow that the environment needs before a command.
 *
 * @param targetBranch        the target branch of the issue, without the prefix origin/
 * @param reviewsApprovedTree the tree that a review compares with the change; empty for the full change
 */
public record CommandContext(CommandType type, String targetBranch, Optional<String> reviewsApprovedTree) {

    /** The context of a command that does not read the reviews approved tree. */
    public CommandContext(CommandType type, String targetBranch) {
        this(type, targetBranch, Optional.empty());
    }
}
