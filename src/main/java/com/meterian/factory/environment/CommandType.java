package com.meterian.factory.environment;

/** The type of a command of an issue. It tells what the recovery does with the files of an interrupted command. */
public enum CommandType {

    CODING_SESSION,

    LIVE_CONVERSATION,

    BUILD,

    /** A review or the risk check. This session must not change the files. */
    CHECK_SESSION
}
