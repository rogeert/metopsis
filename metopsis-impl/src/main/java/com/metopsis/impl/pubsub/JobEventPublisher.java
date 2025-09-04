package com.metopsis.impl.pubsub;

import com.metopsis.api.job.Job;
import com.metopsis.api.job.JobEvent;
import lombok.NonNull;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class JobEventPublisher implements FfmpegJobEventPublisher {
    
    private final Map<JobEvent, Set<FfmpegJobEventListener>> listenersMap = new ConcurrentHashMap<>();
    private final Map<String, Instant> lastExecutionTimes = new ConcurrentHashMap<>();
    private final Map<String, Duration> executionIntervals = new ConcurrentHashMap<>();
    private final ExecutorService executorService = Executors.newCachedThreadPool();


    @Override
    public void register(@NonNull final JobEvent event, @NonNull final FfmpegJobEventListener listener) {
        register(event, listener, Duration.ZERO);
    }

    @Override
    public void register(@NonNull final JobEvent event, @NonNull final FfmpegJobEventListener listener, @NonNull final Duration interval) {
        listenersMap.computeIfAbsent(event, k -> ConcurrentHashMap.newKeySet()).add(listener);
        String key = getListenerKey(event, listener);
        executionIntervals.put(key, interval);
    }

    private String getListenerKey(JobEvent event, FfmpegJobEventListener listener) {
        return event.toString() + "-" + listener.hashCode();
    }

    @Override
    public void unregister(@NonNull final JobEvent event, @NonNull final FfmpegJobEventListener listener) {
        listenersMap.computeIfPresent(event, (k, v) -> {
            v.remove(listener);
            return v.isEmpty() ? null : v;
        });
    }

    @Override
    public void publish(@NonNull final JobEvent event, @NonNull final Job job) {
        Optional.ofNullable(listenersMap.get(event))
                .ifPresent(listeners -> listeners.forEach(listener -> {
                    String key = getListenerKey(event, listener);
                    if (shouldExecute(key)) {
                        listener.onEvent(event, job);
                        lastExecutionTimes.put(key, Instant.now());
                    }
                }));
    }

    @Override
    public void publishAsync(@NonNull final JobEvent event, @NonNull final Job job) {
        Optional.ofNullable(listenersMap.get(event))
                .ifPresent(listeners -> listeners.forEach(listener -> {
                    String key = getListenerKey(event, listener);
                    if (shouldExecute(key)) {
                        executorService.submit(() -> {
                            listener.onEvent(event, job);
                            lastExecutionTimes.put(key, Instant.now());
                        });
                    }
                }));
    }

    private boolean shouldExecute(String key) {
        Duration interval = executionIntervals.getOrDefault(key, Duration.ZERO);
        if (interval.isZero()) {
            return true;
        }

        Instant lastExecution = lastExecutionTimes.get(key);
        if (lastExecution == null) {
            return true;
        }

        return Duration.between(lastExecution, Instant.now()).compareTo(interval) >= 0;
    }

    @Override
    public void shutdown() {
        executorService.shutdown();
    }

    @Override
    public void close() throws Exception {
        shutdown();
    }
}
