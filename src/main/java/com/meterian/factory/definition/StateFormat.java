package com.meterian.factory.definition;

import com.meterian.factory.state.ActionType;
import java.util.Optional;
import java.util.Set;

/** The part of a state that is different in each version of the format: how the YAML gives its stage. */
interface StateFormat {

    /** The keys of a state that only this version has. */
    Set<String> placeKeys();

    StatePlace readPlace(String stateName, DefinitionNode state, Optional<ActionType> action, String blockTarget)
            throws DefinitionException;

    /** Finds the format of a version number. Empty when the factory does not support the version. */
    static Optional<StateFormat> findByVersion(int version) {
        return switch (version) {
            case 1 -> Optional.of(new StateFormatVersion1());
            case 2 -> Optional.of(new StateFormatVersion2());
            default -> Optional.empty();
        };
    }
}
