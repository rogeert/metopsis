package com.metopsis.api.command;


import java.nio.file.Path;

public interface ICommand<R> extends Command<R> {

    Path getInputFile();
}
