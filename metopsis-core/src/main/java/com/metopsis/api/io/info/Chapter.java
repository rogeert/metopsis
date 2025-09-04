package com.metopsis.api.io.info;

import lombok.Data;

@Data
public class Chapter {
    private int id;
    private double start; // in seconds
    private double end;   // in seconds
    private String title;
}