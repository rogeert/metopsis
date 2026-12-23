package com.metopsis.cli.protocol;

/** Who may still be writing the file of an interrupted job. */
public sealed interface Writer {

    /** Nobody. */
    record Nobody() implements Writer {}

    /** Perhaps an FFmpeg: the service ended before it had noted which process it is. */
    record Unknown() implements Writer {}

    /**
     * The FFmpeg of the job, which goes on without its service.
     *
     * @param id the ID of the process
     */
    record Process(long id) implements Writer {}
}
