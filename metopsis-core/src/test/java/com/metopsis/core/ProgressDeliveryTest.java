package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(30)
class ProgressDeliveryTest {

    private final List<Duration> received = new CopyOnWriteArrayList<>();

    private static void report(ProgressDelivery delivery, int seconds) {
        delivery.line("out_time_us=" + seconds * 1_000_000L);
        delivery.line("progress=continue");
    }

    @Test
    void deliversTheLastUpdateBeforeItFinishes() {
        ProgressDelivery delivery = new ProgressDelivery(progress -> received.add(progress.time()));

        report(delivery, 1);
        report(delivery, 2);
        delivery.finish();

        assertThat(received).isNotEmpty().last().isEqualTo(Duration.ofSeconds(2));
        assertThat(delivery.latest().orElseThrow().time()).isEqualTo(Duration.ofSeconds(2));
    }

    @Test
    void skipsOldUpdatesForASlowListenerWithoutWaitingForIt() throws InterruptedException {
        CountDownLatch busy = new CountDownLatch(1);
        CountDownLatch goOn = new CountDownLatch(1);
        ProgressDelivery delivery = new ProgressDelivery(progress -> {
            received.add(progress.time());
            busy.countDown();
            awaitQuietly(goOn);
        });
        report(delivery, 1);
        busy.await();

        for (int second = 2; second <= 100; second++) {
            report(delivery, second);
        }
        goOn.countDown();
        delivery.finish();

        assertThat(received).containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(100));
    }

    @Test
    void keepsCallingAListenerThatFailsAndLogsTheFirstFailure() {
        CountDownLatch first = new CountDownLatch(1);
        ProgressDelivery delivery = new ProgressDelivery(progress -> {
            received.add(progress.time());
            first.countDown();
            throw new AssertionError("a test failure, not a real one");
        });

        String log = CapturedLog.of(() -> {
            report(delivery, 1);
            awaitQuietly(first);
            report(delivery, 2);
            delivery.finish();
        });

        assertThat(received).containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(2));
        assertThat(log).containsOnlyOnce("The progress listener failed").contains("a test failure");
    }

    @Test
    void neverCallsAStuckListenerAgainAfterGivingUp() throws InterruptedException {
        CountDownLatch busy = new CountDownLatch(1);
        CountDownLatch goOn = new CountDownLatch(1);
        AtomicReference<Thread> listenerThread = new AtomicReference<>();
        ProgressDelivery delivery = new ProgressDelivery(
                progress -> {
                    listenerThread.set(Thread.currentThread());
                    received.add(progress.time());
                    busy.countDown();
                    awaitQuietly(goOn);
                },
                Optional.empty(), Duration.ofMillis(50), () -> {});
        report(delivery, 1);
        busy.await();
        report(delivery, 2);

        delivery.finish();
        goOn.countDown();
        listenerThread.get().join();

        assertThat(received).containsExactly(Duration.ofSeconds(1));
    }

    @Test
    void knowsItsOwnThread() {
        AtomicBoolean inside = new AtomicBoolean();
        AtomicReference<ProgressDelivery> self = new AtomicReference<>();
        CountDownLatch set = new CountDownLatch(1);
        ProgressDelivery delivery = new ProgressDelivery(progress -> {
            awaitQuietly(set);
            inside.set(self.get().isListenerThread());
        });
        self.set(delivery);
        set.countDown();

        report(delivery, 1);
        delivery.finish();

        assertThat(inside).isTrue();
        assertThat(delivery.isListenerThread()).isFalse();
    }

    @Test
    void finishesWithoutAnyUpdate() {
        ProgressDelivery delivery = new ProgressDelivery(progress -> received.add(progress.time()));

        delivery.finish();

        assertThat(received).isEmpty();
        assertThat(delivery.latest()).isEmpty();
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
