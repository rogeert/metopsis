package com.metopsis.impl.command.ffmpeg;

import com.metopsis.api.command.AbstractIOCommand;
import com.metopsis.api.io.info.stream.SubtitleStream;
import lombok.experimental.SuperBuilder;

import java.util.Set;

@SuperBuilder
public abstract class AbstractSubtitleCommand<C, R> extends AbstractIOCommand<C, R> {

    protected final Set<String> supportedCodecs;
    protected final SubtitleStream stream;

    public abstract static class AbstractSubtitleCommandBuilder
            <
            C, R,
            C2 extends AbstractSubtitleCommand<C, R>,
            B extends AbstractSubtitleCommandBuilder<C, R, C2, B>>
            extends AbstractIOCommand.AbstractIOCommandBuilder<C, R, C2, B> {

        public B stream(SubtitleStream stream) {
            if (this.supportedCodecs == null) {
                throw new IllegalStateException(
                        "supportedCodecs must be set before setting stream"
                );
            }

            if (!this.supportedCodecs.contains(stream.getCodecName().toLowerCase())) {
                throw new IllegalArgumentException(
                        String.format(
                                "Unsupported subtitle codec: %s. Supported codecs are: %s",
                                stream.getCodecName(),
                                this.supportedCodecs
                        )
                );
            }

            this.stream = stream;
            return self();
        }
    }
}