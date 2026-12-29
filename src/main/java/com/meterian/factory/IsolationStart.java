package com.meterian.factory;

import com.meterian.factory.Main.StartupException;
import com.meterian.factory.configuration.FactoryConfiguration;
import com.meterian.factory.configuration.IsolationMode;
import com.meterian.factory.configuration.ProviderName;
import com.meterian.factory.container.ContainerEnvironment;
import com.meterian.factory.container.DockerException;
import com.meterian.factory.container.UsageSessionContainer;
import com.meterian.factory.git.GitException;
import com.meterian.factory.git.WorktreeAttributes;
import com.meterian.factory.provider.Provider;
import com.meterian.factory.usage.UsageProbe;
import com.meterian.factory.usage.UsageTracker;
import com.meterian.factory.workflow.WorktreeModes;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** The steps of the worker start that depend on the isolation mode. A step that fails stops the start. */
final class IsolationStart {

    private static final String API_KEY_VARIABLE = "ANTHROPIC_API_KEY";
    private static final System.Logger LOGGER = System.getLogger(IsolationStart.class.getName());

    private IsolationStart() {
    }

    /**
     * A worktree keeps the isolation mode of its creation: a session of the other mode does not find the files
     * of the agent at the same place.
     */
    static void verifyWorktreesOfTheMode(FactoryConfiguration configuration) throws StartupException {
        IsolationMode mode = configuration.isolationMode();
        List<Integer> issues;
        try {
            issues = WorktreeModes.findIssuesOfOtherMode(configuration.workDirectory(), mode);
        } catch (UncheckedIOException exception) {
            throw new StartupException("The factory cannot read the isolation mode of the worktrees: "
                    + exception.getMessage());
        }
        if (issues.isEmpty()) {
            return;
        }
        String numbers = issues.stream().map(number -> "#" + number).collect(Collectors.joining(", "));
        throw new StartupException("The worktrees of the issues " + numbers + " use another isolation mode than "
                + mode.configurationValue() + ". Finish these issues with the other isolation mode, or remove their"
                + " worktrees with git worktree remove. Then start the worker again.");
    }

    /**
     * In the isolation mode container, git expands no file of the agent: the limit on the size stays true. In the mode
     * same-user, a failure only gives a warning, so that the start of this mode does not change.
     */
    static void prepareWorktreeAttributes(FactoryConfiguration configuration) throws StartupException {
        WorktreeAttributes attributes = new WorktreeAttributes(configuration.cloneDirectory());
        try {
            if (configuration.isolationMode() == IsolationMode.CONTAINER) {
                attributes.turnOff();
            } else {
                attributes.restore();
            }
        } catch (GitException | UncheckedIOException exception) {
            String message = "The factory cannot write the git attributes of the clone "
                    + configuration.cloneDirectory() + ": " + exception.getMessage();
            if (configuration.isolationMode() == IsolationMode.CONTAINER) {
                throw new StartupException(message);
            }
            LOGGER.log(System.Logger.Level.WARNING, message);
        }
    }

    /**
     * Makes the checks of the containers, starts the proxy, and gives the credential to the volume of claude.
     * With the subscription, the start stops only when claude has no login. A usage session that fails for another
     * reason, for example at the usage limit, gives a warning, as in the mode same-user.
     */
    static void startContainers(ContainerEnvironment environment, FactoryConfiguration configuration,
            Provider provider, Map<String, String> variables, UsageTracker usage) throws StartupException {
        try {
            UsageSessionContainer usageSession = environment.start(configuration.claude().command());
            if (provider.name() == ProviderName.ANTHROPIC_API_KEY) {
                environment.writeApiKeyFiles(variables.get(API_KEY_VARIABLE).strip());
                return;
            }
            environment.deleteApiKeyFiles();
            verifyLogin(usageSession, configuration);
            usage.record(new UsageProbe(usageSession, Clock.systemUTC(), UsageProbe.DEFAULT_TIMEOUT)
                    .readUsageWindows());
        } catch (DockerException exception) {
            throw new StartupException(exception.getMessage());
        }
    }

    private static void verifyLogin(UsageSessionContainer usageSession, FactoryConfiguration configuration)
            throws StartupException {
        Optional<String> missingLogin = usageSession.findMissingLogin();
        if (missingLogin.isPresent()) {
            String image = configuration.containerSettings().orElseThrow().image();
            throw new StartupException("claude in the image " + image + " has no login in the volume of claude."
                    + " claude auth status gives: " + missingLogin.get() + " Log in to claude with this command,"
                    + " and start the worker again: " + usageSession.describeLoginCommand(image));
        }
    }
}
