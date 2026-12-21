package com.meterian.factory.container;

/** A container that Docker knows, with the values of its labels. It can run or not run. */
record ExistingContainer(String name, String workFolder, String settingsHash) {
}
