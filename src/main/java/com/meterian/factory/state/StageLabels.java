package com.meterian.factory.state;

import com.meterian.factory.definition.StageNames;
import java.util.Map;

/** The GitHub label of each stage. The label is for display only: the record keeps the state. */
public final class StageLabels {

    private static final String LABEL_PREFIX = "factory:is:";
    /** The prefix of the labels of the earlier versions. The factory removes these labels. */
    private static final String OLD_LABEL_PREFIX = "factory:status:";
    private static final String OTHER_COLOR = "c5def5";
    private static final Map<String, String> COLORS = Map.of(
            "queued", "bfd4f2",
            "in-progress", "0e8a16",
            "in-review", "5319e7",
            "waits-for-you", "fbca04",
            "blocked", "d93f0b",
            "done", "6e7781");

    private StageLabels() {
    }

    public static String labelName(String stage) {
        return LABEL_PREFIX + stage;
    }

    /** Tells if the label name is the name of the label of any stage, also of an earlier version. */
    public static boolean isStageLabel(String label) {
        return label.startsWith(LABEL_PREFIX) || label.startsWith(OLD_LABEL_PREFIX);
    }

    public static String colorOf(String stage) {
        return COLORS.getOrDefault(stage, OTHER_COLOR);
    }

    public static String describe(String stage) {
        return "Factory stage: " + StageNames.displayName(stage) + ". The factory sets this label.";
    }
}
