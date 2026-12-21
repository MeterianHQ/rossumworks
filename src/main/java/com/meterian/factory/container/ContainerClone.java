package com.meterian.factory.container;

import com.meterian.factory.git.WorktreeTransfer;
import com.meterian.factory.workflow.ScratchFolder;
import com.meterian.factory.workflow.WorkspaceLayout;
import java.nio.file.Path;

/** The clone of the agent in the container of an issue. */
final class ContainerClone {

    /** The folder of the clones. The creation of the container makes it. */
    static final String WORKSPACE = "/workspace";
    private static final String SNAPSHOT_REFERENCE = "refs/factory/snapshot";

    /** The hooks and the file monitor of the agent must not change a transfer. */
    private static final String SAFE_GIT = """
            set -eu
            git() {
              command git -c core.hooksPath=/dev/null -c core.fsmonitor=false \\
                -c user.name=rossumworks -c user.email=rossumworks@users.noreply.github.com "$@"
            }
            """;

    private static final String READ_SNAPSHOT_COMMIT = SAFE_GIT + """
            if [ -d "$1/.git" ]; then
              cd "$1"
              git rev-parse --quiet --verify "$2" || true
            fi
            """;

    /**
     * Parameters: the clone, the reference in the bundle, the reference in the clone, the snapshot, the branch, the
     * commit of HEAD, the target branch, the commit of the target branch, and the pattern of the scratch folder.
     */
    private static final String RECEIVE = SAFE_GIT + """
            bundle=$(mktemp)
            trap 'rm -f "$bundle"' EXIT
            cat > "$bundle"
            [ -d "$1/.git" ] || git init --quiet "$1"
            cd "$1"
            # A stop of the container can leave a lock file or an open operation of the agent.
            find .git -name '*.lock' -type f -exec rm -f {} +
            rm -rf .git/rebase-merge .git/rebase-apply .git/sequencer
            rm -f .git/MERGE_HEAD .git/MERGE_MODE .git/MERGE_MSG .git/CHERRY_PICK_HEAD .git/REVERT_HEAD
            mkdir -p .git/info
            grep -qxF "$9" .git/info/exclude 2> /dev/null || echo "$9" >> .git/info/exclude
            git fetch --quiet --no-tags "$bundle" "+$2:$3"
            git update-ref "refs/heads/$5" "$6"
            git symbolic-ref HEAD "refs/heads/$5"
            git update-ref "refs/remotes/origin/$7" "$8"
            git read-tree -u --reset "$4"
            git clean -ffdq
            """;

    /** Parameters: the clone, the snapshot of the last transfer, and the reference in the bundle. */
    private static final String SEND = SAFE_GIT + """
            cd "$1"
            folder=$(mktemp -d)
            trap 'rm -rf "$folder"' EXIT
            index=$(git rev-parse --git-path index)
            # Git compares the time of the index with the time of each file, so the copy keeps the time.
            if [ -f "$index" ]; then cp -p "$index" "$folder/index"; fi
            export GIT_INDEX_FILE="$folder/index"
            git add -A
            tree=$(git write-tree)
            commit=$(git commit-tree "$tree" -p "$2" -m Result)
            git update-ref "$3" "$commit"
            git bundle create --quiet - "$3" "^$2"
            """;

    private final ContainerShell shell;
    private final int issueNumber;

    ContainerClone(ContainerShell shell, int issueNumber) {
        this.shell = shell;
        this.issueNumber = issueNumber;
    }

    /** Each clone has its own path, because claude names the folder of its sessions after this path. */
    static String locate(int issueNumber) {
        return WORKSPACE + "/issue-" + issueNumber;
    }

    /** False for a container without a clone, for example a new container. */
    boolean hasSnapshot(String commit) {
        return shell.run(READ_SNAPSHOT_COMMIT, locate(issueNumber), SNAPSHOT_REFERENCE).equals(commit);
    }

    /** Sets HEAD, the target branch, and the files as on the host. The files that git ignores stay. */
    void receive(Path bundle, WorktreeTransfer.Snapshot snapshot, String targetBranch) {
        shell.runWithInput(bundle, RECEIVE, locate(issueNumber),
                WorktreeTransfer.nameSnapshotReference(issueNumber), SNAPSHOT_REFERENCE, snapshot.commit(),
                WorkspaceLayout.branch(issueNumber), snapshot.headCommit(), targetBranch, snapshot.targetCommit(),
                ScratchFolder.NAME + "/");
    }

    /**
     * Writes a bundle with all the files of the clone that git does not ignore.
     *
     * @param snapshotCommit the snapshot of the last transfer, so that the bundle has only the newer files
     * @return false when the bundle is larger than the maximum; the file is then not complete
     */
    boolean send(Path bundle, String snapshotCommit, long maximumBytes) {
        return shell.writeOutput(bundle, maximumBytes, SEND, locate(issueNumber), snapshotCommit,
                WorktreeTransfer.RESULT_REFERENCE);
    }
}
