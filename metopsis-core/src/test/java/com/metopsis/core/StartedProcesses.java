package com.metopsis.core;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** The processes started since this object was made. The test JVM can have others, such as its console on Windows. */
final class StartedProcesses {

    private final Set<ProcessHandle> before = ProcessHandle.current().descendants().collect(Collectors.toSet());

    List<ProcessHandle> now() {
        return ProcessHandle.current().descendants().filter(process -> !before.contains(process)).toList();
    }
}
