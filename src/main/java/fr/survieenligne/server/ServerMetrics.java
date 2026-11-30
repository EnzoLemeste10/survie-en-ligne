package fr.survieenligne.server;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Collecteur de métriques temps réel (TPS, MSPT, historique sur 60 secondes, mémoire JVM, débit paquets).
 */
public final class ServerMetrics {

    public record MetricSample(double tps, double mspt) {}

    private static final int TICK_WINDOW = 60;
    private static final int HISTORY_LIMIT = 60;

    private final Instant startedAt = Instant.now();
    private final long[] tickDurationsNanos = new long[TICK_WINDOW];
    private int tickCursor = 0;
    private int tickCount = 0;

    private final Deque<MetricSample> history = new ConcurrentLinkedDeque<>();
    private final AtomicLong totalTicks = new AtomicLong();
    private final AtomicLong packetsIn = new AtomicLong();
    private final AtomicLong packetsOut = new AtomicLong();

    private volatile double currentTps = 20.0;
    private volatile double averageMspt = 0.0;
    private long lastSampleTimeMs = System.currentTimeMillis();

    public synchronized void recordTickDuration(long durationNanos) {
        tickDurationsNanos[tickCursor] = durationNanos;
        tickCursor = (tickCursor + 1) % TICK_WINDOW;
        if (tickCount < TICK_WINDOW) {
            tickCount++;
        }
        totalTicks.incrementAndGet();

        long sum = 0;
        for (int i = 0; i < tickCount; i++) {
            sum += tickDurationsNanos[i];
        }
        double avgMs = (sum / (double) tickCount) / 1_000_000.0;
        this.averageMspt = avgMs;
        this.currentTps = avgMs <= 50.0 ? 20.0 : Math.min(20.0, 1000.0 / avgMs);

        long now = System.currentTimeMillis();
        if (now - lastSampleTimeMs >= 1000) {
            lastSampleTimeMs = now;
            history.addLast(new MetricSample(round2(currentTps), round2(averageMspt)));
            while (history.size() > HISTORY_LIMIT) {
                history.pollFirst();
            }
        }
    }

    public void recordPacketIn() {
        packetsIn.incrementAndGet();
    }

    public void recordPacketOut() {
        packetsOut.incrementAndGet();
    }

    public double currentTps() {
        return currentTps;
    }

    public double averageMspt() {
        return averageMspt;
    }

    public long totalTicks() {
        return totalTicks.get();
    }

    public long packetsIn() {
        return packetsIn.get();
    }

    public long packetsOut() {
        return packetsOut.get();
    }

    public long uptimeSeconds() {
        return Duration.between(startedAt, Instant.now()).toSeconds();
    }

    public long usedMemoryMb() {
        Runtime rt = Runtime.getRuntime();
        return (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
    }

    public long maxMemoryMb() {
        return Runtime.getRuntime().maxMemory() / (1024 * 1024);
    }

    public List<MetricSample> history() {
        return new ArrayList<>(history);
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
