package com.metopsis.impl.command.argument;


import com.metopsis.api.command.argument.KeyValueArgument;

/**
 * Enumerates common video bitrates used with the -b:v option.
 */
public enum VideoBitRate implements KeyValueArgument {
    B_20M("20M"),
    B_15M("15M"),
    B_10M("10M"),
    B_5M("5M"),
    B_2_5M("2.5M"),
    B_1M("1M"),
    B_500K("500K"),
    B_250K("250K"),
    B_100K("100K");

    public static final String KEY = "-b:v";
    private final String value;

    VideoBitRate(String value) {
        this.value = value;
    }


    @Override
    public String getKey() {
        return KEY;
    }

    @Override
    public String getValue() {
        return value;
    }
}
