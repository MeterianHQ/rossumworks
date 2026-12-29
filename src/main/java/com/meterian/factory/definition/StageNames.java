package com.meterian.factory.definition;

import java.util.regex.Pattern;

/** The rules of the stage names. */
public final class StageNames {

    /** The first stage, for new issues. No state can use it. */
    public static final String QUEUED = "queued";

    /** A GitHub label has 50 characters or less, and the label of a stage is factory:is: and the stage. */
    public static final int MAXIMUM_LENGTH = 39;

    private static final Pattern NAME = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");

    private StageNames() {
    }

    /** The name for a person, for example "Waits for you" for waits-for-you. */
    public static String displayName(String stage) {
        String words = stage.replace('-', ' ');
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    /** Refuses a name that breaks a rule. The key is the word of the YAML: stage, or column in version 1. */
    static void verify(String stateName, String key, String name) throws DefinitionException {
        String subject = "the state " + stateName + " has the " + key + " " + name;
        if (QUEUED.equals(name)) {
            throw DefinitionNode.createFailure(subject + ", which the factory keeps for new issues");
        }
        if (!isValid(name)) {
            throw DefinitionNode.createFailure(subject + "; a " + key
                    + " has only small letters, digits, and hyphens");
        }
        if (!fitsInALabel(name)) {
            throw DefinitionNode.createFailure(subject + "; a " + key + " has " + MAXIMUM_LENGTH
                    + " characters or less, because a GitHub label has 50 characters or less");
        }
    }

    public static boolean isValid(String stage) {
        return NAME.matcher(stage).matches();
    }

    public static boolean fitsInALabel(String stage) {
        return stage.length() <= MAXIMUM_LENGTH;
    }
}
