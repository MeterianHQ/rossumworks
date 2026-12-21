package com.meterian.factory.container;

import java.nio.file.Path;
import java.util.List;

/**
 * A container that Docker knows, with the values of its labels. It can run or not run.
 *
 * @param networks the names of its networks
 */
record ExistingContainer(String name, String workFolder, String settingsHash, boolean isRunning,
        List<String> networks) {

    /** Two factories of one repository on one machine give the same name, so the label tells the owner. */
    void verifyWorkFolder(Path expectedWorkFolder) {
        if (!workFolder.equals(expectedWorkFolder.toString())) {
            throw new DockerException("The container " + name + " belongs to the work folder " + workFolder + ".");
        }
    }
}
