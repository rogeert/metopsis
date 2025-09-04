package com.metopsis.api.job.progress;

import lombok.NonNull;

public interface ProgressListener {

    void progress(@NonNull JobProgress progress);
}
