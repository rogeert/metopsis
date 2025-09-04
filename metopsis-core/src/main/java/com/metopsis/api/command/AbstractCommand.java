package com.metopsis.api.command;

import com.metopsis.api.job.progress.ProgressListener;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import lombok.Builder;
import lombok.NonNull;
import lombok.Singular;
import lombok.experimental.SuperBuilder;

/**
 * Base abstract implementation of the Command contract providing common behaviors
 * such as input management, lazy creation and caching of the underlying command instance,
 * and a default description. Subclasses should implement createCommand() and execute().
 *
 * @param <C> the type of the underlying command object
 * @param <R> the type of the result produced by this command
 */
@SuperBuilder(toBuilder = true)
public abstract class AbstractCommand<C, R> implements Command<R> {

    @Builder.Default
    private CommandDescription description =
            DefaultCommandDescription.builder()
                    .description("No custom description was provided.")
                    .build();

    @Singular("addProgressListener")
    protected final List<ProgressListener> progressListeners = new CopyOnWriteArrayList<>();

    protected C commandInstance;

    protected abstract C createCommand();

    @Override
    public CommandDescription getDescription() {
        return description;
    }

    @Override
    public void addListener(@NonNull ProgressListener progressListener) {
        this.progressListeners.add(progressListener);
    }

    // ✅ Custom builder implementation
    public abstract static class AbstractCommandBuilder<C, R, C2 extends AbstractCommand<C, R>, B extends AbstractCommandBuilder<C, R, C2, B>> {

        public C2 buildCommand() {
            C2 command = this.build();
            command.commandInstance = command.createCommand();
            return command;
        }
    }
}