package com.metopsis.examples.ffmpeg.hls.audio;

import com.metopsis.api.command.AbstractIOCommand;
import lombok.experimental.SuperBuilder;
import lombok.extern.slf4j.Slf4j;

import java.nio.file.Path;

@Slf4j
public class HlsAudio {

    public static void main(String[] args) {

        AudioTestCommand command = AudioTestCommand.builder().build();
        log.info("Command created: {}", command.createCommand());
    }



}

@SuperBuilder
class AudioTestCommand extends AbstractIOCommand<String, String>{
    @Override
    protected Path resolveOutputPath() {
        return null;
    }

    @Override
    protected String createCommand() {
        return "Ciap";
    }

    @Override
    public String execute() {
        return "";
    }
}
