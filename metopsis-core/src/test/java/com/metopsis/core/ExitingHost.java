package com.metopsis.core;

import com.metopsis.core.FakeTool.Behaviour;

/** A host application that exits while a process is running, and tries to start another one on its way out. */
final class ExitingHost {

    static final String REFUSED = "refused";

    private ExitingHost() {}

    public static void main(String[] args) throws InterruptedException {
        RecordingOutput output = new RecordingOutput();
        SupervisedProcess process =
                SupervisedProcess.start(FakeTool.command(Behaviour.valueOf(args[0])), output);
        output.awaitReady();
        System.out.println(process.pid());
        output.lines().stream().filter(line -> !line.equals(FakeTool.READY)).forEach(System.out::println);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                SupervisedProcess.start(FakeTool.command(Behaviour.IGNORE_Q), new RecordingOutput());
            } catch (IllegalStateException e) {
                System.out.println(REFUSED);
            }
        }));
        if (args.length == 1) {
            System.exit(0);
        }
        // Otherwise main just returns, and the running process must not keep this JVM alive.
    }
}
