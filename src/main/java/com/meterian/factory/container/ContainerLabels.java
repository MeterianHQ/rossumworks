package com.meterian.factory.container;

/** The labels that the worker writes on its Docker objects. */
final class ContainerLabels {

    static final String WORK_FOLDER = "rossumworks.work-folder";
    static final String ISSUE = "rossumworks.issue";
    static final String SETTINGS_HASH = "rossumworks.settings-hash";

    private ContainerLabels() {
    }
}
