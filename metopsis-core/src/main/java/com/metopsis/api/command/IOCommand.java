package com.metopsis.api.command;

import java.nio.file.Path;

public interface IOCommand<R> extends ICommand<R> {

    Path getOutput();

}
