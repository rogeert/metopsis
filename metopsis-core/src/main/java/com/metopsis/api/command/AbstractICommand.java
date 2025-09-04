package com.metopsis.api.command;

import com.metopsis.api.io.info.MediaInfo;
import lombok.NonNull;
import lombok.experimental.SuperBuilder;

import java.nio.file.Path;

@SuperBuilder
public abstract class AbstractICommand<C, R> extends AbstractCommand<C, R> implements ICommand<R> {

    @NonNull
    protected Path inputFile;

    protected MediaInfo mediaInfo;

    @Override
    public @NonNull Path getInputFile() {
        return inputFile;
    }

}
