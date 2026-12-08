package com.meterian.factory.definition;

import java.nio.file.Path;
import java.util.Optional;

/**
 * Where the worker reads its definition.
 *
 * @param folder      the definition folder, or empty for .factory of the default branch
 * @param description the source of the definition, for the printed configuration
 */
public record DefinitionChoice(Optional<Path> folder, String description) {

    public static DefinitionChoice ofDefaultBranch() {
        return new DefinitionChoice(Optional.empty(), ".factory of the default branch");
    }

    public static DefinitionChoice ofFolder(Path folder) {
        return new DefinitionChoice(Optional.of(folder), "definition folder " + folder);
    }
}
