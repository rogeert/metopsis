package com.metopsis.cli.menu;

import java.util.List;

/**
 * What a screen shows.
 *
 * @param corner at the right of the first line
 * @param body the lines in the middle; what doesn't fit is cut at the end
 * @param message one line above the keys
 */
record Page(Line corner, List<Line> body, Line message, List<Hint> hints) {}
