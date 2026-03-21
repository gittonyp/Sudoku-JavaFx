package com.example.sudoku;

import java.util.HashSet;
import java.util.List;

/**
 * Backtracking Sudoku solver.
 *
 * New additions on top of the original implementation:
 *  - {@link #solveWithSteps}      – records every placement / backtrack for the visualiser
 *  - {@link #isValidPlacement}    – public wrapper around the private validity check (used by hints)
 */
public class SudokuSolver {

    private static final int SIZE = 9;

    // kept for backward-compat with the original SudokuGameUi.solveSolution()
    public static int[][] board;
    static SudokuSolver solver = new SudokuSolver();

    // ─────────────────────────────────────────────────────────────────────────
    // Core solver (instant / recursive backtracking)
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Solves {@code board} in-place using recursive backtracking.
     *
     * @return {@code true} if a solution was found, {@code false} otherwise.
     */
    public boolean solveSudoku(int[][] board) {
        for (int row = 0; row < SIZE; row++) {
            for (int col = 0; col < SIZE; col++) {
                if (board[row][col] == 0) {
                    for (int num = 1; num <= 9; num++) {
                        if (isValid(board, row, col, num)) {
                            board[row][col] = num;
                            if (solveSudoku(board)) return true;
                            board[row][col] = 0;   // backtrack
                        }
                    }
                    return false;  // trigger backtracking in caller
                }
            }
        }
        return true;  // no empty cell found → solved
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Step-recording solver (for the visualiser)
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Solves {@code board} in-place and records every individual placement and
     * backtrack into {@code steps}.
     *
     * <p>Each entry in {@code steps} is an {@code int[3]} of the form
     * {@code {row, col, value}}.  A {@code value} of {@code 0} signals a
     * backtrack (the cell was cleared).</p>
     *
     * @param board the puzzle to solve (modified in-place; pass a copy)
     * @param steps mutable list that receives every atomic step
     * @return {@code true} if a solution was found
     */
    public boolean solveWithSteps(int[][] board, List<int[]> steps) {
        for (int row = 0; row < SIZE; row++) {
            for (int col = 0; col < SIZE; col++) {
                if (board[row][col] == 0) {
                    for (int num = 1; num <= 9; num++) {
                        if (isValid(board, row, col, num)) {
                            board[row][col] = num;
                            steps.add(new int[]{row, col, num});   // forward step

                            if (solveWithSteps(board, steps)) return true;

                            board[row][col] = 0;
                            steps.add(new int[]{row, col, 0});     // backtrack step
                        }
                    }
                    return false;
                }
            }
        }
        return true;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Validity helpers
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Public wrapper so that the hint system can query whether placing
     * {@code num} at {@code (row, col)} is legal given the current board state.
     */
    public boolean isValidPlacement(int[][] board, int row, int col, int num) {
        return isValid(board, row, col, num);
    }

    /**
     * Returns {@code true} when placing {@code num} at {@code board[row][col]}
     * does not violate any Sudoku row, column, or 3×3-box constraint.
     */
    private boolean isValid(int[][] board, int row, int col, int num) {
        // row check
        for (int i = 0; i < SIZE; i++) {
            if (board[row][i] == num) return false;
        }

        // column check
        for (int i = 0; i < SIZE; i++) {
            if (board[i][col] == num) return false;
        }

        // 3×3 box check
        int startRow = row - row % 3;
        int startCol = col - col % 3;
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                if (board[startRow + i][startCol + j] == num) return false;
            }
        }

        return true;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Solution checker
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Returns {@code true} when {@code board} is a fully-filled, valid Sudoku
     * solution (no duplicate in any row, column, or box, and no empty cell).
     */
    public boolean checksolution(int[][] board) {
        @SuppressWarnings("unchecked")
        HashSet<Integer>[] rows  = new HashSet[SIZE];
        @SuppressWarnings("unchecked")
        HashSet<Integer>[] cols  = new HashSet[SIZE];
        @SuppressWarnings("unchecked")
        HashSet<Integer>[] boxes = new HashSet[SIZE];

        for (int i = 0; i < SIZE; i++) {
            rows[i]  = new HashSet<>();
            cols[i]  = new HashSet<>();
            boxes[i] = new HashSet<>();
        }

        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                int value = board[r][c];
                if (value == 0) return false;   // incomplete board

                int boxIndex = (r / 3) * 3 + (c / 3);
                if (rows[r].contains(value)
                        || cols[c].contains(value)
                        || boxes[boxIndex].contains(value)) {
                    return false;
                }

                rows[r].add(value);
                cols[c].add(value);
                boxes[boxIndex].add(value);
            }
        }
        return true;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Legacy static entry-point (kept for backward compatibility)
    // ─────────────────────────────────────────────────────────────────────────

    /** @deprecated Use {@link #solveSudoku(int[][])} directly. */
    public static boolean sudokustart(int[][] sudokuboard) {
        board = sudokuboard;
        return solver.solveSudoku(board);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Debug helper
    // ─────────────────────────────────────────────────────────────────────────

    public void printBoard(int[][] board) {
        for (int row = 0; row < SIZE; row++) {
            for (int col = 0; col < SIZE; col++) {
                System.out.print(board[row][col] + " ");
            }
            System.out.println();
        }
    }
}
