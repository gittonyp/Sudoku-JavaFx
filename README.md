# 🧩 Sudoku — JavaFX Edition

A fully-featured, polished Sudoku game built with **Java 19** and **JavaFX 19**.  
It includes a backtracking puzzle generator, an animated solver visualiser, smart hints, undo/redo, save/resume, a custom puzzle input mode, light/dark themes, and much more — all wrapped in a modern two-screen UI.

---

## ✨ Feature Overview

### 🎮 Gameplay
| Feature | Details |
|---|---|
| **Difficulty levels** | Easy (30 cells hidden) · Medium (40) · Hard (50) · Expert (60) |
| **Puzzle generator** | Randomised backtracking fill + k-removal; new puzzle every game |
| **Instant solver** | Fills the complete solution with one click |
| **Solution checker** | Validates the full board; highlights conflicting cells in red |
| **Undo / Redo** | Unlimited history via two `ArrayDeque<Move>` stacks (Ctrl-Z / Ctrl-Y) |
| **Save & Resume** | Serialises the full game state to `~/.sudoku_save.dat`; resume from the home screen or in-game |
| **Best times** | Per-difficulty personal bests persisted to `~/.sudoku_scores.properties` |

### 🖥️ Two-Screen UI
| Screen | Purpose |
|---|---|
| **Home screen** | Landing page with 4 difficulty cards (each showing your best time), Resume, and Custom Puzzle buttons |
| **Game screen** | Header bar · 9×9 board · side numpad · action buttons · status bar |

### ✏️ Input
| Method | Details |
|---|---|
| **Mouse** | Click any cell to select it |
| **Side numpad** | On-screen 1–9 buttons + ✕ erase, sized to match the board height |
| **Keyboard digits** | 1–9 and Numpad 1–9 both work |
| **Arrow keys** | ↑ ↓ ← → navigate between cells |
| **Backspace / Delete** | Erase the selected cell |
| **Ctrl-Z / Ctrl-Y** | Undo / Redo |

### 🎨 Visuals & UX
| Feature | Details |
|---|---|
| **Related-cell highlight** | Selecting a cell shades its entire row, column, and 3×3 box |
| **Same-digit highlight** | All other cells containing the same digit are highlighted in yellow |
| **Instant error highlight** | Conflicting digits turn red the moment you type them |
| **Advanced hint** | Finds the most-constrained empty cell (naked single first, then fewest candidates) and highlights it in green — no answer given |
| **Light / Dark theme** | Toggle at any time; board border colours update instantly |
| **Board borders** | Per-cell inline border styles: 3 px between 3×3 boxes, 1 px between individual cells |

### 🔬 Solver Visualiser
- Click **▶ Visualize** to watch the backtracking algorithm fill and un-fill cells in real time
- Forward placements shown in **green**, backtracks in **red**
- Up to 2 000 display frames sampled from the full step list, replayed at 12 ms per frame
- Click **⏹ Stop** at any time — the board restores to exactly where you left off

### ✏️ Custom Puzzle Input Mode
- Opens a blank board you can type any puzzle into (from a newspaper, website, etc.)
- On **✓ Confirm**, validates that the puzzle has at least one solution
- Invalid puzzles stay in edit mode so you can correct them
- Once confirmed, the board locks the given clues and starts the timer

---

## 🗂️ Project Structure

```
src/
├── main/
│   ├── java/com/example/sudoku/
│   │   ├── SudokuGameUi.java     # JavaFX Application — all UI & game logic
│   │   ├── Sudoku.java           # Puzzle generator (diagonal fill + backtrack + k-removal)
│   │   ├── SudokuSolver.java     # Backtracking solver, step-recording solver, validity check
│   │   ├── Move.java             # Immutable undo/redo record (row, col, oldValue, newValue)
│   │   ├── GameState.java        # Serialisable snapshot for save/resume (~/.sudoku_save.dat)
│   │   ├── BestScores.java       # Per-difficulty best-time persistence (~/.sudoku_scores.properties)
│   │   └── HelloController.java  # Legacy FXML controller (unused, kept for reference)
│   ├── resources/com/example/sudoku/
│   │   ├── light-theme.css       # Full light colour scheme (home + game + cells + numpad)
│   │   ├── dark-theme.css        # Full dark colour scheme (Catppuccin-inspired palette)
│   │   └── hello-view.fxml       # Legacy FXML view (unused)
│   └── module-info.java          # Java module descriptor
└── pom.xml                       # Maven build — JavaFX 19, JUnit 5
```

---

## 🏗️ Architecture

### Scene graph
```
Stage
 ├── homeScene  →  VBox (home-root)
 │    ├── Title + subtitle
 │    ├── GridPane — 4 × DifficultyCard (VBox)
 │    ├── Resume / Custom Puzzle buttons
 │    └── Theme toggle
 └── gameScene  →  VBox (game-root)
      ├── HBox — game header (Back · title · badge · timer · theme)
      ├── HBox — board area
      │    ├── GridPane (9×9 flat, per-cell inline borders)
      │    └── VBox (side numpad — 1-9 + ✕)
      └── VBox — controls panel
           ├── Row 1: Undo · Redo · Hint · Check · Solve
           ├── Row 2: New Game · Input · Visualize · Save · Resume
           └── Status label
```

### Key design decisions

**Board borders**  
Each of the 81 `TextField` cells carries a computed inline style:
```
top    = 3 px  when r % 3 == 0 ,  else 1 px
bottom = 3 px  when r == 8     ,  else 0 px
left   = 3 px  when c % 3 == 0 ,  else 1 px
right  = 3 px  when c == 8     ,  else 0 px
```
Inline styles override CSS, giving rock-solid visible borders regardless of theme.  
`applyCellBorderStyles()` is called once on build and again on every theme toggle.

**Cell highlighting priority**  
CSS rule order (later = higher priority, same specificity):
```
sudoku-cell → sudoku-given → sudoku-related → sudoku-same-value
           → sudoku-selected → sudoku-hint
```
`sudoku-error` only changes text colour and never competes with background rules.

**Advanced hint persistence**  
`hintRow` / `hintCol` are stored as instance fields.  
`updateCellStyle()` reads them on every call, so the green highlight survives all subsequent `updateAllHighlights()` refreshes.  
The hint is cleared the moment the user types into any cell.

**Undo/Redo suppression**  
A `suppressUndoRedo` flag is set `true` around every bulk `setText()` call (populate, undo, redo, solve, visualiser, resume). The text-change listener skips stack recording while the flag is raised.

**Solver visualiser**  
`SudokuSolver.solveWithSteps()` records every forward placement (`{row, col, digit}`) and every backtrack (`{row, col, 0}`) into a `List<int[]>`.  
If the list exceeds 2 000 entries it is uniformly sub-sampled.  
The display list is then replayed via a JavaFX `Timeline` at 12 ms per `KeyFrame`.

---

## ⚙️ Prerequisites

| Requirement | Version |
|---|---|
| Java (JDK) | 19 or higher |
| Maven | 3.6 or higher |
| JavaFX | 19 (resolved automatically by Maven) |

---

## 🚀 Getting Started

### 1 — Clone the repository
```bash
git clone https://github.com/yourusername/Sudoku-JavaFx.git
cd Sudoku-JavaFx
```

### 2 — Build
```bash
mvn clean install
```

### 3 — Run
```bash
mvn javafx:run
```

The application opens on the **Home screen**. Pick a difficulty card to start playing immediately.

---

## 🕹️ How to Play

### Home screen
| Action | How |
|---|---|
| Start a new game | Click one of the four difficulty cards |
| Resume a saved game | Click **📂 Resume Saved Game** (enabled when a save file exists) |
| Enter a custom puzzle | Click **✏ Enter Custom Puzzle** |
| Toggle theme | Click the theme button (bottom-right) |

### Game screen
| Action | How |
|---|---|
| Select a cell | Click it, or use the arrow keys |
| Enter a digit | Click the side numpad, press 1–9, or press Numpad 1–9 |
| Erase a cell | Click **✕** on the numpad, or press Backspace / Delete |
| Undo / Redo | **↩ Undo** / **↪ Redo** buttons, or Ctrl-Z / Ctrl-Y |
| Get a hint | **🔍 Hint** — highlights the most-constrained empty cell in green |
| Check solution | **✓ Check** — highlights conflicts; shows a congratulations dialog if correct |
| Instant solve | **⚡ Solve** — fills the complete solution immediately |
| Watch the solver | **▶ Visualize** — animates backtracking in real time; **⏹ Stop** to cancel |
| Enter custom puzzle | **✏ Input** — clears the board for you to type a puzzle, then **✓ Confirm** |
| Save progress | **💾 Save** — saves to `~/.sudoku_save.dat` |
| Resume saved game | **📂 Resume** — restores puzzle, user entries, and elapsed time |
| New game (same difficulty) | **🎲 New Game** |
| Go back to home | **← Back** |

---

## 🎨 Themes

| Element | Light | Dark |
|---|---|---|
| Background | `#eef1f8` (cool white) | `#1e1e2e` (Catppuccin base) |
| Given cell | `#e8eaf6` (indigo tint) | `#1e1e30` (deep blue) |
| Selected cell | `#90caf9` (sky blue) | `#1e3a5f` (navy) |
| Related cells | `#e3f2fd` | `#252545` |
| Same-digit cells | `#fff9c4` (yellow) | `#3e3200` (amber dark) |
| Hint cell | `#b9f6ca` (mint green) | `#1a3a28` (forest) |
| Error text | `#c62828` (deep red) | `#f38ba8` (Catppuccin red) |
| Board borders (light) | `#2d3561` | `#6c7086` (Catppuccin overlay) |

---

## 📦 Dependencies

```xml
<!-- JavaFX Controls (includes javafx.animation via javafx.graphics) -->
<dependency>
    <groupId>org.openjfx</groupId>
    <artifactId>javafx-controls</artifactId>
    <version>19</version>
</dependency>

<!-- JavaFX FXML -->
<dependency>
    <groupId>org.openjfx</groupId>
    <artifactId>javafx-fxml</artifactId>
    <version>19</version>
</dependency>

<!-- JUnit 5 -->
<dependency>
    <groupId>org.junit.jupiter</groupId>
    <artifactId>junit-jupiter-api</artifactId>
    <version>5.9.1</version>
    <scope>test</scope>
</dependency>
```

---

## 🧪 Running Tests

```bash
mvn test
```

---

## 🤝 Contributing

1. Fork the repository
2. Create a feature branch: `git checkout -b feature/your-feature`
3. Commit your changes: `git commit -m "Add your feature"`
4. Push to the branch: `git push origin feature/your-feature`
5. Open a Pull Request

Please keep code well-documented and consistent with the existing style.

---

## 📄 License

This project is open-source. See `LICENSE` for details.