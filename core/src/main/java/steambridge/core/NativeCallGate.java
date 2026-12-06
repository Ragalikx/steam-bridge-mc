package steambridge.core;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public final class NativeCallGate {
    private final AtomicBoolean stopping = new AtomicBoolean();
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    public Lease enter() {
        if (stopping.get()) return null;
        lock.readLock().lock();
        if (stopping.get()) {
            lock.readLock().unlock();
            return null;
        }
        return new Lease();
    }

    private final java.util.concurrent.CountDownLatch stopped =
            new java.util.concurrent.CountDownLatch(1);

    public void stopAndRun(Runnable cleanup) {
        if (lock.getReadHoldCount() > 0)
            throw new IllegalStateException("Cannot stop native gate from inside a native call");
        if (!stopping.compareAndSet(false, true)) {
            // second caller waits until the first one finished the cleanup
            try {
                stopped.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return;
        }
        lock.writeLock().lock();
        try {
            cleanup.run();
        } finally {
            lock.writeLock().unlock();
            stopped.countDown();
        }
    }

    public final class Lease implements AutoCloseable {
        private boolean closed;

        private Lease() {}

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                lock.readLock().unlock();
            }
        }
    }
}
