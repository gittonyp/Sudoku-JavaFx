package com.example.sudoku;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Manages per-difficulty best completion times (in seconds).
 * Scores are persisted to a simple Properties file in the user's home directory.
 */
public class BestScores {

    private static final Path SCORES_FILE =
            Paths.get(System.getProperty("user.home"), ".sudoku_scores.properties");

    /** difficulty name → best time in seconds */
    private final Map<String, Long> scores = new HashMap<>();

    // ── constructor ───────────────────────────────────────────────────────────

    public BestScores() {
        load();
    }

    // ── public API ────────────────────────────────────────────────────────────

    /**
     * Returns the best time (seconds) for {@code difficulty},
     * or {@link Long#MAX_VALUE} if no score has been recorded yet.
     */
    public long getBest(String difficulty) {
        return scores.getOrDefault(difficulty, Long.MAX_VALUE);
    }

    /**
     * Updates the best time for {@code difficulty} if {@code seconds} is
     * lower than the current record.
     *
     * @return {@code true} if a new personal best was set.
     */
    public boolean updateIfBest(String difficulty, long seconds) {
        if (seconds < getBest(difficulty)) {
            scores.put(difficulty, seconds);
            persist();
            return true;
        }
        return false;
    }

    /**
     * Returns a human-readable best time string (e.g. {@code "02:47"}),
     * or {@code "--:--"} when no record exists yet.
     */
    public String getFormattedBest(String difficulty) {
        long best = getBest(difficulty);
        if (best == Long.MAX_VALUE) return "--:--";
        return String.format("%02d:%02d", best / 60, best % 60);
    }

    // ── persistence ───────────────────────────────────────────────────────────

    private void load() {
        if (!Files.exists(SCORES_FILE)) return;
        try (InputStream in = Files.newInputStream(SCORES_FILE)) {
            Properties props = new Properties();
            props.load(in);
            for (String key : props.stringPropertyNames()) {
                try {
                    scores.put(key, Long.parseLong(props.getProperty(key)));
                } catch (NumberFormatException ignored) { /* skip corrupt entry */ }
            }
        } catch (IOException ignored) { /* best-effort – missing file is fine */ }
    }

    private void persist() {
        try (OutputStream out = Files.newOutputStream(SCORES_FILE)) {
            Properties props = new Properties();
            scores.forEach((k, v) -> props.setProperty(k, String.valueOf(v)));
            props.store(out, "Sudoku Best Scores");
        } catch (IOException ignored) { /* best-effort */ }
    }
}
