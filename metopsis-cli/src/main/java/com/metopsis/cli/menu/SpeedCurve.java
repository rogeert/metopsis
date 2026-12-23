package com.metopsis.cli.menu;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Optional;

/** How the speed of a job changed lately. FFmpeg only gives the average since the start, so this calculates it. */
final class SpeedCurve {

    private static final int LENGTH = 20;

    /** Progress comes twice a second, so shorter times would only show that rhythm. */
    private static final Duration STEP = Duration.ofSeconds(2);

    private final Deque<Double> speeds = new ArrayDeque<>();
    private Optional<Point> last = Optional.empty();

    private record Point(Instant at, Duration time) {}

    void add(Instant now, Duration time) {
        if (last.isPresent()) {
            Duration passed = Duration.between(last.get().at(), now);
            if (passed.compareTo(STEP) < 0) {
                return;
            }
            double speed = Math.max(0, time.minus(last.get().time()).toMillis()) / (double) passed.toMillis();
            speeds.addLast(speed);
            if (speeds.size() > LENGTH) {
                speeds.removeFirst();
            }
        }
        last = Optional.of(new Point(now, time));
    }

    /** One sign for each value, higher for faster ones. */
    String draw(Symbols symbols) {
        if (speeds.isEmpty()) {
            return "";
        }
        double highest = Collections.max(speeds);
        List<String> levels = symbols.levels();
        StringBuilder curve = new StringBuilder();
        for (double speed : speeds) {
            double part = highest == 0 ? 0 : speed / highest;
            curve.append(levels.get((int) Math.round(part * (levels.size() - 1))));
        }
        return curve.toString();
    }
}
