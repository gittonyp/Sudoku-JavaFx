package com.example.sudoku;

import java.io.*;
import java.nio.file.*;

/**
 * Holds a complete snapshot of an in-progress game and provides
 * static helpers to persist / restore it from the user's home directory.
 */
public class GameState implements Serializable {

    private static final long serialVersionUID = 1L;

    // ── persisted fields ──────────────────────────────────────────────────────
    public int[][]  puzzle;          // original clues  (0 = empty)
    public int[][]  current;         // user's current board
    public int[][]  solution;        // fully solved board (for hints)
    public String   difficulty;      // Difficulty.name()
    public long     elapsedSeconds;  // time spent so far

    // ── save-file location ────────────────────────────────────────────────────
    private static final Path SAVE_FILE =
            Paths.get(System.getProperty("user.home"), ".sudoku_save.dat");

    // ── public API ────────────────────────────────────────────────────────────

    /**
     * Serialises {@code state} to disk, overwriting any previous save.
     */
    public static void save(GameState state) throws IOException {
        try (ObjectOutputStream oos =
                     new ObjectOutputStream(Files.newOutputStream(SAVE_FILE))) {
            oos.writeObject(state);
        }
    }

    /**
     * Deserialises and returns the saved game, or {@code null} if none exists.
     */
    public static GameState load() throws IOException, ClassNotFoundException {
        if (!Files.exists(SAVE_FILE)) return null;
        try (ObjectInputStream ois =
                     new ObjectInputStream(Files.newInputStream(SAVE_FILE))) {
            return (GameState) ois.readObject();
        }
    }

    /**
     * Deletes the save file (e.g. after a puzzle is completed).
     */
    public static void delete() {
        try {
            Files.deleteIfExists(SAVE_FILE);
        } catch (IOException ignored) { /* best-effort */ }
    }

    /**
     * Returns {@code true} if a save file is present on disk.
     */
    public static boolean hasSave() {
        return Files.exists(SAVE_FILE);
    }
}
