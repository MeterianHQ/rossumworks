package com.meterian.factory.container;

import com.meterian.factory.environment.ContinueRequestWatcher;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Looks for new continue requests in the containers every 2 seconds. The host cannot watch a folder in a container. */
final class ContainerContinueWatcher implements ContinueRequestWatcher {

    private static final System.Logger LOGGER = System.getLogger(ContainerContinueWatcher.class.getName());
    private static final long INTERVAL_SECONDS = 2;

    private final ContainerLiveFolder liveFolder;
    private final Runnable listener;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("container-continue-watcher").factory());

    ContainerContinueWatcher(ContainerLiveFolder liveFolder, Runnable listener) {
        this.liveFolder = liveFolder;
        this.listener = listener;
    }

    @Override
    public void start() {
        executor.scheduleWithFixedDelay(this::checkOnce, 0, INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }

    /** An exception would end the watch, so this catches each one. */
    private void checkOnce() {
        try {
            if (liveFolder.moveContinueRequestsToTheHost()) {
                listener.run();
            }
        } catch (RuntimeException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "The check of the continue requests failed.", exception);
        }
    }
}
