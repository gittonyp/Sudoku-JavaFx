package com.example.sudoku;

/**
 * Represents a single cell-value change, used by the undo / redo stacks.
 */
public class Move {
    public final int row;
    public final int col;
    public final int oldValue;   // 0 = empty
    public final int newValue;   // 0 = empty

    public Move(int row, int col, int oldValue, int newValue) {
        this.row      = row;
        this.col      = col;
        this.oldValue = oldValue;
        this.newValue = newValue;
    }
}
