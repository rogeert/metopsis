package com.metopsis.impl.command.ffprobe.hwaccels;

import com.github.kokorin.jaffree.ffmpeg.FFmpeg;
import com.metopsis.api.command.AbstractCommand;
import com.metopsis.impl.command.argument.VideoCodec;
import lombok.experimental.SuperBuilder;

import java.util.List;

@SuperBuilder
public class HwAccelsCommand extends AbstractCommand<FFmpeg, List<VideoCodec>> {

    @Override
    public FFmpeg createCommand() {
        return FFmpeg.atPath()
                .addArgument("-hwaccels")
                .setOutputListener(r ->{
                    System.out.println("r = " + r);
                });
    }

    @Override
    public List<VideoCodec> execute() {
        return List.of();
    }

}
