package com.metopsis.core;

import com.metopsis.core.FakeTool.Behaviour;

/** Passes its arguments on to a {@link FakeTool} and prints what arrives there. */
final class ArgumentEcho {

    static final String REJECTED = "rejected";

    private ArgumentEcho() {}

    public static void main(String[] args) throws InterruptedException {
        for (String argument : ArgumentPassingTest.DIFFICULT) {
            RecordingOutput output = new RecordingOutput();
            try {
                SupervisedProcess.start(FakeTool.command(Behaviour.ECHO, argument, "next"), output).await();
                System.out.println(String.join("|", output.lines()));
            } catch (IllegalArgumentException e) {
                System.out.println(REJECTED);
            }
        }
    }
}
