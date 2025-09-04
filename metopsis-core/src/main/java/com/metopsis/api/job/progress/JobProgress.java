package com.metopsis.api.job.progress;

import java.time.Duration;

public interface JobProgress {

    double getPercentage();

    Duration getTotalDuration();

    double getSpeed();

    double getFps();

    long getFrames();

    long getSize();

    double getBitrate();

    Duration getEstimatedTimeRemaining();

}
