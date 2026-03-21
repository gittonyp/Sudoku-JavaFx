package com.example.sudoku;

import javafx.animation.*;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.util.*;

/**
 * Main JavaFX Application class — complete rewrite with all feature additions.
 *
 * Feature summary
 * ───────────────
 * 1. Difficulty levels  (Easy / Medium / Hard / Expert)
 * 2. Game timer + per-difficulty best-time persistence
 * 3. Basic hint  (fills the correct value into the selected cell)
 * 4. Advanced hint (highlights the most-constrained empty cell without revealing the answer)
 * 5. Related-cell highlighting (same row / column / box + same digit)
 * 6. Instant conflict highlighting (text turns red on violations)
 * 7. Full keyboard navigation (↑↓←→, digits, numpad, Backspace, Ctrl-Z/Y)
 * 8. Light / Dark theme toggle
 * 9. Undo / Redo (stack-based)
 * 10. Save / Resume (serialised to user-home directory)
 * 11. Step-by-step solver visualiser (Timeline-based backtracking animation)
 * 12. Custom puzzle input mode (paste a newspaper puzzle, play or auto-solve it)
 */
public class SudokuGameUi extends Application {

    // ─────────────────────────────────────────────────────────────────────────
    // Constants
    // ─────────────────────────────────────────────────────────────────────────

    private static final int SIZE      = 9;
    private static final int CELL_SIZE = 55;

    // ─────────────────────────────────────────────────────────────────────────
    // Difficulty
    // ─────────────────────────────────────────────────────────────────────────

    enum Difficulty {
        EASY  ("Easy",   30),
        MEDIUM("Medium", 40),
        HARD  ("Hard",   50),
        EXPERT("Expert", 60);

        final String label;
        final int    removals;

        Difficulty(String label, int removals) {
            this.label    = label;
            this.removals = removals;
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Board state
    // ─────────────────────────────────────────────────────────────────────────

    private final TextField[][] cells   = new TextField[SIZE][SIZE];
    private final boolean[][]   isGiven = new boolean[SIZE][SIZE];
    private int[][] puzzleBoard   = new int[SIZE][SIZE];   // original clues
    private int[][] solutionBoard = new int[SIZE][SIZE];   // fully solved

    // ─────────────────────────────────────────────────────────────────────────
    // Interaction state
    // ─────────────────────────────────────────────────────────────────────────

    private int     selectedRow   = -1;
    private int     selectedCol   = -1;
    private boolean darkMode      = false;
    private boolean inputMode     = false;
    /**
     * When {@code true} the text-change listener must NOT push a Move onto the
     * undo stack.  Set to {@code true} around every bulk setText() call
     * (populateBoard, undo, redo, solve, visualiser, resume, …).
     */
    private boolean suppressUndoRedo = false;

    // ─────────────────────────────────────────────────────────────────────────
    // Undo / Redo stacks
    // ─────────────────────────────────────────────────────────────────────────

    private final Deque<Move> undoStack = new ArrayDeque<>();
    private final Deque<Move> redoStack = new ArrayDeque<>();

    // ─────────────────────────────────────────────────────────────────────────
    // Timer
    // ─────────────────────────────────────────────────────────────────────────

    private Timeline gameTimer;
    private long     elapsedSeconds = 0;

    // ─────────────────────────────────────────────────────────────────────────
    // Visualiser
    // ─────────────────────────────────────────────────────────────────────────

    private Timeline  visualizerTimeline;
    private boolean   isVisualizerRunning = false;
    /** Snapshot of the user's board taken just before visualisation starts. */
    private int[][]   savedUserBoard;

    // ─────────────────────────────────────────────────────────────────────────
    // Persistence
    // ─────────────────────────────────────────────────────────────────────────

    private final BestScores bestScores        = new BestScores();
    private       Difficulty currentDifficulty = Difficulty.EASY;

    // ─────────────────────────────────────────────────────────────────────────
    // UI component references (initialised in buildUI())
    // ─────────────────────────────────────────────────────────────────────────

    private GridPane outerGrid;
    private Scene    scene;
    private Label    timerLabel;
    private Label    bestScoreLabel;
    private Label    statusLabel;
    private Button   resumeButton;
    private Button   undoButton;
    private Button   redoButton;
    private Button   themeToggle;
    private Button   visualizeButton;
    private Button   inputModeButton;
    private Button[] diffButtons;

    // ═════════════════════════════════════════════════════════════════════════
    // Application entry-point
    // ═════════════════════════════════════════════════════════════════════════

    @Override
    public void start(Stage stage) {
        VBox root = buildUI();
        scene = new Scene(root);

        applyTheme();

        // Consume KEY_TYPED for digit characters so the TextField's built-in
        // editor never sees them a second time after our KEY_PRESSED handler
        // has already updated the text.
        scene.addEventFilter(KeyEvent.KEY_TYPED,   this::consumeTypedDigits);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::handleKeyPress);

        stage.setTitle("Sudoku");
        stage.setScene(scene);
        stage.setResizable(false);
        stage.show();

        startNewGame(currentDifficulty);
    }

    public static void main(String[] args) {
        launch();
    }

    // ═════════════════════════════════════════════════════════════════════════
    // UI construction
    // ═════════════════════════════════════════════════════════════════════════

    private VBox buildUI() {
        VBox root = new VBox(10);
        root.setPadding(new Insets(15));
        root.setAlignment(Pos.CENTER);
        root.getStyleClass().add("root-container");

        root.getChildren().addAll(
                buildHeader(),
                buildDifficultyBar(),
                buildBoard(),
                buildControlRow1(),
                buildControlRow2(),
                buildStatusBar()
        );
        return root;
    }

    // ── Header: title | centred timer+best | theme toggle ────────────────────

    private HBox buildHeader() {
        Label title = new Label("SUDOKU");
        title.getStyleClass().add("game-title");

        timerLabel = new Label("⏱  00:00");
        timerLabel.getStyleClass().add("timer-label");

        bestScoreLabel = new Label("Best: --:--");
        bestScoreLabel.getStyleClass().add("best-score-label");

        VBox timerBox = new VBox(2, timerLabel, bestScoreLabel);
        timerBox.setAlignment(Pos.CENTER);

        themeToggle = new Button("🌙  Dark");
        themeToggle.getStyleClass().add("control-button");
        themeToggle.setOnAction(e -> toggleTheme());

        Region spacerL = new Region(), spacerR = new Region();
        HBox.setHgrow(spacerL, Priority.ALWAYS);
        HBox.setHgrow(spacerR, Priority.ALWAYS);

        HBox header = new HBox(10, title, spacerL, timerBox, spacerR, themeToggle);
        header.setAlignment(Pos.CENTER);
        return header;
    }

    // ── Difficulty bar ────────────────────────────────────────────────────────

    private HBox buildDifficultyBar() {
        Label lbl = new Label("New Game:");
        lbl.getStyleClass().add("section-label");

        diffButtons = new Button[Difficulty.values().length];
        HBox bar = new HBox(8, lbl);
        bar.setAlignment(Pos.CENTER);

        for (int i = 0; i < Difficulty.values().length; i++) {
            Difficulty d   = Difficulty.values()[i];
            Button     btn = new Button(d.label);
            btn.getStyleClass().add("control-button");
            btn.setOnAction(e -> startNewGame(d));
            diffButtons[i] = btn;
            bar.getChildren().add(btn);
        }
        return bar;
    }

    // ── Board: 3×3 outer grid of 3×3 inner grids ─────────────────────────────
    //
    // The GridPane backgrounds show through the gaps between children to give
    // the classic thick-between-boxes / thin-between-cells Sudoku border look.
    // board-outer uses hgap/vgap=3 (thick inter-box gaps)
    // board-box   uses hgap/vgap=1 (thin inter-cell gaps)

    private GridPane buildBoard() {
        outerGrid = new GridPane();
        outerGrid.setAlignment(Pos.CENTER);
        outerGrid.setHgap(3);
        outerGrid.setVgap(3);
        outerGrid.setPadding(new Insets(3));
        outerGrid.getStyleClass().add("board-outer");

        for (int boxRow = 0; boxRow < 3; boxRow++) {
            for (int boxCol = 0; boxCol < 3; boxCol++) {
                GridPane box = new GridPane();
                box.setHgap(1);
                box.setVgap(1);
                box.getStyleClass().add("board-box");

                for (int r = 0; r < 3; r++) {
                    for (int c = 0; c < 3; c++) {
                        int       row  = boxRow * 3 + r;
                        int       col  = boxCol * 3 + c;
                        TextField cell = buildCell(row, col);
                        cells[row][col] = cell;
                        box.add(cell, c, r);
                    }
                }
                outerGrid.add(box, boxCol, boxRow);
            }
        }
        return outerGrid;
    }

    // ── Single cell factory ───────────────────────────────────────────────────

    private TextField buildCell(int row, int col) {
        TextField cell = new TextField();
        cell.setPrefSize(CELL_SIZE, CELL_SIZE);
        cell.setMinSize(CELL_SIZE, CELL_SIZE);
        cell.setMaxSize(CELL_SIZE, CELL_SIZE);
        cell.setAlignment(Pos.CENTER);
        cell.getStyleClass().add("sudoku-cell");

        // Only single digits 1-9 are accepted via the TextFormatter.
        // (Programmatic setText calls bypass the formatter, which is intentional.)
        cell.setTextFormatter(new TextFormatter<>(change -> {
            if (change.getControlNewText().matches("[1-9]?")) return change;
            return null;
        }));

        // On focus: select-all so the very next keystroke replaces the digit
        // rather than trying to append, which the formatter would reject.
        cell.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (isFocused && !isVisualizerRunning) {
                Platform.runLater(cell::selectAll);
                if (selectedRow != row || selectedCol != col) {
                    selectedRow = row;
                    selectedCol = col;
                    updateAllHighlights();
                }
            }
        });

        // Mouse click
        cell.setOnMouseClicked(e -> {
            if (!isVisualizerRunning) selectCell(row, col);
        });

        // Text-change listener: drives undo/redo recording and live error display.
        // NOTE: references to undoButton / redoButton captured via `this` are
        // always resolved at call time, so they're safely non-null by the time
        // a user can type (the full UI is built before the window is shown).
        cell.textProperty().addListener((obs, oldText, newText) -> {
            if (suppressUndoRedo || isGiven[row][col] || isVisualizerRunning) return;

            int oldVal = oldText.isEmpty() ? 0 : Integer.parseInt(oldText);
            int newVal = newText.isEmpty() ? 0 : Integer.parseInt(newText);
            if (oldVal == newVal) return;

            undoStack.push(new Move(row, col, oldVal, newVal));
            redoStack.clear();
            undoButton.setDisable(false);
            redoButton.setDisable(true);
            updateAllHighlights();
        });

        return cell;
    }

    // ── Control row 1: hint, undo/redo, check ─────────────────────────────────

    private HBox buildControlRow1() {
        Button hintBtn = new Button("💡 Hint");
        hintBtn.getStyleClass().add("control-button");
        hintBtn.setOnAction(e -> giveBasicHint());

        Button advHintBtn = new Button("🔍 Adv. Hint");
        advHintBtn.getStyleClass().add("control-button");
        advHintBtn.setOnAction(e -> giveAdvancedHint());

        undoButton = new Button("↩ Undo");
        undoButton.getStyleClass().add("control-button");
        undoButton.setDisable(true);
        undoButton.setOnAction(e -> undo());

        redoButton = new Button("↪ Redo");
        redoButton.getStyleClass().add("control-button");
        redoButton.setDisable(true);
        redoButton.setOnAction(e -> redo());

        Button checkBtn = new Button("✓ Check");
        checkBtn.getStyleClass().add("control-button");
        checkBtn.setOnAction(e -> checkSolution());

        HBox bar = new HBox(8, hintBtn, advHintBtn, undoButton, redoButton, checkBtn);
        bar.setAlignment(Pos.CENTER);
        return bar;
    }

    // ── Control row 2: solve, visualise, input-mode, save, resume ────────────

    private HBox buildControlRow2() {
        Button solveBtn = new Button("⚡ Solve");
        solveBtn.getStyleClass().add("control-button");
        solveBtn.setOnAction(e -> solvePuzzle());

        visualizeButton = new Button("▶ Visualize");
        visualizeButton.getStyleClass().add("control-button");
        visualizeButton.setOnAction(e -> toggleVisualize());

        inputModeButton = new Button("✏ Input Mode");
        inputModeButton.getStyleClass().add("control-button");
        inputModeButton.setOnAction(e -> toggleInputMode());

        Button saveBtn = new Button("💾 Save");
        saveBtn.getStyleClass().add("control-button");
        saveBtn.setOnAction(e -> saveGame());

        resumeButton = new Button("📂 Resume");
        resumeButton.getStyleClass().add("control-button");
        resumeButton.setDisable(!GameState.hasSave());
        resumeButton.setOnAction(e -> resumeGame());

        HBox bar = new HBox(8, solveBtn, visualizeButton, inputModeButton, saveBtn, resumeButton);
        bar.setAlignment(Pos.CENTER);
        return bar;
    }

    // ── Status bar ────────────────────────────────────────────────────────────

    private HBox buildStatusBar() {
        statusLabel = new Label(" ");
        statusLabel.getStyleClass().add("status-label");
        HBox bar = new HBox(statusLabel);
        bar.setAlignment(Pos.CENTER);
        return bar;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Game lifecycle
    // ═════════════════════════════════════════════════════════════════════════

    private void startNewGame(Difficulty difficulty) {
        if (isVisualizerRunning) stopVisualizer();
        stopTimer();

        elapsedSeconds    = 0;
        currentDifficulty = difficulty;
        inputMode         = false;
        selectedRow       = -1;
        selectedCol       = -1;

        undoStack.clear();
        redoStack.clear();
        undoButton.setDisable(true);
        redoButton.setDisable(true);
        inputModeButton.setText("✏ Input Mode");
        timerLabel.setText("⏱  00:00");

        Sudoku generator = new Sudoku(difficulty.removals);
        populateBoard(generator.generate());

        updateDiffButtonStyles();
        updateBestScoreLabel();
        startTimer();
        setStatus("New " + difficulty.label + " game — Good luck!");
    }

    /**
     * Loads a puzzle into the grid, pre-computes its solution, and marks givens.
     * All {@code setText} calls here are shielded from the undo stack via
     * {@link #suppressUndoRedo}.
     */
    private void populateBoard(int[][] puzzle) {
        suppressUndoRedo = true;
        puzzleBoard      = copyBoard(puzzle);

        // Pre-compute the solution so hints always have the correct answer
        int[][] toSolve = copyBoard(puzzle);
        new SudokuSolver().solveSudoku(toSolve);
        solutionBoard = toSolve;

        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                int       val  = puzzle[r][c];
                TextField cell = cells[r][c];
                if (val != 0) {
                    isGiven[r][c] = true;
                    cell.setText(String.valueOf(val));
                    cell.setEditable(false);
                } else {
                    isGiven[r][c] = false;
                    cell.setText("");
                    cell.setEditable(true);
                }
            }
        }
        suppressUndoRedo = false;
        updateAllHighlights();
    }

    private void selectCell(int row, int col) {
        selectedRow = row;
        selectedCol = col;
        cells[row][col].requestFocus();
        updateAllHighlights();
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Keyboard handling
    // ═════════════════════════════════════════════════════════════════════════

    /**
     * Consumes KEY_TYPED events for digit characters so that the TextField's
     * built-in editing pipeline never processes them a second time after our
     * KEY_PRESSED handler has already set the cell text.
     */
    private void consumeTypedDigits(KeyEvent e) {
        if (isVisualizerRunning) { e.consume(); return; }
        if (selectedRow < 0 || selectedCol < 0) return;
        String ch = e.getCharacter();
        if (ch != null && ch.matches("[1-9]")) e.consume();
    }

    private void handleKeyPress(KeyEvent e) {
        // Block all key input while the visualiser is animating
        if (isVisualizerRunning) { e.consume(); return; }

        int r = selectedRow, c = selectedCol;
        if (r < 0 || c < 0) return;

        switch (e.getCode()) {
            case UP    -> { if (r > 0) selectCell(r - 1, c); e.consume(); }
            case DOWN  -> { if (r < 8) selectCell(r + 1, c); e.consume(); }
            case LEFT  -> { if (c > 0) selectCell(r, c - 1); e.consume(); }
            case RIGHT -> { if (c < 8) selectCell(r, c + 1); e.consume(); }
            case BACK_SPACE, DELETE -> {
                if (!isGiven[r][c]) cells[r][c].setText("");
                e.consume();
            }
            case Z -> { if (e.isControlDown()) { undo(); e.consume(); } }
            case Y -> { if (e.isControlDown()) { redo(); e.consume(); } }
            default -> {
                int digit = codeToDigit(e.getCode());
                if (digit > 0 && !isGiven[r][c]) {
                    // setText triggers the text listener which records the move
                    cells[r][c].setText(String.valueOf(digit));
                    e.consume();
                }
            }
        }
    }

    private static int codeToDigit(KeyCode code) {
        return switch (code) {
            case DIGIT1, NUMPAD1 -> 1;
            case DIGIT2, NUMPAD2 -> 2;
            case DIGIT3, NUMPAD3 -> 3;
            case DIGIT4, NUMPAD4 -> 4;
            case DIGIT5, NUMPAD5 -> 5;
            case DIGIT6, NUMPAD6 -> 6;
            case DIGIT7, NUMPAD7 -> 7;
            case DIGIT8, NUMPAD8 -> 8;
            case DIGIT9, NUMPAD9 -> 9;
            default -> 0;
        };
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Cell highlighting
    // ═════════════════════════════════════════════════════════════════════════

    private void updateAllHighlights() {
        for (int r = 0; r < SIZE; r++)
            for (int c = 0; c < SIZE; c++)
                updateCellStyle(r, c);
    }

    /**
     * Rebuilds the CSS class list for one cell.  CSS rule ordering in the
     * theme files ensures the right background wins when multiple classes apply.
     * Priority (lowest → highest background): base → given → related
     *   → same-value → selected.
     * Error only changes text colour and never overrides the background.
     */
    private void updateCellStyle(int row, int col) {
        TextField    cell    = cells[row][col];
        List<String> classes = new ArrayList<>();
        classes.add("sudoku-cell");

        if (isGiven[row][col]) classes.add("sudoku-given");

        if (selectedRow >= 0 && selectedCol >= 0) {
            if (row == selectedRow && col == selectedCol) {
                classes.add("sudoku-selected");
            } else {
                boolean related = (row == selectedRow)
                        || (col == selectedCol)
                        || (row / 3 == selectedRow / 3 && col / 3 == selectedCol / 3);
                if (related) classes.add("sudoku-related");

                // Highlight every other cell that shows the same digit
                String selText  = cells[selectedRow][selectedCol].getText();
                String cellText = cell.getText();
                if (!selText.isEmpty() && selText.equals(cellText))
                    classes.add("sudoku-same-value");
            }
        }

        // Instant conflict detection: text turns the error colour
        if (!cell.getText().isEmpty() && hasConflict(row, col))
            classes.add("sudoku-error");

        cell.getStyleClass().setAll(classes);
    }

    /**
     * Returns {@code true} when the cell's current digit clashes with another
     * cell in the same row, column, or 3×3 box.
     */
    private boolean hasConflict(int row, int col) {
        String val = cells[row][col].getText();
        if (val.isEmpty()) return false;

        for (int c = 0; c < SIZE; c++)
            if (c != col && val.equals(cells[row][c].getText())) return true;
        for (int r = 0; r < SIZE; r++)
            if (r != row && val.equals(cells[r][col].getText())) return true;

        int br = (row / 3) * 3, bc = (col / 3) * 3;
        for (int r = br; r < br + 3; r++)
            for (int c = bc; c < bc + 3; c++)
                if ((r != row || c != col) && val.equals(cells[r][c].getText())) return true;

        return false;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Solution check & instant solve
    // ═════════════════════════════════════════════════════════════════════════

    private void checkSolution() {
        if (inputMode) { setStatus("Confirm your puzzle first."); return; }

        if (new SudokuSolver().checksolution(getUserBoard())) {
            stopTimer();
            boolean newBest = bestScores.updateIfBest(currentDifficulty.name(), elapsedSeconds);
            updateBestScoreLabel();
            GameState.delete();
            resumeButton.setDisable(true);
            String msg = "🎉 Puzzle solved in " + formatTime(elapsedSeconds) + "!";
            if (newBest) msg += "\n⭐ New personal best!";
            showAlert("Congratulations!", msg);
        } else {
            updateAllHighlights();
            setStatus("Conflicts found or cells still empty — keep going!");
        }
    }

    private void solvePuzzle() {
        if (isVisualizerRunning) { setStatus("Stop the visualiser first."); return; }
        if (inputMode)           { setStatus("Confirm your puzzle first."); return; }

        int[][] toSolve = copyBoard(puzzleBoard);
        if (!new SudokuSolver().solveSudoku(toSolve)) {
            showAlert("No Solution", "This puzzle cannot be solved.");
            return;
        }

        stopTimer();
        suppressUndoRedo = true;
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                cells[r][c].setText(String.valueOf(toSolve[r][c]));
                isGiven[r][c] = true;
                cells[r][c].setEditable(false);
            }
        }
        suppressUndoRedo = false;
        selectedRow = -1;
        selectedCol = -1;
        updateAllHighlights();
        setStatus("Solved instantly! ⚡");
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Step-by-step visualiser
    // ═════════════════════════════════════════════════════════════════════════

    private void toggleVisualize() {
        if (isVisualizerRunning) {
            stopVisualizer();
            visualizeButton.setText("▶ Visualize");
        } else {
            visualizeButton.setText("⏹ Stop");
            startVisualizer();
        }
    }

    private void startVisualizer() {
        if (isVisualizerRunning) return;
        if (inputMode) { setStatus("Confirm your puzzle first."); return; }

        // Save the user's current progress so Stop can restore it
        savedUserBoard      = getUserBoard();
        isVisualizerRunning = true;
        stopTimer();

        // Reset non-given cells for a clean animation start
        suppressUndoRedo = true;
        for (int r = 0; r < SIZE; r++)
            for (int c = 0; c < SIZE; c++)
                if (!isGiven[r][c]) {
                    cells[r][c].setText("");
                    cells[r][c].getStyleClass().setAll("sudoku-cell");
                }
        suppressUndoRedo = false;

        // Collect every placement and backtrack into a step list
        int[][]     toSolve = copyBoard(puzzleBoard);
        List<int[]> steps   = new ArrayList<>();
        new SudokuSolver().solveWithSteps(toSolve, steps);

        if (steps.isEmpty()) {
            restoreAfterVisualizer();
            setStatus("Nothing to visualise — puzzle already complete.");
            return;
        }

        // Sub-sample to at most 2 000 display frames so even very hard puzzles
        // finish in a reasonable wall-clock time (~24 s at 12 ms / frame).
        List<int[]> display = steps.size() > 2000 ? sampleSteps(steps, 2000) : steps;
        final long  stepMs  = 12L;

        visualizerTimeline = new Timeline();

        for (int i = 0; i < display.size(); i++) {
            final int[] step  = display.get(i);
            final long  delay = stepMs * (i + 1);
            visualizerTimeline.getKeyFrames().add(
                new KeyFrame(Duration.millis(delay), e -> {
                    if (!isGiven[step[0]][step[1]]) {
                        boolean forward = (step[2] > 0);
                        cells[step[0]][step[1]].setText(
                            forward ? String.valueOf(step[2]) : "");
                        cells[step[0]][step[1]].getStyleClass().setAll(
                            "sudoku-cell",
                            forward ? "sudoku-visualizer-forward"
                                    : "sudoku-visualizer-backtrack");
                    }
                }));
        }

        // Final frame: show the completed solution
        visualizerTimeline.getKeyFrames().add(
            new KeyFrame(Duration.millis(stepMs * (display.size() + 1)), e -> {
                suppressUndoRedo = true;
                for (int r = 0; r < SIZE; r++)
                    for (int c = 0; c < SIZE; c++) {
                        cells[r][c].setText(String.valueOf(solutionBoard[r][c]));
                        cells[r][c].getStyleClass().setAll("sudoku-cell", "sudoku-given");
                    }
                suppressUndoRedo    = false;
                isVisualizerRunning = false;
                savedUserBoard      = null;
                visualizeButton.setText("▶ Visualize");
                setStatus(String.format(
                    "Visualisation complete! (%,d total solver steps)", steps.size()));
            }));

        visualizerTimeline.play();
        setStatus(String.format(
            "Visualising solver… (%,d steps — showing %,d frames at 12 ms each)",
            steps.size(), display.size()));
    }

    private void stopVisualizer() {
        if (visualizerTimeline != null) {
            visualizerTimeline.stop();
            visualizerTimeline = null;
        }
        isVisualizerRunning = false;
        restoreAfterVisualizer();
    }

    /** Puts the board back to the user's state from before visualisation. */
    private void restoreAfterVisualizer() {
        if (savedUserBoard != null) {
            suppressUndoRedo = true;
            for (int r = 0; r < SIZE; r++)
                for (int c = 0; c < SIZE; c++)
                    if (!isGiven[r][c]) {
                        int v = savedUserBoard[r][c];
                        cells[r][c].setText(v == 0 ? "" : String.valueOf(v));
                    }
            suppressUndoRedo = false;
            savedUserBoard   = null;
        }
        updateAllHighlights();
        startTimer();
        setStatus("Visualisation stopped.");
    }

    /**
     * Uniformly sub-samples {@code steps} to at most {@code max} entries,
     * always including the very last step.
     */
    private static List<int[]> sampleSteps(List<int[]> steps, int max) {
        List<int[]> out   = new ArrayList<>(max + 1);
        double      ratio = (double) steps.size() / max;
        for (int i = 0; i < max; i++)
            out.add(steps.get((int) (i * ratio)));
        out.add(steps.get(steps.size() - 1));
        return out;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Hints
    // ═════════════════════════════════════════════════════════════════════════

    /**
     * Basic hint — fills the correct answer into the selected cell.
     * The action is undoable because {@code setText} triggers the text listener.
     */
    private void giveBasicHint() {
        if (inputMode)           { setStatus("Finish input mode first.");   return; }
        if (isVisualizerRunning) { setStatus("Stop the visualiser first."); return; }
        if (selectedRow < 0)     { setStatus("Select a cell first!");       return; }
        if (isGiven[selectedRow][selectedCol]) {
            setStatus("That cell is already a given — pick an empty one."); return;
        }
        int correct = solutionBoard[selectedRow][selectedCol];
        cells[selectedRow][selectedCol].setText(String.valueOf(correct));
        setStatus("Hint: the correct value here is " + correct + ".");
    }

    /**
     * Advanced hint — locates the most-constrained empty cell and highlights
     * it in green without revealing the answer.
     *
     * <p>Strategy:
     * <ol>
     *   <li>Look for a <em>naked single</em> (exactly one legal candidate).
     *   <li>Fall back to the cell with the fewest remaining candidates.
     * </ol>
     */
    private void giveAdvancedHint() {
        if (inputMode)           { setStatus("Finish input mode first.");   return; }
        if (isVisualizerRunning) { setStatus("Stop the visualiser first."); return; }

        int[][] current = getUserBoard();

        // Phase 1: naked single
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                if (!isGiven[r][c] && current[r][c] == 0) {
                    List<Integer> cands = getCandidates(current, r, c);
                    if (cands.size() == 1) {
                        selectCell(r, c);
                        cells[r][c].getStyleClass().add("sudoku-hint");
                        setStatus(String.format(
                            "💡 Row %d, Col %d has exactly one possible value — try it!",
                            r + 1, c + 1));
                        return;
                    }
                }
            }
        }

        // Phase 2: cell with fewest candidates
        int bestCount = Integer.MAX_VALUE, hr = -1, hc = -1;
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                if (!isGiven[r][c] && current[r][c] == 0) {
                    int n = getCandidates(current, r, c).size();
                    if (n > 0 && n < bestCount) {
                        bestCount = n; hr = r; hc = c;
                    }
                }
            }
        }

        if (hr >= 0) {
            selectCell(hr, hc);
            cells[hr][hc].getStyleClass().add("sudoku-hint");
            setStatus(String.format(
                "💡 Look at row %d, col %d — only %d possibilities remain.",
                hr + 1, hc + 1, bestCount));
        } else {
            setStatus("The board looks complete! Click ✓ Check to verify.");
        }
    }

    /** Returns every legal digit for cell {@code (row,col)} given {@code board}. */
    private List<Integer> getCandidates(int[][] board, int row, int col) {
        SudokuSolver  solver = new SudokuSolver();
        List<Integer> cands  = new ArrayList<>();
        for (int n = 1; n <= SIZE; n++)
            if (solver.isValidPlacement(board, row, col, n))
                cands.add(n);
        return cands;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Undo / Redo
    // ═════════════════════════════════════════════════════════════════════════

    private void undo() {
        if (undoStack.isEmpty()) return;
        Move m = undoStack.pop();
        suppressUndoRedo = true;
        cells[m.row][m.col].setText(m.oldValue == 0 ? "" : String.valueOf(m.oldValue));
        suppressUndoRedo = false;
        redoStack.push(m);
        undoButton.setDisable(undoStack.isEmpty());
        redoButton.setDisable(false);
        updateAllHighlights();
        setStatus("Undone.");
    }

    private void redo() {
        if (redoStack.isEmpty()) return;
        Move m = redoStack.pop();
        suppressUndoRedo = true;
        cells[m.row][m.col].setText(m.newValue == 0 ? "" : String.valueOf(m.newValue));
        suppressUndoRedo = false;
        undoStack.push(m);
        undoButton.setDisable(false);
        redoButton.setDisable(redoStack.isEmpty());
        updateAllHighlights();
        setStatus("Redone.");
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Save / Resume
    // ═════════════════════════════════════════════════════════════════════════

    private void saveGame() {
        if (inputMode) { setStatus("Cannot save while in Input Mode."); return; }
        try {
            GameState state      = new GameState();
            state.puzzle         = copyBoard(puzzleBoard);
            state.current        = getUserBoard();
            state.solution       = copyBoard(solutionBoard);
            state.difficulty     = currentDifficulty.name();
            state.elapsedSeconds = elapsedSeconds;
            GameState.save(state);
            resumeButton.setDisable(false);
            setStatus("Game saved! ✓");
        } catch (Exception ex) {
            setStatus("Save failed: " + ex.getMessage());
        }
    }

    private void resumeGame() {
        try {
            GameState state = GameState.load();
            if (state == null) { setStatus("No saved game found."); return; }

            if (isVisualizerRunning) stopVisualizer();
            stopTimer();

            currentDifficulty = Difficulty.valueOf(state.difficulty);
            elapsedSeconds    = state.elapsedSeconds;
            inputMode         = false;
            inputModeButton.setText("✏ Input Mode");
            timerLabel.setText("⏱  " + formatTime(elapsedSeconds));

            undoStack.clear(); redoStack.clear();
            undoButton.setDisable(true); redoButton.setDisable(true);

            suppressUndoRedo = true;
            puzzleBoard   = copyBoard(state.puzzle);
            solutionBoard = copyBoard(state.solution);

            for (int r = 0; r < SIZE; r++) {
                for (int c = 0; c < SIZE; c++) {
                    int puzzleVal  = state.puzzle[r][c];
                    int currentVal = state.current[r][c];
                    if (puzzleVal != 0) {
                        isGiven[r][c] = true;
                        cells[r][c].setText(String.valueOf(puzzleVal));
                        cells[r][c].setEditable(false);
                    } else {
                        isGiven[r][c] = false;
                        cells[r][c].setEditable(true);
                        cells[r][c].setText(currentVal == 0 ? "" : String.valueOf(currentVal));
                    }
                }
            }
            suppressUndoRedo = false;

            selectedRow = -1; selectedCol = -1;
            updateDiffButtonStyles();
            updateBestScoreLabel();
            updateAllHighlights();
            startTimer();
            setStatus("Game resumed! Welcome back.");
        } catch (Exception ex) {
            setStatus("Resume failed: " + ex.getMessage());
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Custom puzzle input mode
    // ═════════════════════════════════════════════════════════════════════════

    private void toggleInputMode() {
        if (isVisualizerRunning) { setStatus("Stop the visualiser first."); return; }

        if (!inputMode) {
            // ── Enter input mode ──────────────────────────────────────────
            inputMode = true;
            stopTimer();
            inputModeButton.setText("✓ Confirm Puzzle");

            suppressUndoRedo = true;
            for (int r = 0; r < SIZE; r++)
                for (int c = 0; c < SIZE; c++) {
                    isGiven[r][c] = false;
                    cells[r][c].setEditable(true);
                    cells[r][c].setText("");
                }
            suppressUndoRedo = false;
            puzzleBoard = new int[SIZE][SIZE];

            undoStack.clear(); redoStack.clear();
            undoButton.setDisable(true); redoButton.setDisable(true);
            updateAllHighlights();
            setStatus("Input Mode: type your puzzle, then click \"Confirm Puzzle\".");

        } else {
            // ── Confirm input ─────────────────────────────────────────────
            int[][] inputPuzzle = getUserBoard();

            // Validate: the puzzle must have at least one solution
            int[][] toSolve = copyBoard(inputPuzzle);
            if (!new SudokuSolver().solveSudoku(toSolve)) {
                setStatus("⚠  No valid solution — please check your input.");
                return; // stay in input mode so the user can fix the puzzle
            }

            inputMode = false;
            inputModeButton.setText("✏ Input Mode");
            puzzleBoard   = copyBoard(inputPuzzle);
            solutionBoard = toSolve;
            elapsedSeconds = 0;
            timerLabel.setText("⏱  00:00");

            suppressUndoRedo = true;
            for (int r = 0; r < SIZE; r++)
                for (int c = 0; c < SIZE; c++) {
                    if (inputPuzzle[r][c] != 0) {
                        isGiven[r][c] = true;
                        cells[r][c].setEditable(false);
                    } else {
                        isGiven[r][c] = false;
                        cells[r][c].setEditable(true);
                    }
                }
            suppressUndoRedo = false;
            updateAllHighlights();
            startTimer();
            setStatus("Custom puzzle confirmed — Good luck!");
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Timer
    // ═════════════════════════════════════════════════════════════════════════

    private void startTimer() {
        if (gameTimer != null) gameTimer.stop();
        gameTimer = new Timeline(new KeyFrame(Duration.seconds(1), e -> {
            elapsedSeconds++;
            timerLabel.setText("⏱  " + formatTime(elapsedSeconds));
        }));
        gameTimer.setCycleCount(Timeline.INDEFINITE);
        gameTimer.play();
    }

    private void stopTimer() {
        if (gameTimer != null) gameTimer.stop();
    }

    private String formatTime(long secs) {
        return String.format("%02d:%02d", secs / 60, secs % 60);
    }

    private void updateBestScoreLabel() {
        bestScoreLabel.setText(
            "Best (" + currentDifficulty.label + "): "
            + bestScores.getFormattedBest(currentDifficulty.name()));
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Theme
    // ═════════════════════════════════════════════════════════════════════════

    private void toggleTheme() {
        darkMode = !darkMode;
        applyTheme();
        themeToggle.setText(darkMode ? "☀  Light" : "🌙  Dark");
    }

    private void applyTheme() {
        scene.getStylesheets().clear();
        String cssFile = darkMode ? "dark-theme.css" : "light-theme.css";
        var    url     = getClass().getResource(cssFile);
        if (url != null) scene.getStylesheets().add(url.toExternalForm());
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Difficulty button styling
    // ═════════════════════════════════════════════════════════════════════════

    private void updateDiffButtonStyles() {
        for (int i = 0; i < Difficulty.values().length; i++) {
            Button btn = diffButtons[i];
            if (Difficulty.values()[i] == currentDifficulty)
                btn.getStyleClass().add("diff-active");
            else
                btn.getStyleClass().remove("diff-active");
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Helpers
    // ═════════════════════════════════════════════════════════════════════════

    private int[][] getUserBoard() {
        int[][] board = new int[SIZE][SIZE];
        for (int r = 0; r < SIZE; r++)
            for (int c = 0; c < SIZE; c++) {
                String t = cells[r][c].getText();
                board[r][c] = t.isEmpty() ? 0 : Integer.parseInt(t);
            }
        return board;
    }

    private static int[][] copyBoard(int[][] src) {
        int[][] copy = new int[src.length][];
        for (int r = 0; r < src.length; r++)
            copy[r] = Arrays.copyOf(src[r], src[r].length);
        return copy;
    }

    private void setStatus(String msg) {
        statusLabel.setText(msg);
    }

    private void showAlert(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }
}
