package com.metopsis.core;

/**
 * The FFmpeg flags that Metopsis writes, reads or rejects. For an output, the order here is the order of the arguments.
 */
enum Flag {
    HIDE_BANNER("-hide_banner"),
    NO_STATS("-nostats"),
    STATS("-stats"),
    LOG_LEVEL("-loglevel"),
    LOG_LEVEL_SHORT("-v"),
    PROGRESS("-progress"),
    REPLACE_OUTPUT("-y"),
    KEEP_OUTPUT("-n"),
    STOP_ON("-abort_on"),
    VAAPI_CARD("-vaapi_device"),
    READ_STDIN("-stdin"),
    IGNORE_STDIN("-nostdin"),

    START("-ss"),
    /** After a jump, FFmpeg also gives what comes before the wanted time. */
    KEEP_EARLIER("-noaccurate_seek"),
    SKIP_FRAMES("-skip_frame"),
    INPUT("-i"),

    VERSION("-version"),
    PRINT_FORMAT("-print_format"),
    SHOW_FORMAT("-show_format"),
    SHOW_STREAMS("-show_streams"),
    SHOW_CHAPTERS("-show_chapters"),

    MAP("-map"),
    VIDEO_CODEC("-c:v"),
    /** The name of the codec in an MP4. */
    VIDEO_TAG("-tag:v"),
    RATE_CONTROL("-rc"),
    RATE_CONTROL_OF_VAAPI("-rc_mode"),
    CRF("-crf"),
    CARD_QUALITY("-cq"),
    QUALITY_OF_ALL_FRAMES("-qp"),
    QUALITY_OF_KEY_FRAMES("-qp_i"),
    QUALITY_OF_OTHER_FRAMES("-qp_p"),
    /** Of the frames that refer to a later one. */
    QUALITY_BETWEEN_FRAMES("-qp_b"),
    GLOBAL_QUALITY_OF_VAAPI("-global_quality:v"),
    VIDEO_BITRATE("-b:v"),
    PRESET("-preset"),
    SPEED_OF_AMF("-quality"),
    PREFER_SPEED("-prio_speed"),
    KEY_FRAME_DISTANCE("-g"),
    FULL_KEY_FRAMES_OF_AMF("-forced_idr"),
    ENCODER_SPEED("-cpu-used"),
    PIXEL_FORMAT("-pix_fmt"),
    FRAME_RATE("-r"),
    AUDIO_CODEC("-c:a"),
    /** With a colon and a number behind it, it is only for that track. */
    AUDIO_BITRATE("-b:a"),
    AUDIO_CHANNELS("-ac"),
    /** Can be for one track, such as {@code -ar:a:0}. Without the "a", 0 would be the picture. */
    AUDIO_SAMPLE_RATE("-ar"),
    SUBTITLE_CODEC("-c:s"),
    FORMAT("-f"),
    /** The kind of WAV that can be larger than 4 GB. */
    LARGE_WAV("-rf64"),
    DURATION("-t"),
    VIDEO_FRAMES("-frames:v"),
    THREADS("-threads"),
    PICTURE_QUALITY("-q:v"),
    VIDEO_FILTER("-vf"),

    FIRST_PICTURE_NUMBER("-start_number"),
    FIRST_PART_NUMBER("-segment_start_number"),
    /** After so many parts, the numbers start at 0 again. */
    PARTS_START_AGAIN("-segment_wrap"),
    LIST_OF_PARTS("-segment_list"),
    /** The time of a picture instead of a counter. */
    NUMBERS_FROM_TIME("-frame_pts"),
    /** The date and the time of day in the name. */
    NAMES_FROM_TIME("-strftime"),
    /** Every picture goes into the same file. */
    ONE_PICTURE_FILE("-update"),

    COMPLEX_FILTER("-filter_complex"),
    AUDIO_FILTER("-af"),
    HIGHEST_FRAME_RATE("-fpsmax"),
    HIGHEST_RATE("-maxrate"),
    RATE_BUFFER("-bufsize"),
    KEY_FRAMES("-force_key_frames"),
    FULL_KEY_FRAMES("-forced-idr"),
    X265_SETTINGS("-x265-params"),
    SCENE_CUTS("-sc_threshold"),
    TAGS("-map_metadata"),
    CHAPTERS("-map_chapters"),
    TIME_OFFSET("-output_ts_offset"),
    NEGATIVE_TIMES("-avoid_negative_ts"),
    MUX_DELAY("-muxdelay"),
    MUX_PRELOAD("-muxpreload"),
    HLS_SEGMENT_LENGTH("-hls_time"),
    HLS_PLAYLIST_TYPE("-hls_playlist_type"),
    HLS_SEGMENT_TYPE("-hls_segment_type"),
    HLS_START_FILE("-hls_fmp4_init_filename"),
    HLS_SEGMENT_OPTIONS("-hls_segment_options"),
    HLS_SEGMENT_FILES("-hls_segment_filename"),
    HLS_MASTER_FILE("-master_pl_name");

    private final String text;

    Flag(String text) {
        this.text = text;
    }

    String text() {
        return text;
    }
}
