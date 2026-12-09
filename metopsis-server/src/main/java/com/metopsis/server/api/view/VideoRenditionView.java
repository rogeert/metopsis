package com.metopsis.server.api.view;

/**
 * One rung of a planned ladder.
 *
 * @param codecs the RFC 6381 string written to the master playlist, e.g. {@code avc1.640028}
 */
public record VideoRenditionView(String name, int width, int height, int bitrateKbps, int maxRateKbps, String codecs) {}
