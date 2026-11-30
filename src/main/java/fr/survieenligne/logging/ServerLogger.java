package fr.survieenligne.logging;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Journaliseur thread-safe avec sortie console colorée (ANSI) et tampon circulaire en mémoire
 * exposé au dashboard web temps réel.
 */
public final class ServerLogger {

    public enum Level {
        INFO("\u001B[36m"),
        WARN("\u001B[33m"),
        ERROR("\u001B[31m"),
        CHAT("\u001B[32m"),
        DEBUG("\u001B[90m");

        final String ansiColor;

        Level(String ansiColor) {
            this.ansiColor = ansiColor;
        }
    }

    public record LogEntry(long id, String time, Level level, String message) {}

    private static final String ANSI_RESET = "\u001B[0m";
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int MAX_HISTORY = 400;

    private final Deque<LogEntry> history = new ConcurrentLinkedDeque<>();
    private final boolean consoleOutput;
    private long nextId = 1;

    public ServerLogger() {
        this(true);
    }

    public ServerLogger(boolean consoleOutput) {
        this.consoleOutput = consoleOutput;
    }

    public void info(String message) {
        log(Level.INFO, message);
    }

    public void warn(String message) {
        log(Level.WARN, message);
    }

    public void error(String message) {
        log(Level.ERROR, message);
    }

    public void error(String message, Throwable throwable) {
        log(Level.ERROR, message + " (" + throwable.getClass().getSimpleName() + ": " + throwable.getMessage() + ")");
    }

    public void chat(String message) {
        log(Level.CHAT, message);
    }

    public synchronized void log(Level level, String message) {
        String time = LocalTime.now().format(TIME_FMT);
        LogEntry entry = new LogEntry(nextId++, time, level, message);
        history.addLast(entry);
        while (history.size() > MAX_HISTORY) {
            history.pollFirst();
        }
        if (consoleOutput) {
            System.out.printf("%s[%s %s]%s %s%n", level.ansiColor, time, level.name(), ANSI_RESET, message);
        }
    }

    public List<LogEntry> recentLogs(int limit) {
        List<LogEntry> all = new ArrayList<>(history);
        int from = Math.max(0, all.size() - limit);
        return all.subList(from, all.size());
    }
}
