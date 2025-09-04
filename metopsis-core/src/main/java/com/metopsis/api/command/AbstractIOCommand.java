package com.metopsis.api.command;

import lombok.NonNull;
import lombok.experimental.SuperBuilder;

import java.nio.file.Path;

@SuperBuilder
public abstract class AbstractIOCommand<C, R> extends AbstractICommand<C, R> implements  IOCommand<R> {

    @NonNull
    protected Path output;


    @Override
    public @NonNull Path getOutput() {
        return output;
    }

    protected abstract Path resolveOutputPath();
}
