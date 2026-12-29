package com.meterian.factory.setup;

import com.meterian.factory.git.CommitIdentity;
import com.meterian.factory.usage.DollarAmount;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

/** The summary that the owner reads before the confirmation. */
final class SetupSummary {

    private SetupSummary() {
    }

    /** The summary when the command writes worker.yaml and opens the PR factory/setup. */
    static String describe(WorkerSettings settings, RepositoryBuild build, Map<String, String> files,
                           String defaultBranch) {
        StringBuilder text = new StringBuilder(describe(settings));
        text.append("Build command: ").append(build.command()).append('\n');
        text.append("The PR from factory/setup to ").append(defaultBranch).append(" adds these files:\n");
        files.keySet().forEach(path -> text.append("  ").append(path).append('\n'));
        return text.toString();
    }

    /** The summary when the command writes worker.yaml and the definition folder. */
    static String describe(WorkerSettings settings, RepositoryBuild build, Path definitionFolder,
                           Map<String, String> files) {
        StringBuilder text = new StringBuilder(describe(settings));
        text.append("Build command: ").append(build.command()).append('\n');
        text.append("The command writes these files in the definition folder ").append(definitionFolder)
                .append(":\n");
        files.keySet().forEach(path -> text.append("  ").append(path).append('\n'));
        return text.toString();
    }

    /** The summary of worker.yaml only. */
    static String describe(WorkerSettings settings) {
        return "The command writes the file " + settings.configurationFile() + ":\n"
                + "Repository: " + settings.repository().fullName() + '\n'
                + "Work folder: " + settings.workDirectory() + '\n'
                + "Web page: " + describeWebPage(settings.web()) + '\n'
                + "Terminal command: " + settings.terminalCommand().map(command -> String.join(" ", command))
                        .orElse("none") + '\n'
                + "JAVA_HOME: " + settings.javaHome().orElse("not set") + '\n'
                + "Provider: " + describeProvider(settings.provider()) + '\n'
                + "Commits: " + settings.commitIdentity().orElse(CommitIdentity.FACTORY).describe() + '\n';
    }

    private static String describeProvider(ProviderChoice provider) {
        return provider.name().configurationValue() + provider.dailyBudgetUsd()
                .map(budget -> ", daily budget " + DollarAmount.format(budget)).orElse("");
    }

    private static String describeWebPage(Optional<WebPage> web) {
        return web.map(page -> page.address() + ":" + page.port() + describePassword(page)).orElse("none");
    }

    private static String describePassword(WebPage page) {
        return page.passwordHash().isPresent() ? ", with a password" : ", without a password";
    }
}
