package com.metopsis.cli.protocol;

/** Why the service didn't do something. The detail of the answer names what it was about. */
public enum Refusal {
    /** The service is ending. */
    STOPPING,
    /** Jobs haven't finished, and the request didn't allow stopping them. */
    JOBS_UNFINISHED,
    /** There is no such job in this run of the service. */
    UNKNOWN_JOB,
    /** FFmpeg can't read the input. The detail is what it said. */
    UNREADABLE_INPUT,
    /** The output is the input. */
    OUTPUT_IS_INPUT,
    /** The input is inside the folder to replace. */
    INPUT_INSIDE_OUTPUT,
    /** The output should be a folder, but is a file. */
    NOT_A_FOLDER,
    /** A job that hasn't finished reads or writes the output, or something in it. */
    OUTPUT_IN_USE,
    /** A job that hasn't finished writes the input, or the folder it is in. */
    INPUT_UNFINISHED,
    /** The output exists. */
    OUTPUT_EXISTS,
    /** The folder of the output doesn't exist. */
    NO_FOLDER,
    /** A path or an option can't be used. The detail says why. */
    INVALID,
    /** The input is an address that may lead to a file, such as {@code file://}. */
    UNKNOWN_ADDRESS,
    /** The job needs a graphics card, but none can encode now. The detail is what FFmpeg said. */
    NO_GRAPHICS_CARD,
    /** The graphics card takes no more encodes at the moment. */
    GRAPHICS_CARD_BUSY,
    /** FFmpeg was built without the encoders for the graphics card. */
    NO_CARD_IN_FFMPEG,
    /** The list of jobs can't be saved, so no new job is taken. */
    LIST_NOT_SAVED,
    /** Something unexpected happened. The log of the service says more. */
    INTERNAL;

    /** Whether the same job could be added for the processor. */
    public boolean isAboutGraphicsCard() {
        return this == NO_GRAPHICS_CARD || this == GRAPHICS_CARD_BUSY || this == NO_CARD_IN_FFMPEG;
    }
}
