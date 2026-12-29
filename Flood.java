/*
 * Flood: make the grid all one colour by repeatedly flood-filling the
 * top left corner, in as few moves as possible.
 *
 * Java/Swing port of flood.c from Simon Tatham's Portable Puzzle
 * Collection (MIT licence). The parts that the C version gets from
 * puzzles.h / the midend (window, menus, undo, game IDs) are
 * reimplemented here.
 *
 * Run:  javac Flood.java && java Flood
 */

import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import javax.swing.*;

public class Flood extends JPanel {

    static final int FILLX = FloodSolver.FILLX, FILLY = FloodSolver.FILLY;
    static final int PREFERRED_TILESIZE = 32;
    static final float VICTORY_FLASH_FRAME = 0.03f, DEFEAT_FLASH_FRAME = 0.10f;

    /* ------------------------------------------------------------------
     * Parameters and presets.
     */
    static class Params {
        int w = 12, h = 12, colours = 6, leniency = 5;

        Params() {}

        Params(int w, int h, int colours, int leniency) {
            this.w = w;
            this.h = h;
            this.colours = colours;
            this.leniency = leniency;
        }

        static Params decode(String s) {
            Params p = new Params();
            int[] i = {0};
            p.w = p.h = number(s, i);
            if (i[0] < s.length() && s.charAt(i[0]) == 'x') {
                i[0]++;
                p.h = number(s, i);
            }
            while (i[0] < s.length()) {
                char c = s.charAt(i[0]++);
                if (c == 'c') p.colours = number(s, i);
                else if (c == 'm') p.leniency = number(s, i);
            }
            return p;
        }

        private static int number(String s, int[] i) {
            int start = i[0];
            while (i[0] < s.length() && Character.isDigit(s.charAt(i[0]))) i[0]++;
            return start == i[0] ? 0 : Integer.parseInt(s.substring(start, i[0]));
        }

        String encode(boolean full) {
            String r = w + "x" + h;
            if (full) r += "c" + colours + "m" + leniency;
            return r;
        }

        String validate() {
            if (w < 1 || h < 1) return "Width and height must be positive";
            if (w < 2 && h < 2) return "Grid must contain at least two squares";
            if (colours < 3 || colours > 10) return "Must have between 3 and 10 colours";
            if (leniency < 0) return "Leniency must be non-negative";
            return null;
        }
    }

    static final Params[] PRESETS = {
        new Params(12, 12, 6, 5), new Params(12, 12, 6, 2), new Params(12, 12, 6, 0),
        new Params(16, 16, 6, 2), new Params(16, 16, 6, 0),
        new Params(12, 12, 3, 0), new Params(12, 12, 4, 0),
    };
    static final String[] PRESET_NAMES = {
        "12x12 Easy", "12x12 Medium", "12x12 Hard",
        "16x16 Medium", "16x16 Hard",
        "12x12, 3 colours", "12x12, 4 colours",
    };

    /* ------------------------------------------------------------------
     * Game descriptions and states.
     */
    static String newGameDesc(Params p, Random rs) {
        byte[] grid = new byte[p.w * p.h];
        StringBuilder desc = new StringBuilder();
        for (int i = 0; i < grid.length; i++) {
            grid[i] = (byte) rs.nextInt(p.colours);
            desc.append((char) ('0' + grid[i]));
        }
        int moves = FloodSolver.solve(p.w, p.h, grid, p.colours).size() + p.leniency;
        return desc.append(',').append(moves).toString();
    }

    static String validateDesc(Params p, String desc) {
        int wh = p.w * p.h;
        for (int i = 0; i < wh; i++) {
            if (i >= desc.length()) return "Not enough data in grid description";
            char c = desc.charAt(i);
            int v;
            if (c >= '0' && c <= '9') v = c - '0';
            else if (c >= 'A' && c <= 'Z') v = 10 + (c - 'A');
            else return "Bad character in grid description";
            if (v >= p.colours) return "Colour out of range in grid description";
        }
        if (desc.length() <= wh || desc.charAt(wh) != ',')
            return "Expected ',' after grid description";
        if (!desc.substring(wh + 1).matches("[0-9]{1,9}"))
            return "Badly formatted move limit after grid description";
        return null;
    }

    static class State {
        int w, h, colours, moves, movelimit, solnpos;
        boolean complete, cheated;
        byte[] grid;
        List<Integer> soln;          /* never modified, so safe to share */

        static State create(Params p, String desc) {
            State s = new State();
            s.w = p.w;
            s.h = p.h;
            s.colours = p.colours;
            s.grid = new byte[p.w * p.h];
            for (int i = 0; i < s.grid.length; i++)
                s.grid[i] = (byte) Character.digit(desc.charAt(i), 36);
            s.movelimit = Integer.parseInt(desc.substring(s.grid.length + 1));
            return s;
        }

        State copy() {
            State r = new State();
            r.w = w;
            r.h = h;
            r.colours = colours;
            r.moves = moves;
            r.movelimit = movelimit;
            r.complete = complete;
            r.cheated = cheated;
            r.grid = grid.clone();
            r.soln = soln;
            r.solnpos = solnpos;
            return r;
        }

        State move(int c) {
            State r = copy();
            FloodSolver.fill(w, h, r.grid, FILLX, FILLY, c, new int[w * h]);
            r.moves++;
            r.complete = FloodSolver.completed(r.grid);
            if (r.soln != null) {
                /* Stay on the stored solution path, or discard it. */
                if (c == r.soln.get(r.solnpos) && r.solnpos + 1 < r.soln.size()) {
                    r.solnpos++;
                } else {
                    r.soln = null;
                    r.solnpos = 0;
                }
            }
            return r;
        }

        int status() {
            if (complete && moves <= movelimit) return 1;   /* victory */
            if (moves >= movelimit) return -1;              /* defeat */
            return 0;
        }

        String textFormat() {
            StringBuilder sb = new StringBuilder();
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) sb.append((char) ('0' + grid[y * w + x]));
                sb.append('\n');
            }
            return sb.toString();
        }
    }

    /* ------------------------------------------------------------------
     * UI (stands in for the midend and drawing API).
     */
    static final Color BACKGROUND = new Color(230, 230, 230);
    static final Color HIGHLIGHT = Color.WHITE;
    static final Color LOWLIGHT = new Color(178, 178, 178);
    static final Color SEPARATOR = Color.BLACK;
    static final Color[] COLOURS = {
        new Color(1f, 0f, 0f),       /* red */
        new Color(1f, 1f, 0f),       /* yellow */
        new Color(0f, 1f, 0f),       /* green */
        new Color(.2f, .3f, 1f),     /* blue */
        new Color(1f, .5f, 0f),      /* orange */
        new Color(.5f, 0f, .7f),     /* purple */
        new Color(.5f, .3f, .3f),    /* brown */
        new Color(.4f, .8f, 1f),     /* light blue */
        new Color(.7f, 1f, .7f),     /* light green */
        new Color(1f, .6f, 1f),      /* pink */
    };

    private final JFrame frame;
    private final JLabel statusBar = new JLabel(" ");
    private final Random random = new Random();
    private final List<State> history = new ArrayList<>();
    private int pos;
    private Params params = new Params();
    private String desc;

    private boolean cursorVisible;
    private int cx = FILLX, cy = FILLY;

    private javax.swing.Timer flashTimer;
    private boolean victoryFlash;
    private float flashTime, flashLength;

    Flood(JFrame frame) {
        this.frame = frame;
        setFocusable(true);
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                cursorVisible = false;
                int ts = tileSize();
                /* floorDiv: clicks left of/above the grid give -1 */
                selectSquare(Math.floorDiv(e.getX() - originX() - ts / 2, ts),
                             Math.floorDiv(e.getY() - originY() - ts / 2, ts));
                repaint();
            }
        });
        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                handleKey(e);
            }
        });
    }

    private State state() {
        return history.get(pos);
    }

    private void handleKey(KeyEvent e) {
        State s = state();
        switch (e.getKeyCode()) {
            case KeyEvent.VK_LEFT:  if (cx > 0) cx--; cursorVisible = true; break;
            case KeyEvent.VK_RIGHT: if (cx + 1 < s.w) cx++; cursorVisible = true; break;
            case KeyEvent.VK_UP:    if (cy > 0) cy--; cursorVisible = true; break;
            case KeyEvent.VK_DOWN:  if (cy + 1 < s.h) cy++; cursorVisible = true; break;
            case KeyEvent.VK_ENTER: selectSquare(cx, cy); break;
            case KeyEvent.VK_SPACE:
                /* Play the next move of the auto-solver's path. */
                if (s.soln != null && s.solnpos < s.soln.size() && !s.complete)
                    makeMove(s.soln.get(s.solnpos));
                break;
            default: return;
        }
        repaint();
    }

    private void selectSquare(int tx, int ty) {
        State s = state();
        if (tx < 0 || tx >= s.w || ty < 0 || ty >= s.h || s.complete) return;
        int colour = s.grid[ty * s.w + tx];
        if (colour != s.grid[0]) makeMove(colour);
    }

    private void push(State s) {
        while (history.size() > pos + 1) history.remove(history.size() - 1);
        history.add(s);
        pos++;
    }

    private void makeMove(int colour) {
        stopFlash();
        State old = state();
        push(old.move(colour));
        startFlash(old, state());
        refresh();
    }

    private void startFlash(State old, State now) {
        if (old.status() != 0 || now.status() == 0) return;
        victoryFlash = now.status() > 0;
        flashLength = victoryFlash
                ? VICTORY_FLASH_FRAME * (now.w + now.h + now.colours - 2)
                : DEFEAT_FLASH_FRAME * 3;
        flashTime = 0.001f;
        long start = System.nanoTime();
        flashTimer = new javax.swing.Timer(15, e -> {
            flashTime = (System.nanoTime() - start) / 1e9f;
            if (flashTime >= flashLength) stopFlash();
            repaint();
        });
        flashTimer.start();
    }

    private void stopFlash() {
        if (flashTimer != null) flashTimer.stop();
        flashTimer = null;
        flashTime = 0;
    }

    private void undo() {
        stopFlash();
        if (pos > 0) pos--;
        refresh();
    }

    private void redo() {
        stopFlash();
        if (pos + 1 < history.size()) {
            pos++;
            startFlash(history.get(pos - 1), state());
        }
        refresh();
    }

    private void restart() {
        stopFlash();
        push(State.create(params, desc));
        refresh();
    }

    private void autoSolve() {
        State s = state();
        if (s.complete) return;
        stopFlash();
        State r = s.copy();
        r.cheated = true;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        r.soln = FloodSolver.solve(s.w, s.h, s.grid, s.colours);
        setCursor(Cursor.getDefaultCursor());
        r.solnpos = 0;
        push(r);
        refresh();
    }

    private void load(Params p, String d) {
        stopFlash();
        params = p;
        desc = d;
        history.clear();
        history.add(State.create(p, d));
        pos = 0;
        cx = FILLX;
        cy = FILLY;
        cursorVisible = false;
        refresh();
    }

    private void newGame(Params p) {
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        boolean resize = p.w != params.w || p.h != params.h;
        load(p, newGameDesc(p, random));
        setCursor(Cursor.getDefaultCursor());
        if (resize && frame.isVisible()) frame.pack();
    }

    private void refresh() {
        State s = state();
        String prefix = s.complete && s.moves <= s.movelimit
                ? (s.cheated ? "Auto-solved. " : "COMPLETED! ")
                : s.moves >= s.movelimit ? "FAILED! "
                : s.cheated ? "Auto-solver used. " : "";
        statusBar.setText(" " + prefix + s.moves + " / " + s.movelimit + " moves");
        repaint();
    }

    /* ------------------------------------------------------------------
     * Drawing.
     */
    @Override
    public Dimension getPreferredSize() {
        int ts = PREFERRED_TILESIZE;
        return new Dimension(ts * (params.w + 1), ts * (params.h + 1));
    }

    private int tileSize() {
        return Math.max(1, Math.min(getWidth() / (params.w + 1), getHeight() / (params.h + 1)));
    }

    private int originX() {
        return (getWidth() - tileSize() * (params.w + 1)) / 2;
    }

    private int originY() {
        return (getHeight() - tileSize() * (params.h + 1)) / 2;
    }

    @Override
    protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0.create();
        g.setColor(BACKGROUND);
        g.fillRect(0, 0, getWidth(), getHeight());
        g.translate(originX(), originY());

        State s = state();
        int w = s.w, h = s.h, ts = tileSize();
        int border = ts / 2, sep = ts / 32, inset = ts / 8, hw = ts / 10;

        /* Recessed area containing the puzzle. */
        int left = border - hw, top = border - hw;
        int right = w * ts + border + hw - 1, bottom = h * ts + border + hw - 1;
        int[] xs = {right, right, right - ts, left + ts, left};
        int[] ys = {bottom, top, top + ts, bottom - ts, bottom};
        g.setColor(HIGHLIGHT);
        g.fillPolygon(xs, ys, 5);
        xs[0] = left;
        ys[0] = top;
        g.setColor(LOWLIGHT);
        g.fillPolygon(xs, ys, 5);
        g.setColor(SEPARATOR);
        g.fillRect(border - sep, border - sep, ts * w + 2 * sep, ts * h + 2 * sep);

        byte[] grid = s.grid.clone();
        int solnmove = 0;
        if (s.soln != null && s.solnpos < s.soln.size() && !s.complete) {
            /* Mark squares the next solver move would absorb, using a
             * dummy colour (equal to s.colours). */
            solnmove = s.soln.get(s.solnpos);
            int[] queue = new int[w * h];
            FloodSolver.fill(w, h, grid, FILLX, FILLY, solnmove, queue);
            FloodSolver.fill(w, h, grid, FILLX, FILLY, s.colours, queue);
            for (int i = 0; i < w * h; i++)
                if (grid[i] == s.colours && s.grid[i] != solnmove) grid[i] = s.grid[i];
        }

        int flashframe = -1;
        if (flashTime > 0)
            flashframe = (int) (flashTime
                    / (victoryFlash ? VICTORY_FLASH_FRAME : DEFEAT_FLASH_FRAME));

        if (flashframe >= 0 && victoryFlash) {
            for (int x = 0; x < w; x++)
                for (int y = 0; y < h; y++) {
                    int fp = flashframe - (Math.abs(x - FILLX) + Math.abs(y - FILLY));
                    if (fp >= 0 && fp < s.colours) grid[y * w + x] = (byte) fp;
                }
        }

        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                int p = y * w + x;
                int tx = x * ts + border, ty = y * ts + border;
                boolean next = grid[p] == s.colours;
                boolean badFlash = flashframe >= 0 && !victoryFlash && flashframe != 1;

                g.setColor(badFlash ? SEPARATOR : COLOURS[next ? solnmove : grid[p]]);
                g.fillRect(tx, ty, ts, ts);
                g.setColor(SEPARATOR);

                /* Edges */
                if (x == 0 || grid[p - 1] != grid[p]) g.fillRect(tx, ty, sep, ts);
                if (x == w - 1 || grid[p + 1] != grid[p]) g.fillRect(tx + ts - sep, ty, sep, ts);
                if (y == 0 || grid[p - w] != grid[p]) g.fillRect(tx, ty, ts, sep);
                if (y == h - 1 || grid[p + w] != grid[p]) g.fillRect(tx, ty + ts - sep, ts, sep);
                /* Corners */
                if (x == 0 || y == 0 || grid[p - w - 1] != grid[p])
                    g.fillRect(tx, ty, sep, sep);
                if (x == w - 1 || y == 0 || grid[p - w + 1] != grid[p])
                    g.fillRect(tx + ts - sep, ty, sep, sep);
                if (x == 0 || y == h - 1 || grid[p + w - 1] != grid[p])
                    g.fillRect(tx, ty + ts - sep, sep, sep);
                if (x == w - 1 || y == h - 1 || grid[p + w + 1] != grid[p])
                    g.fillRect(tx + ts - sep, ty + ts - sep, sep, sep);

                if (cursorVisible && cx == x && cy == y)
                    g.drawRect(tx + inset, ty + inset,
                               ts - 2 - inset * 2, ts - 2 - inset * 2);
                if (next) {
                    int r = ts / 6;
                    g.fillOval(tx + ts / 2 - r, ty + ts / 2 - r, 2 * r, 2 * r);
                }
            }
        }
        g.dispose();
    }

    /* ------------------------------------------------------------------
     * Menus and dialogs.
     */
    private static JMenuItem item(String text, Runnable action, String... keys) {
        JMenuItem m = new JMenuItem(text);
        m.addActionListener(e -> action.run());
        if (keys.length > 0) m.setAccelerator(KeyStroke.getKeyStroke(keys[0]));
        return m;
    }

    private JMenuBar menuBar() {
        JMenu game = new JMenu("Game");
        game.add(item("New", () -> newGame(params), "N"));
        game.add(item("Restart", this::restart));
        game.add(item("Specific game ID...", this::askGameId));
        game.add(item("Specific random seed...", this::askSeed));
        game.addSeparator();
        game.add(item("Undo", this::undo, "U"));
        game.add(item("Redo", this::redo, "R"));
        game.add(item("Copy as text", () -> Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection(state().textFormat()), null)));
        game.add(item("Solve", this::autoSolve));
        game.addSeparator();
        game.add(item("Exit", () -> System.exit(0), "Q"));

        JMenu type = new JMenu("Type");
        for (int i = 0; i < PRESETS.length; i++) {
            Params p = PRESETS[i];
            type.add(item(PRESET_NAMES[i], () -> newGame(p)));
        }
        type.addSeparator();
        type.add(item("Custom...", this::askCustom));

        JMenuBar bar = new JMenuBar();
        bar.add(game);
        bar.add(type);
        return bar;
    }

    /* Visible buttons for the game actions. */
    private JPanel buttonBar() {
        JPanel bar = new JPanel(new FlowLayout());
        bar.add(button("New Game", () -> newGame(params)));
        bar.add(button("Undo", this::undo));
        bar.add(button("Redo", this::redo));
        bar.add(button("Restart", this::restart));
        bar.add(button("Solve", this::autoSolve));
        return bar;
    }

    private JButton button(String text, Runnable action) {
        JButton b = new JButton(text);
        b.setFocusable(false);      /* keep keyboard control on the board */
        b.addActionListener(e -> action.run());
        return b;
    }

    private void error(String message) {
        JOptionPane.showMessageDialog(frame, message, "Flood", JOptionPane.ERROR_MESSAGE);
    }

    private void askGameId() {
        String id = (String) JOptionPane.showInputDialog(frame, "Game ID:", "Flood",
                JOptionPane.PLAIN_MESSAGE, null, null, params.encode(false) + ":" + desc);
        if (id == null) return;
        try {
            int colon = id.indexOf(':');
            if (colon < 0) {
                error("Expected parameters:description");
                return;
            }
            Params p = Params.decode(id.substring(0, colon));
            /* Short IDs omit colours, so keep the current setting. */
            if (id.substring(0, colon).indexOf('c') < 0) p.colours = params.colours;
            String d = id.substring(colon + 1);
            String err = p.validate();
            if (err == null) err = validateDesc(p, d);
            if (err != null) {
                error(err);
                return;
            }
            load(p, d);
            frame.pack();
        } catch (NumberFormatException ex) {
            error("Number too large");
        }
    }

    private void askSeed() {
        String id = JOptionPane.showInputDialog(frame, "Seed (parameters#seed):",
                params.encode(true) + "#12345");
        if (id == null) return;
        try {
            int hash = id.indexOf('#');
            if (hash < 0) {
                error("Expected parameters#seed");
                return;
            }
            Params p = Params.decode(id.substring(0, hash));
            String err = p.validate();
            if (err != null) {
                error(err);
                return;
            }
            load(p, newGameDesc(p, new Random(id.substring(hash + 1).hashCode())));
            frame.pack();
        } catch (NumberFormatException ex) {
            error("Number too large");
        }
    }

    private void askCustom() {
        JTextField[] f = {
            new JTextField("" + params.w), new JTextField("" + params.h),
            new JTextField("" + params.colours), new JTextField("" + params.leniency),
        };
        Object[] body = {"Width", f[0], "Height", f[1], "Colours", f[2],
                         "Extra moves permitted", f[3]};
        if (JOptionPane.showConfirmDialog(frame, body, "Custom",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        try {
            Params p = new Params(Integer.parseInt(f[0].getText().trim()),
                    Integer.parseInt(f[1].getText().trim()),
                    Integer.parseInt(f[2].getText().trim()),
                    Integer.parseInt(f[3].getText().trim()));
            String err = p.validate();
            if (err != null) error(err);
            else newGame(p);
        } catch (NumberFormatException ex) {
            error("Please enter whole numbers");
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("Flood");
            Flood game = new Flood(frame);
            game.newGame(new Params());
            frame.setJMenuBar(game.menuBar());
            frame.add(game.buttonBar(), BorderLayout.NORTH);
            frame.add(game, BorderLayout.CENTER);
            frame.add(game.statusBar, BorderLayout.SOUTH);
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.pack();
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
            game.requestFocusInWindow();
        });
    }
}

/* ----------------------------------------------------------------------
 * Backtracking solver.
 */
final class FloodSolver {

    static final int FILLX = 0, FILLY = 0;

    private FloodSolver() {}

    /* ------------------------------------------------------------------
     * Solver.
     */
    static class Scratch {
        final int[][] queue;
        final int[] dist;

        Scratch(int w, int h) {
            queue = new int[2][w * h];
            dist = new int[w * h];
        }
    }

    /* Result of search(): distance, number of squares there, controlled. */
    static class Score {
        int dist, number, control;
    }

    static void search(int w, int h, byte[] grid, int x0, int y0,
                       Scratch s, Score out) {
        int wh = w * h;
        Arrays.fill(s.dist, -1);
        s.queue[0][0] = s.queue[1][0] = y0 * w + x0;
        s.dist[y0 * w + x0] = 0;
        int currdist = 0, qcurr = 0, qtail = 0, qhead = 1, qnext = 1;
        int remaining = wh - 1;

        while (true) {
            if (qtail == qhead) {
                /* Switch queues. */
                if (currdist == 0) out.control = qhead;
                currdist++;
                qcurr ^= 1;
                qhead = qnext;
                qtail = 0;
                qnext = 0;
            } else if (remaining == 0 && qnext == 0) {
                break;
            } else {
                int pos = s.queue[qcurr][qtail++];
                int y = pos / w, x = pos % w;
                for (int dir = 0; dir < 4; dir++) {
                    int y1 = y + (dir == 1 ? 1 : dir == 3 ? -1 : 0);
                    int x1 = x + (dir == 0 ? 1 : dir == 2 ? -1 : 0);
                    if (0 <= x1 && x1 < w && 0 <= y1 && y1 < h) {
                        int pos1 = y1 * w + x1;
                        if (s.dist[pos1] == -1
                                && ((grid[pos1] == grid[pos] && s.dist[pos] == currdist)
                                || (grid[pos1] != grid[pos] && s.dist[pos] == currdist - 1))) {
                            s.queue[qcurr][qhead++] = pos1;
                            s.queue[qcurr ^ 1][qnext++] = pos1;
                            s.dist[pos1] = currdist;
                            remaining--;
                        }
                    }
                }
            }
        }

        out.dist = currdist;
        out.number = qhead;
        if (currdist == 0) out.control = qhead;
    }

    static void fill(int w, int h, byte[] grid, int x0, int y0, int newcolour,
                     int[] queue) {
        byte oldcolour = grid[y0 * w + x0];
        if (oldcolour == newcolour) throw new IllegalStateException("no-op fill");
        grid[y0 * w + x0] = (byte) newcolour;
        queue[0] = y0 * w + x0;
        int qtail = 0, qhead = 1;

        while (qtail < qhead) {
            int pos = queue[qtail++];
            int y = pos / w, x = pos % w;
            for (int dir = 0; dir < 4; dir++) {
                int y1 = y + (dir == 1 ? 1 : dir == 3 ? -1 : 0);
                int x1 = x + (dir == 0 ? 1 : dir == 2 ? -1 : 0);
                if (0 <= x1 && x1 < w && 0 <= y1 && y1 < h) {
                    int pos1 = y1 * w + x1;
                    if (grid[pos1] == oldcolour) {
                        grid[pos1] = (byte) newcolour;
                        queue[qhead++] = pos1;
                    }
                }
            }
        }
    }

    static boolean completed(byte[] grid) {
        for (int i = 1; i < grid.length; i++)
            if (grid[i] != grid[0]) return false;
        return true;
    }

    /*
     * Backtracking solver: try a move, recurse, undo it, try the next.
     * Branches that cannot beat the best solution so far are cut off.
     * After NODE_BUDGET positions the best solution found is returned,
     * so it is only guaranteed optimal if the search finishes first.
     */
    static final int NODE_BUDGET = 20_000;

    static class Child {
        int colour;
        byte[] grid;
        Score score = new Score();
    }

    static class Backtracker {
        final int w, h, colours;
        final Scratch s;
        final Deque<Integer> path = new ArrayDeque<>();
        List<Integer> best;
        int nodes;

        Backtracker(int w, int h, int colours) {
            this.w = w;
            this.h = h;
            this.colours = colours;
            s = new Scratch(w, h);
        }

        /* Each move can remove at most one colour from outside the region. */
        private int coloursLeft(byte[] grid) {
            int seen = 0;
            for (byte c : grid) seen |= 1 << c;
            return Integer.bitCount(seen & ~(1 << grid[0]));
        }

        void backtrack(byte[] grid, int control) {
            if (completed(grid)) {
                if (best == null || path.size() < best.size())
                    best = new ArrayList<>(path);
                return;
            }
            /* Always allow the first dive to reach a solution. */
            if (best != null && nodes >= NODE_BUDGET) return;
            nodes++;

            List<Child> children = new ArrayList<>();
            for (int move = 0; move < colours; move++) {
                if (grid[0] == move) continue;
                Child c = new Child();
                c.colour = move;
                c.grid = grid.clone();
                fill(w, h, c.grid, FILLX, FILLY, move, s.queue[0]);
                search(w, h, c.grid, FILLX, FILLY, s, c.score);
                /* Skip moves that do not enlarge the region. */
                if (c.score.control > control) children.add(c);
            }
            /* Most promising first, so good solutions are found early. */
            children.sort(Comparator.<Child>comparingInt(c -> c.score.dist)
                    .thenComparingInt(c -> c.score.number)
                    .thenComparingInt(c -> -c.score.control));

            for (Child c : children) {
                int bound = Math.max(c.score.dist, coloursLeft(c.grid));
                if (best != null && path.size() + 1 + bound >= best.size()) continue;
                path.addLast(c.colour);              /* choose */
                backtrack(c.grid, c.score.control);  /* explore */
                path.removeLast();                   /* un-choose */
            }
        }
    }

    static List<Integer> solve(int w, int h, byte[] start, int colours) {
        Backtracker bt = new Backtracker(w, h, colours);
        Score initial = new Score();
        search(w, h, start, FILLX, FILLY, bt.s, initial);
        bt.backtrack(start.clone(), initial.control);
        return bt.best;
    }
}

/*
 * TIME COMPLEXITY OF THE BACKTRACKING SOLVER
 *
 *   N = w * h (cells), k = colours, d = moves in the longest path (d < N)
 *
 * Cost of expanding one position:
 *   up to k-1 moves, each doing copy O(N) + fill O(N) + search O(N)
 *   + colour count O(N)                              => O(k*N)
 *   sorting the moves                                => O(k log k)
 *   Since k <= 10, the total is O(k*N).
 *
 * Exhaustive backtracking (no budget):
 *   positions = 1 + (k-1) + (k-1)^2 + ... + (k-1)^(d-1) = O((k-1)^(d-1))
 *   time      = O((k-1)^(d-1) * k*N) = O((k-1)^d * N)
 *   This is exponential. Pruning helps in practice but does not
 *   improve the worst-case bound.
 *
 * As implemented, with a budget of B = NODE_BUDGET positions:
 *   the first dive expands at most d positions, then the search stops
 *   once B positions have been expanded
 *   time = O((B + d) * k*N)
 *   B is a constant and d < N, so the worst case is O(k*N^2) for very
 *   large grids, with a large constant factor B for normal sizes.
 *
 * Space:
 *   each recursion level keeps up to k-1 grid copies => O(d*k*N)
 *
 * Generating a new game calls the solver once, so it has the same bounds.
 */
