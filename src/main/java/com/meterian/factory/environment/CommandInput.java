package com.meterian.factory.environment;

/** The standard input of a command. */
public enum CommandInput {

    /** The worker writes the input, for example a prompt. */
    FROM_WORKER,

    /** The command reads the end of the input at once. */
    NONE
}
