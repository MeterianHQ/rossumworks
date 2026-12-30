package com.meterian.factory.github;

/** The names of the request labels. The page, the worker, and the workflow use these names. */
public final class RequestLabels {

    public static final String FACTORY = "factory";
    public static final String ENTER = "factory:enter";
    public static final String APPROVE = "factory:approve";
    public static final String BLOCK = "factory:block";
    public static final String CONTINUE = "factory:continue";
    public static final String START_AGAIN = "factory:start-again";
    /** Marks the parent issue of a feature. It is not a request of a person to the worker. */
    public static final String FEATURE = "factory:feature";

    private RequestLabels() {
    }
}
