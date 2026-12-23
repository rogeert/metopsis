package com.metopsis.cli.client;

import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.Home;
import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.ServiceExit;

/** Says in words what went wrong and what to do. */
final class Explanations {

    private Explanations() {}

    static String of(Answer.Refused refused) {
        String detail = refused.detail();
        String name = Locations.nameOf(detail);
        return switch (refused.reason()) {
            case STOPPING -> "The service is ending. Wait a moment and try again.";
            case JOBS_UNFINISHED -> "The service can't stop: "
                    + (detail.equals("1") ? "1 job hasn't" : detail + " jobs haven't") + " finished.";
            case UNKNOWN_JOB -> "There is no job " + detail + " in the list.";
            case UNREADABLE_INPUT -> "FFmpeg can't read it" + (detail.isBlank() ? "." : ": " + detail);
            case OUTPUT_IS_INPUT -> name + " is the input itself. Choose another name.";
            case INPUT_INSIDE_OUTPUT -> "The input is inside " + name + ". Choose another folder.";
            case NOT_A_FOLDER -> name + " is a file, but streaming needs a folder. Choose another name.";
            case OUTPUT_IN_USE -> "A job is still using " + name + ". Choose another name.";
            case INPUT_UNFINISHED -> "A job is still writing " + name + ". Wait until it is done.";
            case OUTPUT_EXISTS -> name + " exists already.";
            case NO_FOLDER -> "This folder doesn't exist: " + detail;
            case INVALID -> "This can't be used: " + detail;
            case UNKNOWN_ADDRESS -> "This kind of address can't be used. Name a file by its path.";
            case NO_GRAPHICS_CARD -> "No NVIDIA card can encode this now.";
            case GRAPHICS_CARD_BUSY -> "The graphics card is busy. Try again later.";
            case NO_CARD_IN_FFMPEG -> "This FFmpeg can't use graphics cards.";
            case LIST_NOT_SAVED -> "The list of jobs can't be saved, so no new job is added. The disk may be full.";
            case INTERNAL -> "Something unexpected happened. The log of the service says more.";
        };
    }

    static ServiceException notStarted(ServiceExit exit, Home home) {
        return switch (exit) {
            case NO_FFMPEG -> new ServiceException(
                    Problem.NO_FFMPEG,
                    "FFmpeg 6.1 or later was not found. Install it and open a new terminal, or name its folder in the"
                            + " environment variable METOPSIS_FFMPEG_HOME.");
            case TOO_MANY_RIGHTS -> new ServiceException(
                    Problem.TOO_MANY_RIGHTS,
                    "Metopsis doesn't run with administrator rights, because every program could then use them. Open"
                            + " an ordinary terminal.");
            case UNSAFE_FOLDER -> unsafeFolder(home);
            case NO_ACCESS -> noAccess(home);
            case NO_SOCKET -> new ServiceException(
                    Problem.NOT_STARTED,
                    "Metopsis can't open its connection in " + home.folder() + ". The path may be too long, or on a"
                            + " network drive. Name a short folder on this computer in " + Home.VARIABLE + ".");
            case NEWER_LIST -> new ServiceException(
                    Problem.NOT_STARTED,
                    "The saved list of jobs is from a newer version of Metopsis: " + home.jobs() + ". Use that version,"
                            + " or move the file away to start with an empty list.");
            case UNREADABLE_LIST -> new ServiceException(
                    Problem.NOT_STARTED,
                    "The saved list of jobs can't be read: " + home.jobs() + ". Another program may have it open. Try"
                            + " again, or move the file away to start with an empty list.");
            case ENDED, FAILED, ALREADY_RUNNING -> new ServiceException(
                    Problem.NOT_STARTED, "The service didn't start. Its log may say why: " + home.log());
        };
    }

    static ServiceException unsafeFolder(Home home) {
        return new ServiceException(
                Problem.UNSAFE_FOLDER,
                "Others can enter " + home.folder() + ", and could use your files through it. Move that folder away,"
                        + " so that Metopsis makes a new one, or name another one in " + Home.VARIABLE + ".");
    }

    static ServiceException noAccess(Home home) {
        return new ServiceException(
                Problem.NO_ACCESS,
                home.folder() + " can't be written. Give yourself access to it, or name another folder in "
                        + Home.VARIABLE + ".");
    }
}
