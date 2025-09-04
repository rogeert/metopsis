package com.metopsis.examples.ffprobe;

import com.metopsis.impl.command.argument.VideoCodec;
import com.metopsis.impl.command.ffprobe.hwaccels.HwAccelsCommand;

import java.util.List;

public class HwaccelsExample {
    public static void main(String[] args) {

        HwAccelsCommand hwAccelsCommand = HwAccelsCommand.builder().build();

        List<VideoCodec> codecs = hwAccelsCommand.execute();

        System.out.println("Executing HwAccelsCommand to l...");
    }
}
