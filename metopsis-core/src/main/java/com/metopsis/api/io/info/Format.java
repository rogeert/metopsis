package com.metopsis.api.io.info;

import lombok.Data;

import java.nio.file.Path;

@Data
public class Format {
    private Path filename;
    private double duration; // in seconds
    private long size;       // in bytes
    private String formatName;
    private String formatLongName;
    private int bitRate;     // in bits per second
}