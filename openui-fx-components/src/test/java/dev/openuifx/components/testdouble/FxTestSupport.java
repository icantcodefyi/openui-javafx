package dev.openuifx.components.testdouble;

import javafx.application.Platform;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Bootstraps the JavaFX toolkit once per test JVM and executes assertions on the FX Application Thread.
 */
public final class FxTestSupport {

    private static final AtomicBoolean STARTED = new AtomicBoolean(false);

    private FxTestSupport() {}

    public static void ensureToolkit() {
        if (STARTED.compareAndSet(false, true)) {
            CountDownLatch latch = new CountDownLatch(1);
            try {
                Platform.startup(() -> {
                    Platform.setImplicitExit(false);
                    latch.countDown();
                });
                if (!latch.await(60, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("JavaFX toolkit failed to start in 60 s");
                }
            } catch (IllegalStateException alreadyStarted) {
                Platform.setImplicitExit(false);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeException(e);
            }
        }
    }

    public static void runOnFxAndWait(Runnable action) {
        ensureToolkit();
        if (Platform.isFxApplicationThread()) {
            action.run();
            return;
        }
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                action.run();
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                latch.countDown();
            }
        });
        try {
            if (!latch.await(60, TimeUnit.SECONDS)) {
                throw new AssertionError("Timed out waiting for FX thread task");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        }
        if (failure.get() != null) {
            Throwable t = failure.get();
            if (t instanceof RuntimeException re) throw re;
            if (t instanceof Error err) throw err;
            throw new RuntimeException(t);
        }
    }
}
