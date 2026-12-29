package com.meterian.factory.container;

import com.meterian.factory.configuration.RepositoryName;
import com.meterian.factory.environment.CommandContext;
import com.meterian.factory.environment.CommandType;
import com.meterian.factory.environment.IssueCommand;
import com.meterian.factory.environment.IssueEnvironment;
import com.meterian.factory.environment.LiveConversations;
import com.meterian.factory.environment.LiveFolder;
import com.meterian.factory.environment.ResultFiles;
import com.meterian.factory.environment.SessionFiles;
import com.meterian.factory.git.Git;
import com.meterian.factory.git.ProcessGit;
import com.meterian.factory.workflow.WorkspaceLayout;
import java.nio.file.Path;
import java.util.List;
import java.util.function.IntPredicate;

/** Runs the sessions, the builds, and the live conversation of each issue in the container of the issue. */
public final class ContainerEnvironment implements IssueEnvironment {

    /** The settings file of {@link #writeApiKeyFiles}, with its path in each container. */
    public static final Path API_KEY_SETTINGS_FILE = ClaudeVolume.API_KEY_SETTINGS_FILE;

    private static final System.Logger LOGGER = System.getLogger(ContainerEnvironment.class.getName());

    private final IssueContainers containers;
    private final IssueTransfers transfers;
    private final ContainerProcesses processes;
    private final ClaudeVolume claudeVolume;
    private final SessionFiles sessionFiles;
    private final ContainerLiveConversations liveConversations;
    private final LiveFolder liveFolder;
    private final ContainerSettings settings;
    private final ContainerStart start;
    private final Git worktreeGit = ProcessGit.createWithoutSymbolicLinks();

    /**
     * @param clone                   the repository of the worktrees
     * @param hasOpenLiveConversation tells if the issue with this number has an open live conversation
     */
    public ContainerEnvironment(DockerCommand docker, RepositoryName repository, Path workFolder, Path clone,
            ContainerSettings settings, IntPredicate hasOpenLiveConversation) {
        this(docker, repository, workFolder, clone, settings, hasOpenLiveConversation, HostInterfaces.ofThisMachine(),
                System.getProperty("os.name"));
    }

    /**
     * Uses other network interfaces or another system, for the tests of the checks at start.
     *
     * @param systemName the name of the system, as the property os.name gives it
     */
    ContainerEnvironment(DockerCommand docker, RepositoryName repository, Path workFolder, Path clone,
            ContainerSettings settings, IntPredicate hasOpenLiveConversation, HostInterfaces hostInterfaces,
            String systemName) {
        Path absoluteWorkFolder = workFolder.toAbsolutePath().normalize();
        ContainerNames names = new ContainerNames(repository);
        this.settings = settings;
        this.containers = new IssueContainers(docker, repository, workFolder, settings);
        this.transfers = new IssueTransfers(containers, workFolder, clone, hasOpenLiveConversation);
        this.processes = new ContainerProcesses(docker);
        this.claudeVolume = new ClaudeVolume(docker, names, settings.image());
        this.start = new ContainerStart(docker, containers, names, absoluteWorkFolder, settings, hostInterfaces,
                systemName);
        this.sessionFiles = new ContainerSessionFiles(containers, claudeVolume);
        this.liveConversations = new ContainerLiveConversations(docker, containers);
        this.liveFolder = new ContainerLiveFolder(docker, containers, transfers, workFolder);
    }

    @Override
    public void recover(Path worktree) {
        transfers.recover(worktree);
    }

    @Override
    public void prepare(Path worktree, CommandContext context) {
        transfers.prepare(worktree, context);
    }

    @Override
    public ProcessBuilder createProcess(IssueCommand command) {
        return processes.create(nameContainer(command.worktree()), command);
    }

    /** The restart ends each process, also one that left the process group of the command. */
    @Override
    public void stop(Path worktree, Process process) {
        int issueNumber = WorkspaceLayout.issueNumberOf(worktree);
        processes.requestEnd(nameContainer(worktree), process);
        noteTheMemoryLimit(issueNumber);
        containers.endProcesses(issueNumber);
    }

    /** The restart deletes this information, so the check comes first. A failure of the check does not stop it. */
    private void noteTheMemoryLimit(int issueNumber) {
        try {
            if (containers.hasReachedTheMemoryLimit(issueNumber)) {
                transfers.addNote(issueNumber, describeMemoryLimit());
            }
        } catch (DockerException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The worker cannot check the memory limit of the issue {0}: {1}",
                    String.valueOf(issueNumber), exception.getMessage());
        }
    }

    private String describeMemoryLimit() {
        return "The container of the issue reached its memory limit of " + settings.memory()
                + ", and the system ended a process in it. You can increase isolation.memory in worker.yaml.";
    }

    @Override
    public void collect(Path worktree, CommandType type) {
        int issueNumber = WorkspaceLayout.issueNumberOf(worktree);
        if (type == CommandType.LIVE_CONVERSATION && transfers.hasFilesToCollect(issueNumber, type)) {
            endTheLiveConversation(issueNumber);
        }
        transfers.collect(worktree, type);
    }

    /** The close of tmux leaves processes of the agent, and they must not change the files during the transfer. */
    private void endTheLiveConversation(int issueNumber) {
        liveConversations.waitForTheEnd(issueNumber);
        noteTheMemoryLimit(issueNumber);
        containers.endProcesses(issueNumber);
    }

    @Override
    public List<String> takeNotes(Path worktree) {
        return transfers.takeNotes(worktree);
    }

    @Override
    public void remove(Path worktree) {
        transfers.remove(worktree);
    }

    /** A symbolic link of the agent must not become a link on the host. */
    @Override
    public Git worktreeGit() {
        return worktreeGit;
    }

    /** The image sets the variables of its tools. A path of the machine, for example JAVA_HOME, is wrong there. */
    @Override
    public boolean usesBuildVariablesOfTheMachine() {
        return false;
    }

    @Override
    public ResultFiles resultFiles() {
        return transfers.resultFiles();
    }

    @Override
    public SessionFiles sessionFiles() {
        return sessionFiles;
    }

    @Override
    public LiveConversations liveConversations() {
        return liveConversations;
    }

    @Override
    public LiveFolder liveFolder() {
        return liveFolder;
    }

    /** Starts the proxy with the current allowed hosts, for the start of the worker. */
    public void startProxy() {
        containers.startProxy();
    }

    /**
     * Makes the checks at the start of the worker: the system, Docker, the gateway mode isolated, the image, and the
     * read-only mounts. Then it starts the proxy, and removes the containers without a worktree.
     *
     * @param claudeCommand claude.command of worker.yaml: the sessions in the containers run this command
     * @return the container of the usage session, with the login command of claude
     * @throws DockerException with a message for the owner
     */
    public UsageSessionContainer start(String claudeCommand) {
        return start.run(claudeCommand);
    }

    /**
     * Gives the API key to the sessions of all the containers.
     *
     * @return the settings file for the provider, with its path in the containers
     */
    public Path writeApiKeyFiles(String apiKey) {
        return claudeVolume.writeApiKeyFiles(apiKey);
    }

    /** With a subscription, no key of an earlier start stays in the volume. */
    public void deleteApiKeyFiles() {
        claudeVolume.deleteApiKeyFiles();
    }

    private String nameContainer(Path worktree) {
        return containers.nameContainer(WorkspaceLayout.issueNumberOf(worktree));
    }
}
