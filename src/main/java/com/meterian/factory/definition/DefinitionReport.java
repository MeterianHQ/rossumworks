package com.meterian.factory.definition;

import java.util.ArrayList;
import java.util.List;

/** The lines that tell the owner the definition of the worker: its source, and its current version. */
public final class DefinitionReport {

    private static final String NO_ISSUE_TEXT = "the worker takes no new issue";

    private DefinitionReport() {
    }

    /**
     * The lines of the report.
     *
     * @param choice      where the worker reads its definition
     * @param definitions the source of the versions, after its first refresh
     */
    public static List<String> describe(DefinitionChoice choice, DefinitionSource definitions) {
        List<String> lines = new ArrayList<>();
        lines.add("The definition:");
        lines.add("  source: " + choice.description());
        definitions.current().ifPresentOrElse(
                version -> addVersion(lines, version),
                () -> lines.add("  no version loads: " + definitions.warning().orElse(NO_ISSUE_TEXT)));
        return List.copyOf(lines);
    }

    private static void addVersion(List<String> lines, DefinitionVersion version) {
        lines.add("  version: " + version.identifier());
        lines.add("  build command: " + version.definition().build().command());
        lines.add("  target branch: " + version.definition().mergeTargetBranch());
    }
}
