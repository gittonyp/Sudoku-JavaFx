package com.example.sudoku;

import javafx.animation.*;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.util.*;

/**
 * SudokuGameUi – complete redesign.
 *
 * Key fixes / additions vs. previous version
 * ───────────────────────────────────────────
 * 1. Board borders fixed – flat 9×9 GridPane with per-cell inline border
 *    styles; no nested-GridPane background trick (which was unreliable).
 * 2. Advanced hint fixed – hintRow / hintCol fields are tracked and included
 *    inside updateCellStyle(), so the highlight survives repeated
 *    updateAllHighlights() calls.
 * 3. Basic hint removed.
 * 4. Homepage – landing screen with difficulty cards that show best times.
 * 5. Game UI redesign – cleaner header, side numpad, 2-row action buttons.
 */
public class SudokuGameUi extends Application {

    // ── Constants ────────────────────────────────────────────────────────────
    private static final int SIZE      = 9;
    private static final int CELL_SIZE = 52;   // px per cell

    // ── Difficulty ───────────────────────────────────────────────────────────
    enum Difficulty {
        EASY  ("Easy",   30, "🟢"),
        MEDIUM("Medium", 40, "🟡"),
        HARD  ("Hard",   50, "🟠"),
        EXPERT("Expert", 60, "🔴");

        final String label, icon;
        final int    removals;
        Difficulty(String label, int removals, String icon) {
            this.label = label; this.removals = removals; this.icon = icon;
        }
    }

    // ── Board state ──────────────────────────────────────────────────────────
    private final TextField[][] cells   = new TextField[SIZE][SIZE];
    private final boolean[][]   isGiven = new boolean[SIZE][SIZE];
    private int[][] puzzleBoard   = new int[SIZE][SIZE];
    private int[][] solutionBoard = new int[SIZE][SIZE];

    // ── Interaction state ────────────────────────────────────────────────────
    private int     selectedRow = -1, selectedCol = -1;
    /**
     * hintRow/hintCol: the cell currently highlighted by the advanced-hint.
     * Stored as fields so updateCellStyle() can include "sudoku-hint" on every
     * highlight refresh — unlike a one-shot getStyleClass().add() which gets
     * wiped the next time setAll() runs.
     */
    private int     hintRow     = -1, hintCol     = -1;
    private boolean darkMode        = false;
    private boolean inputMode       = false;
    /**
     * Set to true around any bulk setText() call (populate, undo, redo, solve,
     * visualiser, resume…) so the text listener skips undo-stack recording.
     */
    private boolean suppressUndoRedo = false;

    // ── Undo / Redo ──────────────────────────────────────────────────────────
    private final Deque<Move> undoStack = new ArrayDeque<>();
    private final Deque<Move> redoStack = new ArrayDeque<>();

    // ── Timer ────────────────────────────────────────────────────────────────
    private Timeline gameTimer;
    private long     elapsedSeconds = 0;

    // ── Visualiser ───────────────────────────────────────────────────────────
    private Timeline visualizerTimeline;
    private boolean  isVisualizerRunning = false;
    private int[][]  savedUserBoard;

    // ── Persistence ──────────────────────────────────────────────────────────
    private final BestScores bestScores        = new BestScores();
    private       Difficulty currentDifficulty = Difficulty.EASY;

    // ── Scenes ───────────────────────────────────────────────────────────────
    private Stage stage;
    private Scene homeScene, gameScene;

    // ── Game-screen UI refs ──────────────────────────────────────────────────
    private GridPane outerGrid;
    private Label    timerLabel, bestScoreLabel, statusLabel, difficultyBadge;
    private Button   undoButton, redoButton, visualizeButton, inputModeButton, resumeButton;
    private Button   themeToggle;

    // ── Home-screen UI refs ──────────────────────────────────────────────────
    private Button   homeResumeButton, homeThemeToggle;
    private final Label[] homeBestLabels = new Label[Difficulty.values().length];

    // ═════════════════════════════════════════════════════════════════════════
    // Application entry-point
    // ═════════════════════════════════════════════════════════════════════════

    @Override
    public void start(Stage stage) {
        this.stage = stage;

        // Build game UI first — this initialises cells[][] and all button fields
        // so that references from cell text-listeners are always non-null.
        Parent gameRoot = buildGameUI();
        Parent homeRoot = buildHomeUI();

        homeScene = new Scene(homeRoot);
        gameScene = new Scene(gameRoot);

        applyThemeToScene(homeScene);
        applyThemeToScene(gameScene);

        // Key filters only on the game scene
        gameScene.addEventFilter(KeyEvent.KEY_TYPED,   this::consumeTypedDigits);
        gameScene.addEventFilter(KeyEvent.KEY_PRESSED, this::handleKeyPress);

        stage.setTitle("Sudoku");
        stage.setResizable(false);
        stage.setScene(homeScene);
        stage.show();
    }

    public static void main(String[] args) { launch(); }

    // ── Scene navigation ─────────────────────────────────────────────────────

    /** Start a fresh game with the chosen difficulty and switch to the game screen. */
    private void goToGame(Difficulty d) {
        currentDifficulty = d;
        startNewGame(d);
        stage.setScene(gameScene);
    }

    /** Switch to game screen and resume the saved game on the next FX pulse. */
    private void goToGameResume() {
        stage.setScene(gameScene);
        Platform.runLater(this::resumeGame);
    }

    /** Switch to game screen and immediately open a blank board in input mode. */
    private void goToGameCustom() {
        stage.setScene(gameScene);
        Platform.runLater(() -> {
            stopTimer();
            elapsedSeconds = 0;
            selectedRow = -1; selectedCol = -1;
            hintRow     = -1; hintCol     = -1;
            undoStack.clear(); redoStack.clear();
            undoButton.setDisable(true);
            redoButton.setDisable(true);
            inputMode = false;                   // ensure enterInputMode() takes effect
            inputModeButton.setText("✏ Input");
            timerLabel.setText("⏱  00:00");
            enterInputMode();
        });
    }

    /** Return to home screen, stopping any running game activity first. */
    private void goToHome() {
        if (isVisualizerRunning) stopVisualizer();
        stopTimer();
        refreshHomeScores();
        stage.setScene(homeScene);
    }

    /** Refresh the best-time labels and resume-button state on the home screen. */
    private void refreshHomeScores() {
        for (int i = 0; i < Difficulty.values().length; i++) {
            String best = bestScores.getFormattedBest(Difficulty.values()[i].name());
            if (homeBestLabels[i] != null)
                homeBestLabels[i].setText("Best: " + best);
        }
        if (homeResumeButton != null)
            homeResumeButton.setDisable(!GameState.hasSave());
    }

    // ═════════════════════════════════════════════════════════════════════════
    // HOME SCREEN
    // ═════════════════════════════════════════════════════════════════════════

    private Parent buildHomeUI() {

        // ── Title ────────────────────────────────────────────────────────────
        Label emoji    = new Label("🧩");
        emoji.setStyle("-fx-font-size: 50px;");

        Label title = new Label("SUDOKU");
        title.getStyleClass().add("home-title");

        Label subtitle = new Label("Logic · Patience · Victory");
        subtitle.getStyleClass().add("home-subtitle");

        VBox titleBox = new VBox(6, emoji, title, subtitle);
        titleBox.setAlignment(Pos.CENTER);

        // ── 2 × 2 difficulty card grid ───────────────────────────────────────
        GridPane cardGrid = new GridPane();
        cardGrid.setHgap(16);
        cardGrid.setVgap(16);
        cardGrid.setAlignment(Pos.CENTER);

        Difficulty[] diffs = Difficulty.values();
        for (int i = 0; i < diffs.length; i++)
            cardGrid.add(buildDiffCard(i), i % 2, i / 2);

        // ── Action buttons ───────────────────────────────────────────────────
        homeResumeButton = new Button("📂   Resume Saved Game");
        homeResumeButton.getStyleClass().addAll("home-btn", "home-resume-btn");
        homeResumeButton.setMaxWidth(Double.MAX_VALUE);
        homeResumeButton.setDisable(!GameState.hasSave());
        homeResumeButton.setOnAction(e -> goToGameResume());

        Button customBtn = new Button("✏   Enter Custom Puzzle");
        customBtn.getStyleClass().addAll("home-btn", "home-custom-btn");
        customBtn.setMaxWidth(Double.MAX_VALUE);
        customBtn.setOnAction(e -> goToGameCustom());

        VBox actionBox = new VBox(10, homeResumeButton, customBtn);
        actionBox.setAlignment(Pos.CENTER);
        actionBox.setMaxWidth(340);

        // ── Theme toggle ─────────────────────────────────────────────────────
        homeThemeToggle = new Button("🌙   Dark Mode");
        homeThemeToggle.getStyleClass().add("home-theme-btn");
        homeThemeToggle.setOnAction(e -> toggleTheme());

        HBox bottomBar = new HBox(homeThemeToggle);
        bottomBar.setAlignment(Pos.CENTER_RIGHT);

        // ── Root ─────────────────────────────────────────────────────────────
        VBox root = new VBox(28, titleBox, cardGrid, actionBox, bottomBar);
        root.setAlignment(Pos.CENTER);
        root.setPadding(new Insets(40, 44, 30, 44));
        root.getStyleClass().add("home-root");
        return root;
    }

    /** Builds one difficulty selection card. */
    private VBox buildDiffCard(int index) {
        Difficulty d = Difficulty.values()[index];

        Label icon  = new Label(d.icon);
        icon.setStyle("-fx-font-size: 28px;");

        Label name  = new Label(d.label);
        name.getStyleClass().add("diff-card-name");

        Label cells = new Label(d.removals + " cells hidden");
        cells.getStyleClass().add("diff-card-info");

        Label best  = new Label("Best: " + bestScores.getFormattedBest(d.name()));
        best.getStyleClass().add("diff-card-best");
        homeBestLabels[index] = best;

        VBox card = new VBox(5, icon, name, cells, best);
        card.getStyleClass().add("diff-card");
        card.setPrefWidth(215);
        card.setAlignment(Pos.CENTER_LEFT);
        card.setOnMouseClicked(e -> goToGame(d));
        return card;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // GAME SCREEN
    // ═════════════════════════════════════════════════════════════════════════

    /**
     * Builds the complete game UI.
     *
     * ORDER MATTERS:
     *   1. initGameButtons() — creates undoButton / redoButton / … fields
     *   2. buildBoard()      — creates cells[][] whose text listeners reference
     *                          those button fields
     *   3. remaining layout  — assembles everything into the scene graph
     */
    private Parent buildGameUI() {
        initGameButtons();           // step 1
        buildBoard();                // step 2

        HBox header   = buildGameHeader();
        VBox numpad   = buildNumpad();
        VBox controls = buildGameControlsPanel();

        HBox boardArea = new HBox(12, outerGrid, numpad);
        boardArea.setAlignment(Pos.CENTER);
        boardArea.setPadding(new Insets(14, 16, 8, 16));

        VBox root = new VBox(0, header, boardArea, controls);
        root.getStyleClass().add("game-root");
        return root;
    }

    // ── Game header ───────────────────────────────────────────────────────────

    private HBox buildGameHeader() {
        Button backBtn = new Button("← Back");
        backBtn.getStyleClass().addAll("control-button", "back-btn");
        backBtn.setOnAction(e -> goToHome());

        Label title = new Label("SUDOKU");
        title.getStyleClass().add("game-header-title");

        difficultyBadge = new Label("EASY");
        difficultyBadge.getStyleClass().add("diff-badge");

        HBox leftBox = new HBox(10, backBtn, title, difficultyBadge);
        leftBox.setAlignment(Pos.CENTER_LEFT);

        timerLabel = new Label("⏱  00:00");
        timerLabel.getStyleClass().add("timer-label");

        bestScoreLabel = new Label("Best: --:--");
        bestScoreLabel.getStyleClass().add("best-score-label");

        VBox timerBox = new VBox(2, timerLabel, bestScoreLabel);
        timerBox.setAlignment(Pos.CENTER);

        themeToggle = new Button("🌙");
        themeToggle.getStyleClass().addAll("control-button", "theme-btn");
        themeToggle.setOnAction(e -> toggleTheme());

        HBox rightBox = new HBox(12, timerBox, themeToggle);
        rightBox.setAlignment(Pos.CENTER_RIGHT);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox header = new HBox(10, leftBox, spacer, rightBox);
        header.setAlignment(Pos.CENTER);
        header.setPadding(new Insets(10, 16, 10, 16));
        header.getStyleClass().add("game-header");
        return header;
    }

    // ── Board ─────────────────────────────────────────────────────────────────
    //
    // Flat 9×9 GridPane (no nested sub-grids).
    // Each cell carries an INLINE STYLE that sets its four border widths and
    // colour based on its position, giving the classic thick-box / thin-cell look:
    //
    //   top    = 3 px  when r % 3 == 0  (box-row boundary + outer top)
    //            1 px  otherwise
    //   bottom = 3 px  when r == 8      (outer bottom edge)
    //            0 px  otherwise  (the next row's top border provides the line)
    //   left   = 3 px  when c % 3 == 0  (box-col boundary + outer left)
    //            1 px  otherwise
    //   right  = 3 px  when c == 8      (outer right edge)
    //            0 px  otherwise  (the next col's left border provides the line)

    private void buildBoard() {
        outerGrid = new GridPane();
        outerGrid.setHgap(0);
        outerGrid.setVgap(0);
        outerGrid.setAlignment(Pos.CENTER);

        for (int r = 0; r < SIZE; r++)
            for (int c = 0; c < SIZE; c++) {
                TextField cell = buildCell(r, c);
                cells[r][c] = cell;
                outerGrid.add(cell, c, r);
            }
        applyCellBorderStyles();
    }

    private void applyCellBorderStyles() {
        String color = darkMode ? "#a6e3a1" : "#ff9800"; // Bright orange grid lines
        for (int r = 0; r < SIZE; r++)
            for (int c = 0; c < SIZE; c++)
                cells[r][c].setStyle(makeBorderStyle(r, c, color));
    }

    private String makeBorderStyle(int r, int c, String color) {
        int top    = (r % 3 == 0) ? 3 : 1;
        int bottom = (r == 8)     ? 3 : 0;
        int left   = (c % 3 == 0) ? 3 : 1;
        int right  = (c == 8)     ? 3 : 0;
        // JavaFX border-width order: top right bottom left
        return String.format(
            "-fx-border-color: %s; -fx-border-width: %d %d %d %d;",
            color, top, right, bottom, left);
    }

    // ── Cell factory ─────────────────────────────────────────────────────────

    private TextField buildCell(int row, int col) {
        TextField cell = new TextField();
        cell.setPrefSize(CELL_SIZE, CELL_SIZE);
        cell.setMinSize(CELL_SIZE, CELL_SIZE);
        cell.setMaxSize(CELL_SIZE, CELL_SIZE);
        cell.setAlignment(Pos.CENTER);
        cell.getStyleClass().add("sudoku-cell");

        // Accept only a single digit 1-9 via the keyboard / paste.
        // Programmatic setText() bypasses the formatter (intentional).
        cell.setTextFormatter(new TextFormatter<>(change -> {
            if (change.getControlNewText().matches("[1-9]?")) return change;
            return null;
        }));

        // Select-all on focus so the next keystroke replaces rather than appends
        cell.focusedProperty().addListener((obs, was, isFocused) -> {
            if (isFocused && !isVisualizerRunning) {
                Platform.runLater(cell::selectAll);
                if (selectedRow != row || selectedCol != col) {
                    selectedRow = row;
                    selectedCol = col;
                    updateAllHighlights();
                }
            }
        });

        cell.setOnMouseClicked(e -> {
            if (!isVisualizerRunning) selectCell(row, col);
        });

        // Text-change listener ─────────────────────────────────────────────
        // undoButton / redoButton are initialised in initGameButtons() which
        // is called before buildBoard() in buildGameUI(), so they are always
        // non-null by the time a user can type anything.
        cell.textProperty().addListener((obs, oldText, newText) -> {
            if (suppressUndoRedo || isGiven[row][col] || isVisualizerRunning) return;

            int oldVal = oldText.isEmpty() ? 0 : Integer.parseInt(oldText);
            int newVal = newText.isEmpty() ? 0 : Integer.parseInt(newText);
            if (oldVal == newVal) return;

            // Any user input clears the pending hint highlight
            hintRow = -1;
            hintCol = -1;

            undoStack.push(new Move(row, col, oldVal, newVal));
            redoStack.clear();
            undoButton.setDisable(false);
            redoButton.setDisable(true);
            updateAllHighlights();
        });

        return cell;
    }

    // ── Side numpad ───────────────────────────────────────────────────────────

    private VBox buildNumpad() {
        // Make numpad height match the board height exactly by growing buttons
        // Board height = Σ(cell heights) + Σ(border widths)
        //   = 9*CELL_SIZE + (3 thick-tops × 3px) + (6 thin-tops × 1px) + (1 bottom × 3px)
        //   = 9*CELL_SIZE + 9 + 6 + 3  = 9*52 + 18 = 486 px
        int boardH = SIZE * CELL_SIZE + 18;

        VBox numpad = new VBox(3);
        numpad.setAlignment(Pos.CENTER);
        numpad.setPrefHeight(boardH);

        for (int i = 1; i <= 9; i++) {
            final int digit = i;
            Button btn = new Button(String.valueOf(i));
            btn.getStyleClass().add("numpad-btn");
            btn.setPrefWidth(54);
            btn.setMaxHeight(Double.MAX_VALUE);
            VBox.setVgrow(btn, Priority.ALWAYS);
            btn.setOnAction(e -> inputDigit(digit));
            numpad.getChildren().add(btn);
        }

        Button clearBtn = new Button("✕");
        clearBtn.getStyleClass().addAll("numpad-btn", "numpad-clear");
        clearBtn.setPrefWidth(54);
        clearBtn.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(clearBtn, Priority.ALWAYS);
        clearBtn.setOnAction(e -> inputDigit(0));
        numpad.getChildren().add(clearBtn);

        return numpad;
    }

    /** Routes a digit (1-9) or erase (0) from the numpad or keyboard. */
    private void inputDigit(int digit) {
        if (selectedRow < 0 || selectedCol < 0)       return;
        if (isGiven[selectedRow][selectedCol])          return;
        cells[selectedRow][selectedCol].setText(digit == 0 ? "" : String.valueOf(digit));
    }

    // ── Game controls ─────────────────────────────────────────────────────────

    /**
     * Initialises every Button field referenced by cell text-listeners.
     * MUST be called before buildBoard().
     */
    private void initGameButtons() {
        undoButton = new Button("↩ Undo");
        undoButton.getStyleClass().add("control-button");
        undoButton.setDisable(true);
        undoButton.setOnAction(e -> undo());

        redoButton = new Button("↪ Redo");
        redoButton.getStyleClass().add("control-button");
        redoButton.setDisable(true);
        redoButton.setOnAction(e -> redo());

        visualizeButton = new Button("▶ Visualize");
        visualizeButton.getStyleClass().add("control-button");
        visualizeButton.setOnAction(e -> toggleVisualize());

        inputModeButton = new Button("✏ Input");
        inputModeButton.getStyleClass().add("control-button");
        inputModeButton.setOnAction(e -> toggleInputMode());

        resumeButton = new Button("📂 Resume");
        resumeButton.getStyleClass().add("control-button");
        resumeButton.setDisable(!GameState.hasSave());
        resumeButton.setOnAction(e -> resumeGame());
    }

    private VBox buildGameControlsPanel() {
        // Row 1 ── primary actions
        Button hintBtn = new Button("🔍 Hint");
        hintBtn.getStyleClass().add("control-button");
        hintBtn.setOnAction(e -> giveAdvancedHint());

        Button checkBtn = new Button("✓ Check");
        checkBtn.getStyleClass().add("control-button");
        checkBtn.setOnAction(e -> checkSolution());

        Button solveBtn = new Button("⚡ Solve");
        solveBtn.getStyleClass().add("control-button");
        solveBtn.setOnAction(e -> solvePuzzle());

        HBox row1 = new HBox(8, undoButton, redoButton, hintBtn, checkBtn, solveBtn);
        row1.setAlignment(Pos.CENTER);

        // Row 2 ── secondary actions
        Button newGameBtn = new Button("🎲 New Game");
        newGameBtn.getStyleClass().add("control-button");
        newGameBtn.setOnAction(e -> startNewGame(currentDifficulty));

        Button saveBtn = new Button("💾 Save");
        saveBtn.getStyleClass().add("control-button");
        saveBtn.setOnAction(e -> saveGame());

        HBox row2 = new HBox(8, newGameBtn, inputModeButton, visualizeButton, saveBtn, resumeButton);
        row2.setAlignment(Pos.CENTER);

        statusLabel = new Label(" ");
        statusLabel.getStyleClass().add("status-label");

        VBox panel = new VBox(8, row1, row2, statusLabel);
        panel.setAlignment(Pos.CENTER);
        panel.setPadding(new Insets(10, 16, 16, 16));
        panel.getStyleClass().add("controls-panel");
        return panel;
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
        selectedRow = -1; selectedCol = -1;
        hintRow     = -1; hintCol     = -1;

        undoStack.clear(); redoStack.clear();
        undoButton.setDisable(true);
        redoButton.setDisable(true);
        inputModeButton.setText("✏ Input");
        timerLabel.setText("⏱  00:00");
        difficultyBadge.setText(difficulty.label.toUpperCase());

        Sudoku generator = new Sudoku(difficulty.removals);
        populateBoard(generator.generate());

        updateBestScoreLabel();
        startTimer();
        setStatus("New " + difficulty.label + " game started — Good luck!");
    }

    private void populateBoard(int[][] puzzle) {
        suppressUndoRedo = true;
        puzzleBoard      = copyBoard(puzzle);

        int[][] toSolve = copyBoard(puzzle);
        new SudokuSolver().solveSudoku(toSolve);
        solutionBoard = toSolve;

        for (int r = 0; r < SIZE; r++)
            for (int c = 0; c < SIZE; c++) {
                int val = puzzle[r][c];
                if (val != 0) {
                    isGiven[r][c] = true;
                    cells[r][c].setText(String.valueOf(val));
                    cells[r][c].setEditable(false);
                } else {
                    isGiven[r][c] = false;
                    cells[r][c].setText("");
                    cells[r][c].setEditable(true);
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

    private void consumeTypedDigits(KeyEvent e) {
        if (isVisualizerRunning) { e.consume(); return; }
        if (selectedRow < 0 || selectedCol < 0) return;
        String ch = e.getCharacter();
        // Consume digit KEY_TYPED so TextField doesn't process it twice after
        // our KEY_PRESSED handler has already called setText().
        if (ch != null && ch.matches("[1-9]")) e.consume();
    }

    private void handleKeyPress(KeyEvent e) {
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
                if (digit >= 0 && !isGiven[r][c]) {
                    // setText triggers the text listener which records the move
                    cells[r][c].setText(digit == 0 ? "" : String.valueOf(digit));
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
            default -> -1;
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
     * Rebuilds the CSS style-class list for one cell.
     *
     * CSS priority (later classes in stylesheet win for same property):
     *   sudoku-cell  →  sudoku-given  →  sudoku-related  →  sudoku-same-value
     *   →  sudoku-selected  →  sudoku-hint
     *
     * sudoku-error only overrides text colour; it never fights background rules.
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

                String selText  = cells[selectedRow][selectedCol].getText();
                String cellText = cell.getText();
                if (!selText.isEmpty() && selText.equals(cellText))
                    classes.add("sudoku-same-value");
            }
        }

        if (!cell.getText().isEmpty()) {
            boolean isWrong = false;
            if (!inputMode && solutionBoard != null) {
                isWrong = (Integer.parseInt(cell.getText()) != solutionBoard[row][col]);
            } else {
                isWrong = hasConflict(row, col);
            }
            if (isWrong) classes.add("sudoku-error");
        }

        // ── Advanced-hint highlight ─────────────────────────────────────────
        // Tracked as instance fields so this check always reflects the current
        // hint state, even after repeated updateAllHighlights() calls.
        if (row == hintRow && col == hintCol && !isGiven[row][col])
            classes.add("sudoku-hint");

        cell.getStyleClass().setAll(classes);
        if (row == 0 && col == 0) {
            System.out.println("[DEBUG_SUDOKU] cell[0][0] classes: " + classes);
        }
    }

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
            String msg = "🎉 Solved in " + formatTime(elapsedSeconds) + "!";
            if (newBest) msg += "\n⭐ New personal best!";
            showAlert("Congratulations!", msg);
        } else {
            updateAllHighlights();
            setStatus("Conflicts found or empty cells remain — keep going!");
        }
    }

    private void solvePuzzle() {
        if (isVisualizerRunning) { setStatus("Stop the visualiser first."); return; }
        if (inputMode)           { setStatus("Confirm your puzzle first."); return; }

        int[][] toSolve = copyBoard(puzzleBoard);
        if (!new SudokuSolver().solveSudoku(toSolve)) {
            showAlert("No Solution", "This puzzle has no solution.");
            return;
        }

        stopTimer();
        suppressUndoRedo = true;
        for (int r = 0; r < SIZE; r++)
            for (int c = 0; c < SIZE; c++) {
                cells[r][c].setText(String.valueOf(toSolve[r][c]));
                isGiven[r][c] = true;
                cells[r][c].setEditable(false);
            }
        suppressUndoRedo = false;
        selectedRow = -1; selectedCol = -1;
        hintRow     = -1; hintCol     = -1;
        updateAllHighlights();
        setStatus("Solved instantly! ⚡");
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Visualiser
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

        int[][]     toSolve = copyBoard(puzzleBoard);
        List<int[]> steps   = new ArrayList<>();
        new SudokuSolver().solveWithSteps(toSolve, steps);

        if (steps.isEmpty()) {
            restoreAfterVisualizer();
            setStatus("Nothing to visualise.");
            return;
        }

        // Sub-sample to at most 2 000 display frames so visualisation stays
        // within a sensible wall-clock time (≈24 s at 12 ms / frame)
        List<int[]> display = steps.size() > 2000 ? sampleSteps(steps, 2000) : steps;
        final long  stepMs  = 12L;

        visualizerTimeline = new Timeline();

        for (int i = 0; i < display.size(); i++) {
            final int[] step  = display.get(i);
            final long  delay = stepMs * (i + 1);
            visualizerTimeline.getKeyFrames().add(
                new KeyFrame(Duration.millis(delay), ev -> {
                    if (!isGiven[step[0]][step[1]]) {
                        boolean fwd = step[2] > 0;
                        cells[step[0]][step[1]].setText(fwd ? String.valueOf(step[2]) : "");
                        cells[step[0]][step[1]].getStyleClass().setAll(
                            "sudoku-cell",
                            fwd ? "sudoku-visualizer-forward" : "sudoku-visualizer-backtrack");
                    }
                }));
        }

        // Final frame: show the fully-solved board
        visualizerTimeline.getKeyFrames().add(
            new KeyFrame(Duration.millis(stepMs * (display.size() + 1)), ev -> {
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
                setStatus(String.format("Visualisation complete! (%,d total steps)", steps.size()));
            }));

        visualizerTimeline.play();
        setStatus(String.format(
            "Visualising solver… (%,d steps, showing %,d frames @ 12 ms each)",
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

    private static List<int[]> sampleSteps(List<int[]> steps, int max) {
        List<int[]> out   = new ArrayList<>(max + 1);
        double      ratio = (double) steps.size() / max;
        for (int i = 0; i < max; i++)
            out.add(steps.get((int) (i * ratio)));
        out.add(steps.get(steps.size() - 1));
        return out;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Advanced hint
    // ═════════════════════════════════════════════════════════════════════════

    /**
     * Finds the most-constrained empty cell and highlights it in green WITHOUT
     * revealing the answer.
     *
     * Phase 1 – naked single (exactly one legal candidate): highlight it.
     * Phase 2 – cell with the fewest candidates: highlight it.
     *
     * The result is stored in {@code hintRow} / {@code hintCol} so that
     * {@link #updateCellStyle} can add the "sudoku-hint" class on every
     * subsequent call to {@link #updateAllHighlights()}.  The highlight is
     * cleared automatically when the user types into any cell.
     */
    private void giveAdvancedHint() {
        if (inputMode)           { setStatus("Confirm your puzzle first."); return; }
        if (isVisualizerRunning) { setStatus("Stop the visualiser first."); return; }

        int[][] current = getUserBoard();

        // ── Phase 1: naked single ────────────────────────────────────────────
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                if (!isGiven[r][c] && current[r][c] == 0) {
                    List<Integer> cands = getCandidates(current, r, c);
                    if (cands.size() == 1) {
                        markHintCell(r, c);
                        setStatus(String.format(
                            "💡 Row %d, Col %d has exactly one possible value — try it!",
                            r + 1, c + 1));
                        return;
                    }
                }
            }
        }

        // ── Phase 2: fewest candidates ───────────────────────────────────────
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
            markHintCell(hr, hc);
            setStatus(String.format(
                "💡 Row %d, Col %d has %d possible values — focus here.",
                hr + 1, hc + 1, bestCount));
        } else {
            setStatus("Board looks complete! Click ✓ Check to verify.");
        }
    }

    /**
     * Records the hint cell, moves the selection to it, and triggers a highlight
     * refresh so the green hint colour appears immediately.
     */
    private void markHintCell(int row, int col) {
        hintRow = row;
        hintCol = col;
        // Set selectedRow/Col first so the focus listener won't call
        // updateAllHighlights() a second time (it short-circuits when the
        // selected cell hasn't changed).
        selectedRow = row;
        selectedCol = col;
        cells[row][col].requestFocus();
        // updateCellStyle() for (row,col) will add "sudoku-hint" because
        // hintRow/hintCol now match.
        updateAllHighlights();
    }

    private List<Integer> getCandidates(int[][] board, int row, int col) {
        SudokuSolver  solver = new SudokuSolver();
        List<Integer> out    = new ArrayList<>();
        for (int n = 1; n <= SIZE; n++)
            if (solver.isValidPlacement(board, row, col, n))
                out.add(n);
        return out;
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
            selectedRow = -1; selectedCol = -1;
            hintRow     = -1; hintCol     = -1;

            inputModeButton.setText("✏ Input");
            timerLabel.setText("⏱  " + formatTime(elapsedSeconds));
            difficultyBadge.setText(currentDifficulty.label.toUpperCase());

            undoStack.clear(); redoStack.clear();
            undoButton.setDisable(true);
            redoButton.setDisable(true);

            suppressUndoRedo = true;
            puzzleBoard   = copyBoard(state.puzzle);
            solutionBoard = copyBoard(state.solution);

            for (int r = 0; r < SIZE; r++) {
                for (int c = 0; c < SIZE; c++) {
                    int pv = state.puzzle[r][c], cv = state.current[r][c];
                    if (pv != 0) {
                        isGiven[r][c] = true;
                        cells[r][c].setText(String.valueOf(pv));
                        cells[r][c].setEditable(false);
                    } else {
                        isGiven[r][c] = false;
                        cells[r][c].setEditable(true);
                        cells[r][c].setText(cv == 0 ? "" : String.valueOf(cv));
                    }
                }
            }
            suppressUndoRedo = false;
            updateBestScoreLabel();
            updateAllHighlights();
            startTimer();
            setStatus("Game resumed! Welcome back.");
        } catch (Exception ex) {
            setStatus("Resume failed: " + ex.getMessage());
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Input mode (custom puzzle)
    // ═════════════════════════════════════════════════════════════════════════

    private void toggleInputMode() {
        if (isVisualizerRunning) { setStatus("Stop the visualiser first."); return; }
        if (!inputMode) enterInputMode(); else confirmInputMode();
    }

    private void enterInputMode() {
        inputMode = true;
        stopTimer();
        inputModeButton.setText("✓ Confirm");
        hintRow = -1; hintCol = -1;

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
        undoButton.setDisable(true);
        redoButton.setDisable(true);
        updateAllHighlights();
        setStatus("Input Mode: type your puzzle, then click \"✓ Confirm\".");
    }

    private void confirmInputMode() {
        int[][] inputPuzzle = getUserBoard();
        int[][] toSolve     = copyBoard(inputPuzzle);

        if (!new SudokuSolver().solveSudoku(toSolve)) {
            setStatus("⚠  No valid solution — please check your input.");
            return;
        }

        inputMode     = false;
        puzzleBoard   = copyBoard(inputPuzzle);
        solutionBoard = toSolve;
        elapsedSeconds = 0;
        timerLabel.setText("⏱  00:00");
        inputModeButton.setText("✏ Input");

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
        String icon = darkMode ? "☀" : "🌙";
        if (themeToggle     != null) themeToggle.setText(icon);
        if (homeThemeToggle != null)
            homeThemeToggle.setText(darkMode ? "☀   Light Mode" : "🌙   Dark Mode");
        applyThemeToScene(homeScene);
        applyThemeToScene(gameScene);
        applyCellBorderStyles();    // update board border colour for new theme
    }

    private void applyThemeToScene(Scene s) {
        if (s == null) return;
        s.getStylesheets().clear();
        String css = darkMode ? "dark-theme.css" : "light-theme.css";
        var    url = getClass().getResource(css);
        System.out.println("[DEBUG_SUDOKU] Applying theme: " + css);
        System.out.println("[DEBUG_SUDOKU] Resolved URL: " + url);
        if (url != null) s.getStylesheets().add(url.toExternalForm());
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
        if (statusLabel != null) statusLabel.setText(msg);
    }

    private void showAlert(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }
}
