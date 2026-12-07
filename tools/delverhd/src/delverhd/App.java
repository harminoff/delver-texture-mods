package delverhd;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.prefs.Preferences;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.plaf.basic.BasicSliderUI;

/**
 * DelverHD: one window for setting Delver up for code mods, installing the Delver HD mod, turning
 * Minecraft resource packs into Delver texture mods, and choosing Delver HD's strengths.
 *
 * It runs on the Java that comes with Delver. Every job is also a command, for scripts and for testing:
 *
 *   DelverHD [--game <folder>] status   (and what Play would put right)
 *   DelverHD play                    (puts right what it can, then starts the game)
 *   DelverHD install | install-loader | remove-loader | install-mod | remove-mod
 *   DelverHD preset <name>|<file>   (one of the app's own, such as Balanced or Noir, or a saved one's file)
 *   DelverHD save-preset <name>      (what is set now, into the user's "DelverHD presets" folder)
 *   DelverHD share                   (what is set now, as one line to paste to someone)
 *   DelverHD set c_mist=0.2 c_wet=0
 *   DelverHD convert <pack> [<fallback pack>] [--name <mod name>] [--size <pixels>]
 *   DelverHD makemaps [<mod folder>]
 */
public final class App {
    private static final Preferences REMEMBERED = Preferences.userNodeForPackage(App.class);

    public static void main(String[] args) throws Exception {
        List<String> rest = new ArrayList<String>();
        String folder = REMEMBERED.get("game", Game.DEFAULT_FOLDER);
        String pictures = null;
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--game") && i + 1 < args.length) folder = args[++i];
            else if (args[i].equals("--pictures") && i + 1 < args.length) pictures = args[++i];
            else rest.add(args[i]);
        }
        Game game = new Game(new File(folder));
        if (!rest.isEmpty()) {
            System.exit(command(game, rest));
            return;
        }
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception plain) {
            // The plain look will do.
        }
        final App app = new App(game);
        SwingUtilities.invokeAndWait(app::show);
        if (pictures != null) app.takePictures(new File(pictures));
    }

    // ---- Commands ---------------------------------------------------------------------------------

    /**
     * Run by Steam, from Delver's launch options, in place of the game:
     *   "<library>\steamapps\common\Delver\jre-x64-windows\bin\javaw.exe" -jar "<this jar>" launch %command%
     * with whole paths: Steam starts the first word as Windows does, from Steams own folder, so a path
     * relative to the games folder is not found ("The system cannot find the path specified").
     * Puts right what Play would (the loader, after a game update too; the HD filter; the settings, after a
     * Workshop update too; a second copy of Delver HD switched off), makes the Start menu's "Delver HD" the
     * first time, then starts the game as Steam asked and waits for it, so Steam knows it is running. Nothing
     * here may keep the game from starting: what goes wrong is written to save\hd-launch.txt and the game
     * starts anyway.
     */
    private static int launch(Game game, List<String> steamCommand) {
        StringBuilder log = new StringBuilder(new java.util.Date() + "\n");
        if (steamCommand.isEmpty()) {
            System.err.println("launch is for Steam's launch options: ... launch %command%");
            return 2;
        }
        // The game is the one Steam is starting: the folder of the program it names, else the folder Steam
        // starts it in.
        File named = new File(steamCommand.get(0)).getAbsoluteFile().toPath().normalize().toFile().getParentFile();
        File here = new File("").getAbsoluteFile();
        if (named != null && new Game(named).found()) game = new Game(named);
        else if (new Game(here).found()) game = new Game(here);
        try {
            prepare(game, new LinkedHashMap<String, Boolean>());
            log.append(status(game)).append('\n');
        } catch (Throwable problem) {
            log.append("Could not set the game up: ").append(problem).append('\n');
        }
        String doom = doomMaps(game);
        if (doom != null) log.append(doom).append('\n');
        try {
            makeShortcut(game);
        } catch (Throwable problem) {
            log.append("No Start menu entry: ").append(problem).append('\n');
        }
        try {
            game.settingsFile().getParentFile().mkdirs();
            Game.write(new File(game.settingsFile().getParentFile(), "hd-launch.txt"), log.toString());
        } catch (Throwable unwritable) {
            // The game starts all the same.
        }
        try {
            Process started = new ProcessBuilder(steamCommand).directory(game.folder).inheritIO().start();
            return started.waitFor();
        } catch (Throwable problem) {
            System.err.println("Could not start " + steamCommand + ": " + problem);
            return 1;
        }
    }

    /**
     * The Start menu's "Delver HD", opening this app for this game, made once (on Windows). With Delver HD
     * from the Workshop, this is how players find its settings without going into Steam's folders.
     */
    private static void makeShortcut(Game game) throws Exception {
        if (!System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win")) return;
        if (System.getenv("HDDELVER_NO_SHORTCUT") != null) return;   // for testing
        String appData = System.getenv("APPDATA");
        if (appData == null) return;
        File menu = new File(appData, "Microsoft\\Windows\\Start Menu\\Programs");
        File link = new File(menu, "Delver HD.lnk");
        // Made before the mod was called Delver HD: the new one takes its place.
        File old = new File(menu, "HD Delver.lnk");
        if (old.isFile()) old.delete();
        if (link.isFile()) return;
        File jar = new File(App.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        File javaw = new File(game.folder, "jre-x64-windows\\bin\\javaw.exe");
        if (!javaw.isFile() || !jar.isFile()) return;
        String script = "$s = (New-Object -ComObject WScript.Shell).CreateShortcut('" + link.getPath().replace("'", "''") + "');"
                + "$s.TargetPath = '" + javaw.getPath().replace("'", "''") + "';"
                + "$s.Arguments = '-jar \"" + jar.getPath().replace("'", "''") + "\" --game \"" + game.folder.getAbsolutePath().replace("'", "''") + "\"';"
                + "$s.WorkingDirectory = '" + jar.getParentFile().getPath().replace("'", "''") + "';"
                + "$s.Description = 'Delver HD: settings, texture packs and setup for Delver';"
                + "$s.Save()";
        String encoded = java.util.Base64.getEncoder().encodeToString(script.getBytes("UTF-16LE"));
        Process made = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded).redirectErrorStream(true).start();
        made.getOutputStream().close();
        made.waitFor();
    }

    private static int command(Game game, List<String> words) {
        try {
            String what = words.get(0);
            // From Steam's launch options: finds the game itself, and starts it whatever else happens.
            if (what.equals("launch")) return launch(game, words.subList(1, words.size()));
            if (!game.found()) {
                System.err.println("Delver is not in " + game.folder + " (pass --game <folder>)");
                return 2;
            }
            // Only jobs that replace files the game holds open need it closed.
            boolean replaces = what.startsWith("install") || what.startsWith("remove") || what.equals("makemaps") || what.equals("play");
            if (replaces && game.running() != null) {
                System.err.println("Delver is running; close it first.");
                return 2;
            }
            if (what.equals("status")) {
                System.out.println(status(game));
                List<Mods.Mod> mods = Mods.all(game, new LinkedHashMap<String, Boolean>());
                for (Mods.Note note : Mods.check(game, mods)) System.out.println("- " + note.text);
            } else if (what.equals("play")) {
                prepare(game, new LinkedHashMap<String, Boolean>());
                String doom = doomMaps(game);
                if (doom != null) System.out.println(doom);
                game.launch();
                System.out.println("Starting Delver through " + game.launchedBy() + ".");
            } else if (what.equals("install")) {
                installEverything(game);
                System.out.println(status(game));
            } else if (what.equals("install-loader")) {
                game.installLoader();
            } else if (what.equals("remove-loader")) {
                game.removeLoader();
            } else if (what.equals("install-mod")) {
                game.installHd();
            } else if (what.equals("remove-mod")) {
                game.removeHd();
            } else if (what.equals("preset") && words.size() == 2) {
                File file = new File(words.get(1));
                Settings.apply(game, file.isFile() ? Settings.read(file) : Settings.preset(words.get(1)));
            } else if (what.equals("save-preset") && words.size() == 2) {
                System.out.println("Saved " + Settings.save(words.get(1), Settings.current(game)));
            } else if (what.equals("share")) {
                System.out.println(Settings.toText(Settings.current(game), true));
            } else if (what.equals("set")) {
                Map<String, Double> values = new LinkedHashMap<String, Double>();
                for (String word : words.subList(1, words.size())) {
                    int equals = word.indexOf('=');
                    if (equals < 0 || Settings.named(word.substring(0, equals)) == null) {
                        System.err.println("Not a setting: " + word);
                        return 2;
                    }
                    values.put(word.substring(0, equals), Double.valueOf(word.substring(equals + 1)));
                }
                Settings.apply(game, values);
            } else if (what.equals("makemaps")) {
                List<String> made = words.size() > 1 ? MapMaker.forMod(game, new File(words.get(1))) : MapMaker.forGame(game);
                for (String line : made) System.out.println(line);
            } else if (what.equals("convert") && words.size() >= 2) {
                List<String> arguments = new ArrayList<String>(words.subList(1, words.size()));
                arguments.add("--game");
                arguments.add(game.folder.getPath());
                arguments.add("--out");
                arguments.add(new File(game.folder, "mods").getPath());
                return mcpack2delver.Main.run(arguments.toArray(new String[0]));
            } else {
                System.err.println("Commands: status, play, install, install-loader, remove-loader, install-mod, remove-mod,");
                System.err.println("          preset <name>|<file>, set name=value ..., convert <pack> [<fallback>] [--name N] [--size N],");
                System.err.println("          makemaps [<mod folder>]");
                return 2;
            }
            return 0;
        } catch (Exception problem) {
            System.err.println("Error: " + problem.getMessage());
            return 1;
        }
    }

    static void installEverything(Game game) throws IOException {
        game.installLoader();
        game.installHd();
        game.setModEnabled(game.hdKey(), true);
        game.chooseFilter();
    }

    /** One line of what is and isn't in place: what it is about, how it stands, and whether that is as wanted. */
    private static final class Fact {
        final String about, stands;
        final boolean good;

        Fact(String about, String stands, boolean good) {
            this.about = about;
            this.stands = stands;
            this.good = good;
        }
    }

    private static List<Fact> facts(Game game) {
        List<Fact> facts = new ArrayList<Fact>();
        if (!game.found()) {
            facts.add(new Fact("Delver", "delver.jar is not in this folder", false));
            return facts;
        }
        boolean loader = game.loaderInstalled();
        facts.add(new Fact("Code mod loader", loader ? "installed"
                : game.backup().isFile() ? "not installed (an update or Steam's verify has removed it)" : "not installed", loader));
        String version = game.hdVersion();
        boolean workshop = game.hdFromWorkshop();
        boolean same = version != null && (workshop || version.equals(Game.payloadVersion()));
        facts.add(new Fact("Delver HD mod", version == null ? "not installed"
                : workshop ? "from the Steam Workshop (" + version + ")"
                : same ? "installed, same as this app's (" + version + ")"
                : "installed, but " + version + "; this app has " + Game.payloadVersion(), same));
        boolean on = version != null && game.modEnabled(game.hdKey());
        facts.add(new Fact("Switched on in the game's Mods list", on ? "yes" : "no", on));
        facts.add(new Fact("Post processing on with the HD filter", game.filterChosen() ? "yes" : "no", game.filterChosen()));
        boolean running = game.running() != null;
        facts.add(new Fact("Delver running", running ? "yes" : "no", true));
        return facts;
    }

    static String status(Game game) {
        StringBuilder text = new StringBuilder("Delver folder: " + game.folder);
        for (Fact fact : facts(game)) text.append('\n').append(fact.about).append(": ").append(fact.stands);
        return text.toString();
    }

    // ---- The look: the same as the Doom Delver importer's --------------------------------------------

    private static final Color BACK = new Color(0x1b1d22), CARD = new Color(0x25282f), FIELD = new Color(0x1f2228),
            LINE = new Color(0x363a44), TEXT = new Color(0xe8e9ec), DIM = new Color(0x9aa0ab),
            ACCENT = new Color(0xe07a2f), ACCENT_HOT = new Color(0xf08f45), BUTTON = new Color(0x333842), BUTTON_HOT = new Color(0x414753),
            CHOSEN = new Color(0x4a3524), GOOD = new Color(0x6fbf73), WANTING = new Color(0xe0a23a);

    private static Font font(int style, float size) {
        for (String name : new String[] {"Segoe UI", "SF Pro Text", "Helvetica Neue", "Noto Sans", Font.SANS_SERIF}) {
            Font f = new Font(name, style, Math.round(size));
            if (f.getFamily().equalsIgnoreCase(name) || name.equals(Font.SANS_SERIF)) return f.deriveFont(size);
        }
        return new Font(Font.SANS_SERIF, style, Math.round(size));
    }

    private static Graphics2D smooth(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        return g;
    }

    /** A flat button with rounded corners: the accent colour for the main action, grey for the rest. */
    private static final class Flat extends JButton {
        private final boolean primary;
        private boolean hot, chosen, tab, side;

        Flat(String text, boolean primary) {
            super(text);
            this.primary = primary;
            setContentAreaFilled(false);
            setFocusPainted(false);
            setBorderPainted(false);
            setOpaque(false);
            setFont(font(primary ? Font.BOLD : Font.PLAIN, primary ? 14f : 12.5f));
            setBorder(BorderFactory.createEmptyBorder(primary ? 9 : 6, primary ? 22 : 13, primary ? 9 : 6, primary ? 22 : 13));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hot = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hot = false;
                    repaint();
                }
            });
        }

        /** For a button that is one of a set of choices: marks it as the one chosen. */
        void setChosen(boolean chosen) {
            this.chosen = chosen;
            if (tab) setFont(font(chosen ? Font.BOLD : Font.PLAIN, getFont().getSize2D()));
            repaint();
        }

        /** Drawn as a tab: words only, the chosen one bright and underlined, on a bar with a line under it. */
        Flat asTab(float size) {
            tab = true;
            setFont(font(Font.PLAIN, size));
            setBorder(BorderFactory.createEmptyBorder(7, 12, 9, 12));
            return this;
        }

        /** Drawn as one of a list of tabs down the side: the chosen one on a lighter ground, with a bar at its left. */
        Flat asSideTab() {
            tab = side = true;
            setFont(font(Font.PLAIN, 13f));
            setHorizontalAlignment(LEFT);
            setBorder(BorderFactory.createEmptyBorder(5, 13, 5, 8));
            return this;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = smooth(g0);
            if (side) {
                if (chosen || hot) {
                    g.setColor(chosen ? BUTTON : new Color(0x2c3038));
                    g.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
                }
                if (chosen) {
                    g.setColor(ACCENT);
                    g.fillRoundRect(0, 5, 3, getHeight() - 10, 3, 3);
                }
                g.dispose();
                setForeground(chosen || hot ? TEXT : DIM);
                super.paintComponent(g0);
                return;
            }
            if (tab) {
                // A tab: no box; the chosen one is underlined in the accent colour, on the bar's line.
                if (chosen) {
                    g.setColor(ACCENT);
                    g.fillRect(4, getHeight() - 3, getWidth() - 8, 3);
                } else if (hot) {
                    g.setColor(LINE.brighter());
                    g.fillRect(4, getHeight() - 2, getWidth() - 8, 2);
                }
                g.dispose();
                setForeground(chosen ? TEXT : hot ? TEXT : DIM);
                super.paintComponent(g0);
                return;
            }
            Color fill = primary ? (hot ? ACCENT_HOT : ACCENT) : chosen ? CHOSEN : (hot ? BUTTON_HOT : BUTTON);
            if (!isEnabled()) fill = new Color(0x2c3038);
            else if (getModel().isPressed()) fill = fill.darker();
            g.setColor(fill);
            g.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
            if (chosen && isEnabled()) {
                // One of a set of choices, chosen: outlined in the accent colour.
                g.setColor(ACCENT);
                g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
            }
            g.dispose();
            setForeground(!isEnabled() ? new Color(0x6c727d) : primary ? Color.WHITE : chosen ? ACCENT_HOT : TEXT);
            super.paintComponent(g0);
        }
    }

    /** A row of tabs, on a thin line that runs the width of the row. */
    private static JPanel tabBar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(LINE);
                g.fillRect(0, getHeight() - 1, getWidth(), 1);
            }
        };
        bar.setOpaque(false);
        return bar;
    }

    /** A drop-down list in the app's colours: a dark field with a thin border, a small arrow, a dark list. */
    private static <T> JComboBox<T> styled(final JComboBox<T> box) {
        box.setUI(new javax.swing.plaf.basic.BasicComboBoxUI() {
            @Override
            protected JButton createArrowButton() {
                JButton arrow = new JButton() {
                    @Override
                    protected void paintComponent(Graphics g0) {
                        Graphics2D g = smooth(g0);
                        int cx = getWidth() / 2, cy = getHeight() / 2;
                        g.setColor(DIM);
                        g.setStroke(new java.awt.BasicStroke(1.6f));
                        g.drawLine(cx - 4, cy - 2, cx, cy + 2);
                        g.drawLine(cx, cy + 2, cx + 4, cy - 2);
                        g.dispose();
                    }
                };
                arrow.setBorder(BorderFactory.createEmptyBorder());
                arrow.setContentAreaFilled(false);
                arrow.setFocusable(false);
                arrow.setPreferredSize(new Dimension(26, 26));
                return arrow;
            }

            @Override
            public void paintCurrentValueBackground(Graphics g, java.awt.Rectangle bounds, boolean hasFocus) {
                g.setColor(FIELD);
                g.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
            }

            @Override
            protected javax.swing.plaf.basic.ComboPopup createPopup() {
                javax.swing.plaf.basic.BasicComboPopup popup = new javax.swing.plaf.basic.BasicComboPopup(comboBox);
                popup.setBorder(BorderFactory.createLineBorder(LINE));
                popup.getList().setBackground(FIELD);
                popup.getList().setForeground(TEXT);
                popup.getList().setSelectionBackground(CHOSEN);
                popup.getList().setSelectionForeground(TEXT);
                return popup;
            }
        });
        box.setBackground(FIELD);
        box.setForeground(TEXT);
        box.setFont(font(Font.PLAIN, 13f));
        box.setBorder(BorderFactory.createLineBorder(LINE));
        box.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        box.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index, boolean selected, boolean focus) {
                JLabel made = (JLabel) super.getListCellRendererComponent(list, value, index, selected, false);
                made.setBorder(BorderFactory.createEmptyBorder(5, 9, 5, 9));
                made.setBackground(selected && index >= 0 ? CHOSEN : FIELD);
                made.setForeground(TEXT);
                made.setFont(font(Font.PLAIN, 13f));
                return made;
            }
        });
        return box;
    }

    /** A scroll pane with no border and a thin flat scroll bar. */
    private static JScrollPane scroll(Component c, final Color behind) {
        JScrollPane sp = new JScrollPane(c);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.getViewport().setBackground(behind);
        sp.setBackground(behind);
        for (JScrollBar bar : new JScrollBar[] {sp.getVerticalScrollBar(), sp.getHorizontalScrollBar()}) {
            bar.setPreferredSize(new Dimension(10, 10));
            bar.setBackground(behind);
            bar.setUnitIncrement(16);
            bar.setUI(new BasicScrollBarUI() {
                @Override
                protected void configureScrollBarColors() {
                    thumbColor = new Color(0x4a505c);
                    trackColor = behind;
                }

                @Override
                protected JButton createDecreaseButton(int o) {
                    return none();
                }

                @Override
                protected JButton createIncreaseButton(int o) {
                    return none();
                }

                private JButton none() {
                    JButton b = new JButton();
                    b.setPreferredSize(new Dimension(0, 0));
                    return b;
                }

                @Override
                protected void paintThumb(Graphics g0, JComponent c2, Rectangle r) {
                    Graphics2D g = smooth(g0);
                    g.setColor(thumbColor);
                    g.fillRoundRect(r.x + 2, r.y + 2, r.width - 4, r.height - 4, 6, 6);
                    g.dispose();
                }
            });
        }
        return sp;
    }

    /** A card: a small heading over its content, on a rounded panel. */
    private static JPanel titled(String title, Component c) {
        JPanel card = new JPanel(new BorderLayout(0, 8)) {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = smooth(g0);
                g.setColor(CARD);
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                g.dispose();
            }
        };
        card.setOpaque(false);
        card.setBorder(BorderFactory.createEmptyBorder(12, 14, 14, 14));
        JLabel head = new JLabel(title.toUpperCase(Locale.ROOT));
        head.setFont(font(Font.BOLD, 11f));
        head.setForeground(DIM);
        card.add(head, BorderLayout.NORTH);
        card.add(c, BorderLayout.CENTER);
        return card;
    }

    private static JPanel clear(LayoutManager layout) {
        JPanel p = new JPanel(layout);
        p.setOpaque(false);
        return p;
    }

    private static JLabel label(String text, Color colour, int style, float size) {
        JLabel made = new JLabel(text);
        made.setForeground(colour);
        made.setFont(font(style, size));
        return made;
    }

    private static JTextField field() {
        JTextField made = new JTextField();
        made.setBackground(FIELD);
        made.setForeground(TEXT);
        made.setCaretColor(TEXT);
        made.setFont(font(Font.PLAIN, 13f));
        made.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LINE), BorderFactory.createEmptyBorder(6, 9, 6, 9)));
        return made;
    }

    /** Words that wrap to the width they are given. */
    private static JTextArea words(String text, Color colour) {
        JTextArea made = new JTextArea(text);
        made.setLineWrap(true);
        made.setWrapStyleWord(true);
        made.setEditable(false);
        made.setFocusable(false);
        made.setOpaque(false);
        made.setForeground(colour);
        made.setFont(font(Font.PLAIN, 12.5f));
        made.setBorder(BorderFactory.createEmptyBorder());
        return made;
    }

    private static JCheckBox tick(String text, boolean on) {
        JCheckBox made = new JCheckBox(text, on);
        made.setOpaque(false);
        made.setForeground(TEXT);
        made.setFont(font(Font.PLAIN, 12.5f));
        made.setFocusPainted(false);
        return made;
    }

    /** A slider drawn as a thin line, filled in the accent colour up to a round handle. */
    private static JSlider slider() {
        final JSlider made = new JSlider(0, STEPS);
        made.setOpaque(false);
        made.setFocusable(false);
        made.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        made.setUI(new BasicSliderUI(made) {
            @Override
            protected Dimension getThumbSize() {
                return new Dimension(14, 14);
            }

            @Override
            public void paintTrack(Graphics g0) {
                Graphics2D g = smooth(g0);
                int y = trackRect.y + trackRect.height / 2 - 2;
                g.setColor(made.isEnabled() ? LINE : new Color(0x2c3038));
                g.fillRoundRect(trackRect.x, y, trackRect.width, 4, 4, 4);
                if (made.isEnabled()) {
                    g.setColor(ACCENT);
                    g.fillRoundRect(trackRect.x, y, thumbRect.x + thumbRect.width / 2 - trackRect.x, 4, 4, 4);
                }
                g.dispose();
            }

            @Override
            public void paintThumb(Graphics g0) {
                Graphics2D g = smooth(g0);
                g.setColor(made.isEnabled() ? TEXT : new Color(0x6c727d));
                g.fillOval(thumbRect.x, thumbRect.y, thumbRect.width - 1, thumbRect.height - 1);
                g.dispose();
            }

            @Override
            public void paintFocus(Graphics g) {
                // No dotted box.
            }
        });
        return made;
    }

    /** An on/off switch: a pill, the accent colour with its knob to the right when on, grey to the left when off. */
    private static final class Switch extends JCheckBox {
        Switch() {
            setOpaque(false);
            setFocusPainted(false);
            setBorderPainted(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(40, 22));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = smooth(g0);
            int w = 36, h = 18, y = (getHeight() - h) / 2;
            boolean on = isSelected();
            g.setColor(!isEnabled() ? new Color(0x2c3038) : on ? ACCENT : LINE);
            g.fillRoundRect(0, y, w, h, h, h);
            g.setColor(isEnabled() ? TEXT : new Color(0x6c727d));
            g.fillOval(on ? w - h + 2 : 2, y + 2, h - 4, h - 4);
            g.dispose();
        }
    }

    /** How much a strength changes the picture, as three bars: all lit for a lot, none for hardly at all. */
    private static final class Mark extends JComponent {
        private final int effect;

        Mark(int effect) {
            this.effect = effect;
            setPreferredSize(new Dimension(16, 14));
            setMinimumSize(getPreferredSize());
            setToolTipText(Settings.EFFECTS[effect]);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = smooth(g0);
            for (int i = 0; i < 3; i++) {
                int high = 5 + 4 * i;
                g.setColor(i < effect ? ACCENT : LINE.brighter());
                g.fillRoundRect(i * 5, getHeight() - high, 4, high, 2, 2);
            }
            g.dispose();
        }
    }

    // ---- The window -------------------------------------------------------------------------------

    private static final int STEPS = 200;
    /** The pages, in the order they are used: play; tune the HD effects; make texture packs; set the game up. */
    private static final String[] PAGES = {"Play", "HD settings", "Texture packs", "Setup"};

    private Game game;
    private JFrame frame;
    private JPanel pages;
    private final List<Flat> pageButtons = new ArrayList<Flat>();
    private JTextField folderField;
    private JPanel factList;
    private JLabel working;
    private JTextArea packLog;
    private JPanel packList;
    private JTextField packField, fallbackField, nameField;
    private final List<Flat> sizeButtons = new ArrayList<Flat>();
    private String size;
    private JLabel settingsNote;
    private JPanel savedRow;
    private JCheckBox applyAtOnce;
    private boolean showing;
    private final Map<String, JSlider> sliders = new LinkedHashMap<String, JSlider>();
    private final Map<String, Switch> switches = new LinkedHashMap<String, Switch>();
    private final Map<String, JLabel> readings = new LinkedHashMap<String, JLabel>();
    private final List<JButton> buttons = new ArrayList<JButton>();
    /** The exact value each slider was last set to; a slider left where it was put keeps it. */
    private final Map<String, Double> exact = new LinkedHashMap<String, Double>();

    private App(Game game) {
        this.game = game;
    }

    private void show() {
        frame = new JFrame("DelverHD");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBackground(BACK);
        root.setBorder(BorderFactory.createEmptyBorder(16, 16, 14, 16));

        JPanel head = clear(new BorderLayout(0, 6));
        head.add(label("DelverHD", TEXT, Font.BOLD, 22f), BorderLayout.NORTH);
        head.add(label("Plays Delver with Delver HD, tunes its effects, turns Minecraft resource packs into Delver textures, and sets the game up.",
                DIM, Font.PLAIN, 12.5f), BorderLayout.CENTER);
        JPanel bar = tabBar();
        for (int i = 0; i < PAGES.length; i++) {
            final int page = i;
            Flat tab = new Flat(PAGES[i], false).asTab(14.5f);
            tab.addActionListener(e -> select(page));
            pageButtons.add(tab);
            bar.add(tab);
        }
        working = label(" ", ACCENT_HOT, Font.PLAIN, 12.5f);
        JPanel barRow = tabBar();
        barRow.setLayout(new BorderLayout());
        barRow.add(bar, BorderLayout.WEST);
        barRow.add(working, BorderLayout.EAST);

        JPanel top = clear(new BorderLayout(0, 12));
        top.add(head, BorderLayout.NORTH);
        top.add(barRow, BorderLayout.SOUTH);

        pages = clear(new CardLayout());
        pages.add(playPage(), "0");
        pages.add(settingsPage(), "1");
        pages.add(packPage(), "2");
        pages.add(setupPage(), "3");

        root.add(top, BorderLayout.NORTH);
        root.add(pages, BorderLayout.CENTER);
        frame.setContentPane(root);
        frame.setSize(1020, 820);
        frame.setMinimumSize(new Dimension(1000, 600));
        frame.setLocationRelativeTo(null);
        select(0);
        refresh();
        frame.setVisible(true);
        // The Play page follows the game: whether it runs, and what it needs.
        new javax.swing.Timer(4000, e -> {
            if (page == 0 && !busy && frame.isShowing()) refreshPlay();
        }).start();
    }

    private void select(int page) {
        this.page = page;
        ((CardLayout) pages.getLayout()).show(pages, String.valueOf(page));
        for (int i = 0; i < pageButtons.size(); i++) pageButtons.get(i).setChosen(i == page);
    }

    private void chooseFolder() {
        JFileChooser chooser = new JFileChooser(game.folder);
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("The folder that holds delver.jar");
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        game = new Game(chooser.getSelectedFile());
        if (folderField != null) folderField.setText(game.folder.getPath());
        if (game.found()) REMEMBERED.put("game", game.folder.getPath());
        refresh();
    }

    private JButton button(String text, boolean primary, Runnable action) {
        JButton made = new Flat(text, primary);
        made.addActionListener(e -> action.run());
        buttons.add(made);
        return made;
    }

    private void say(String message, int kind) {
        JOptionPane.showMessageDialog(frame, message, "DelverHD", kind);
    }

    private interface Job {
        void run() throws Exception;
    }

    /** Runs a job off the window's thread with the buttons held, then shows what went wrong, if anything. */
    private void work(final String doing, boolean needsGameClosed, final Job job) {
        if (!game.found()) {
            say("Choose the folder that holds delver.jar first.", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (needsGameClosed && game.running() != null) {
            say("Delver is running. Close it first, then try again, or use Restart Delver on the Play page.", JOptionPane.WARNING_MESSAGE);
            return;
        }
        busy = true;
        for (JButton each : buttons) each.setEnabled(false);
        working.setText(doing + "...");
        new SwingWorker<Void, Void>() {
            private Exception problem;

            @Override
            protected Void doInBackground() {
                try {
                    job.run();
                } catch (Exception failed) {
                    problem = failed;
                }
                return null;
            }

            @Override
            protected void done() {
                busy = false;
                for (JButton each : buttons) each.setEnabled(true);
                working.setText(problem == null ? doing + ": done" : " ");
                refresh();
                if (problem != null) say(doing + " did not finish:\n" + problem.getMessage(), JOptionPane.ERROR_MESSAGE);
            }
        }.execute();
    }

    private void refresh() {
        refreshPlay();
        refreshFacts();
        refreshPacks();
        refreshSettings();
    }

    // ---- Play -----------------------------------------------------------------------------------------

    private int page;
    private volatile boolean busy;
    /**
     * Mods switched on or off here while the game runs. The game writes its own list back as it plays,
     * so they wait here, and are written once it is closed (Restart Delver does that).
     */
    private final Map<String, Boolean> waiting = java.util.Collections.synchronizedMap(new LinkedHashMap<String, Boolean>());
    private JLabel headline, running;
    private JPanel noteList, lookList, modList;
    private Flat playButton;
    private JLabel playSays;
    private String shownMods = "";
    private boolean playRefreshing;

    /** Everything the Play page shows, worked out away from the window's thread. */
    private static final class PlayState {
        List<Mods.Mod> mods;
        List<Mods.Note> notes;
        Game.Running game;
        List<String> reasons;
        String by;
        Map<String, Mods.GetsAlong> along;
    }

    private Component playPage() {
        headline = label(" ", TEXT, Font.BOLD, 17f);
        running = label(" ", DIM, Font.PLAIN, 12.5f);
        noteList = clear(null);
        noteList.setLayout(new BoxLayout(noteList, BoxLayout.Y_AXIS));
        JPanel status = clear(new BorderLayout(0, 6));
        JPanel heads = clear(new BorderLayout(0, 2));
        heads.add(headline, BorderLayout.NORTH);
        heads.add(running, BorderLayout.SOUTH);
        status.add(heads, BorderLayout.NORTH);
        status.add(noteList, BorderLayout.CENTER);

        lookList = clear(null);
        lookList.setLayout(new BoxLayout(lookList, BoxLayout.Y_AXIS));
        modList = clear(null);
        modList.setLayout(new BoxLayout(modList, BoxLayout.Y_AXIS));
        JScrollPane looks = scroll(lookList, CARD);
        JScrollPane others = scroll(modList, CARD);
        looks.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        others.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        JPanel choices = clear(new java.awt.GridLayout(1, 2, 12, 0));
        choices.add(titled("Look", looks));
        choices.add(titled("Other mods, in the order the game loads them", others));

        playButton = new Flat("Play", true);
        playButton.setFont(font(Font.BOLD, 15f));
        playButton.addActionListener(e -> play());
        buttons.add(playButton);
        JPanel holder = clear(new BorderLayout());
        holder.setPreferredSize(new Dimension(220, 44));
        holder.add(playButton, BorderLayout.CENTER);
        playSays = label(" ", DIM, Font.PLAIN, 12.5f);
        JPanel foot = clear(new BorderLayout(14, 0));
        foot.add(holder, BorderLayout.WEST);
        foot.add(playSays, BorderLayout.CENTER);

        JPanel page = clear(new BorderLayout(0, 12));
        page.add(titled("Status", status), BorderLayout.NORTH);
        page.add(choices, BorderLayout.CENTER);
        page.add(foot, BorderLayout.SOUTH);
        return page;
    }

    /** Whether a mod is on: as waiting here, else as the game's list has it; null when it isn't in the list. */
    private Boolean isOn(String key) {
        Boolean wanted = waiting.get(key);
        return wanted != null ? wanted : game.modSwitches().containsKey(key) ? game.modSwitches().get(key) : Boolean.TRUE;
    }

    /** Switches a mod on or off: at once when the game is closed, otherwise once it is restarted. */
    private void switchMod(String key, boolean on) {
        try {
            if (game.running() != null) waiting.put(key, on);
            else {
                waiting.remove(key);
                game.setModEnabled(key, on);
            }
        } catch (IOException problem) {
            say(problem.getMessage(), JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Makes a converted pack the look, or Delver's own textures for null. */
    private void chooseLook(String packKey) {
        List<Mods.Mod> mods = Mods.all(game, waiting);
        Mods.Mod pack = packKey == null ? null : Mods.find(mods, packKey);
        // A running game with Delver HD in it changes its look as it runs: it watches the list for these.
        boolean live = game.running() != null && game.changesLookLive(mods);
        for (Map.Entry<String, Boolean> each : Mods.switchesFor(mods, pack).entrySet()) {
            if (!live) switchMod(each.getKey(), each.getValue());
            else {
                try {
                    waiting.remove(each.getKey());
                    game.setModEnabled(each.getKey(), each.getValue());
                } catch (IOException problem) {
                    say(problem.getMessage(), JOptionPane.ERROR_MESSAGE);
                    break;
                }
            }
        }
        refresh();
        // A look can bring an HD setup with it (tied on the HD settings page).
        bringSetupFor(packKey);
    }

    private void refreshPlay() {
        if (headline == null || playRefreshing) return;
        playRefreshing = true;
        final Game asked = game;
        new SwingWorker<PlayState, Void>() {
            @Override
            protected PlayState doInBackground() {
                PlayState state = new PlayState();
                if (!asked.found()) return state;
                state.mods = Mods.all(asked, new LinkedHashMap<String, Boolean>(waiting));
                state.notes = Mods.check(asked, state.mods);
                state.game = asked.running();
                state.reasons = state.game == null ? new ArrayList<String>()
                        : Mods.restartReasons(asked, state.mods, state.game.started, !waiting.isEmpty());
                state.by = asked.launchedBy();
                state.along = Mods.getsAlong(state.mods);
                return state;
            }

            @Override
            protected void done() {
                playRefreshing = false;
                try {
                    if (asked == game) showPlay(get());
                } catch (Exception problem) {
                    headline.setText("Couldn't look at the game: " + problem.getMessage());
                }
            }
        }.execute();
    }

    private void showPlay(PlayState state) {
        if (state.mods == null) {
            headline.setForeground(WANTING);
            headline.setText("Delver isn't in this folder");
            running.setText("Choose the folder that holds delver.jar (it is also on the Setup page).");
            noteList.removeAll();
            lookList.removeAll();
            modList.removeAll();
            shownMods = "";
            playButton.setText("Choose the Delver folder...");
            playSays.setText("Usually Steam\\steamapps\\common\\Delver.");
            return;
        }
        int problems = 0, fixes = 0;
        for (Mods.Note note : state.notes) {
            if (note.kind == Mods.Kind.PROBLEM) problems++;
            else if (note.kind == Mods.Kind.FIX) fixes++;
        }
        headline.setForeground(problems > 0 ? WANTING : GOOD);
        String things = fixes == 1 ? "one thing" : fixes + " things";
        headline.setText(problems > 0 ? problems + (problems == 1 ? " thing" : " things") + " for you to look at"
                : fixes == 0 ? (state.game == null ? "Ready to play" : "All set")
                : state.game == null || !state.reasons.isEmpty() ? "Ready. Play puts " + things + " right first:"
                : "All set. Next time it starts, Play puts " + things + " right first:");
        if (state.game == null) running.setText("Delver isn't running.");
        else {
            String since = new java.text.SimpleDateFormat("h:mm a").format(new java.util.Date(state.game.started));
            running.setText("Delver is running (since " + since + ")" + (state.reasons.isEmpty()
                    ? ", showing everything chosen here." : ". It needs a restart to show this: " + String.join("; ", state.reasons) + "."));
        }
        running.setForeground(state.game != null && !state.reasons.isEmpty() ? WANTING : DIM);

        noteList.removeAll();
        for (Mods.Note note : state.notes) {
            Color colour = note.kind == Mods.Kind.PROBLEM ? WANTING : note.kind == Mods.Kind.FIX ? ACCENT_HOT : DIM;
            noteList.add(noteRow(note.text, colour));
        }
        noteList.revalidate();
        noteList.repaint();

        // The choices are only made again when the mods themselves change, not under the pointer.
        StringBuilder sign = new StringBuilder();
        for (Mods.Mod mod : state.mods) sign.append(mod.key).append(mod.on).append(mod.missing()).append(mod.old).append('|');
        if (!sign.toString().equals(shownMods)) {
            shownMods = sign.toString();
            showChoices(state.mods, state.along);
        }

        if (state.game == null) {
            playButton.setText("Play");
            playSays.setText("Starts Delver through " + state.by + (fixes > 0 ? ", after putting the things above right." : "."));
        } else if (!state.reasons.isEmpty()) {
            playButton.setText("Restart Delver");
            playSays.setText("Closes Delver, puts in what it needs, and starts it again.");
        } else {
            playButton.setText("Delver is running");
            playSays.setText("HD settings and the look change as it runs. Other mods chosen here wait until it restarts.");
        }
    }

    private JPanel noteRow(String text, final Color colour) {
        JPanel row = clear(new BorderLayout(10, 0));
        JComponent dot = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = smooth(g0);
                g.setColor(colour);
                g.fillOval(0, 5, 8, 8);
                g.dispose();
            }
        };
        dot.setPreferredSize(new Dimension(8, 14));
        JPanel dotHolder = clear(new BorderLayout());
        dotHolder.add(dot, BorderLayout.NORTH);
        row.add(dotHolder, BorderLayout.WEST);
        row.add(words(text, colour == DIM ? DIM : TEXT), BorderLayout.CENTER);
        row.setBorder(BorderFactory.createEmptyBorder(3, 0, 3, 0));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        return row;
    }

    private boolean buildingLook;

    private void showChoices(List<Mods.Mod> mods, Map<String, Mods.GetsAlong> along) {
        lookList.removeAll();
        modList.removeAll();
        buildingLook = true;
        Mods.Mod look = Mods.look(mods);
        Mods.Mod maps = Mods.find(mods, Mods.MAPS);

        // The textures: one at a time, so one list to choose from.
        final List<String> keys = new ArrayList<String>();
        final JComboBox<String> textures = styled(new JComboBox<String>());
        keys.add(null);
        textures.addItem("Delver's own textures");
        java.text.SimpleDateFormat day = new java.text.SimpleDateFormat("d MMM yyyy");
        String says = maps != null ? "With relief and shine from HD-Maps." : "Make maps for them on Texture packs for relief and shine.";
        for (Mods.Mod mod : Mods.sorted(mods)) {
            if (!mod.pack || mod.missing()) continue;
            keys.add(mod.key);
            textures.addItem(mod.name);
            if (mod == look) {
                textures.setSelectedIndex(keys.size() - 1);
                says = "Minecraft pack, converted " + day.format(new java.util.Date(new File(mod.folder, "mcpack2delver-report.txt").lastModified()))
                        + (mod.old ? " by an older DelverHD; convert it again for plants and items at Delver's sizes and with the right pictures." : ".");
            }
        }
        if (look == null) textures.setSelectedIndex(0);
        textures.addActionListener(e -> {
            if (buildingLook || textures.getSelectedIndex() < 0) return;
            chooseLook(keys.get(textures.getSelectedIndex()));
        });
        lookList.add(left(heading("Textures")));
        lookList.add(left(sized(textures)));
        lookList.add(left(flush(small(says, DIM))));

        // The HD config that comes with these textures, if any.
        final String lookKey = look == null ? LOOK_OWN : look.key;
        final JComboBox<String> config = styled(new JComboBox<String>());
        config.setMaximumRowCount(20);
        config.addItem(KEEP_CONFIG);
        for (String name : Settings.setupNames()) config.addItem(name);
        String tied = REMEMBERED.get(lookPreference(lookKey), null);
        config.setSelectedItem(tied != null ? tied : KEEP_CONFIG);
        if (config.getSelectedItem() == null) config.setSelectedIndex(0);
        config.addActionListener(e -> {
            if (buildingLook || config.getSelectedItem() == null) return;
            String chosen = (String) config.getSelectedItem();
            if (KEEP_CONFIG.equals(chosen)) REMEMBERED.remove(lookPreference(lookKey));
            else {
                REMEMBERED.put(lookPreference(lookKey), chosen);
                bringSetupFor(lookKey.equals(LOOK_OWN) ? null : lookKey);
            }
        });
        lookList.add(Box.createVerticalStrut(10));
        lookList.add(left(heading("HD config with these textures")));
        lookList.add(left(sized(config)));
        lookList.add(left(flush(small("Chosen with these textures each time you pick them. Make and tune configs on HD settings.", DIM))));

        Flat more = new Flat("Convert a Minecraft pack...", false);
        more.addActionListener(e -> select(2));
        JPanel moreRow = clear(new FlowLayout(FlowLayout.LEFT, 0, 10));
        moreRow.add(more);
        lookList.add(left(moreRow));
        buildingLook = false;

        // The other mods, as the game loads them: top to bottom, a lower one winning where two change the same picture.
        int shown = 0;
        for (final Mods.Mod mod : mods) {
            if (mod.isLook() || mod.isHd()) continue;
            shown++;
            final JCheckBox box = tick(shown + ".  " + mod.name, mod.on);
            box.setToolTipText(mod.folder.getPath());
            box.addActionListener(e -> {
                switchMod(mod.key, box.isSelected());
                refresh();
            });
            modList.add(left(box));
            Mods.GetsAlong how = along == null ? null : along.get(mod.key);
            String where = mod.workshop ? "Workshop" : "mods\\" + mod.folder.getName();
            if (how == null) modList.add(left(small(where, DIM)));
            else modList.add(left(small(where + "  \u00b7  " + how.text,
                    how.kind == Mods.GetsAlong.Kind.GOOD ? GOOD : how.kind == Mods.GetsAlong.Kind.CLASH ? WANTING : DIM)));
        }
        if (shown == 0) modList.add(left(small("No other mods. Mods from the Steam Workshop show here once you subscribe.", DIM)));
        else modList.add(left(small("Delver loads them top to bottom (its own folder in name order, then the Workshop); where two change "
                + "the same picture, the lower one shows.", DIM)));
        lookList.revalidate();
        lookList.repaint();
        modList.revalidate();
        modList.repaint();
    }

    private static JLabel flush(JLabel made) {
        made.setBorder(BorderFactory.createEmptyBorder(4, 0, 6, 0));
        return made;
    }

    private static final String KEEP_CONFIG = "None: keep the config that is set";

    private static JLabel heading(String text) {
        JLabel made = label(text.toUpperCase(), DIM, Font.BOLD, 11f);
        made.setBorder(BorderFactory.createEmptyBorder(4, 0, 5, 0));
        return made;
    }

    /** A drop-down as wide as the card allows, up to a point. */
    private static JComponent sized(JComboBox<String> box) {
        JPanel holder = clear(new BorderLayout());
        holder.add(box, BorderLayout.CENTER);
        holder.setPreferredSize(new Dimension(360, 32));
        holder.setMaximumSize(new Dimension(380, 32));
        return holder;
    }

    /** A line of small words under a choice, wrapped to the card's width, in the colour given. */
    private static JLabel small(String text, Color colour) {
        JLabel made = label("<html><div style='width:330px'>" + text.replace("&", "&amp;").replace("<", "&lt;") + "</div></html>",
                colour, Font.PLAIN, 11.5f);
        made.setBorder(BorderFactory.createEmptyBorder(3, 24, 6, 0));
        return made;
    }

    private static void styleChoice(javax.swing.JRadioButton made) {
        made.setOpaque(false);
        made.setForeground(TEXT);
        made.setFont(font(Font.PLAIN, 13f));
        made.setFocusPainted(false);
    }

    private Component choice(javax.swing.ButtonGroup group, String name, boolean chosen, String says, final String key) {
        javax.swing.JRadioButton made = new javax.swing.JRadioButton(name, chosen);
        made.setOpaque(false);
        made.setForeground(TEXT);
        made.setFont(font(Font.PLAIN, 13f));
        made.setFocusPainted(false);
        made.addActionListener(e -> chooseLook(key));
        group.add(made);
        JPanel both = clear(new BorderLayout());
        both.add(made, BorderLayout.NORTH);
        both.add(hint(says), BorderLayout.CENTER);
        return left(both);
    }

    private static JLabel hint(String text) {
        // Wrapped to the width of the lists on the Play page, so no words are cut off.
        JLabel made = label("<html><div style='width:300px'>" + text.replace("&", "&amp;").replace("<", "&lt;") + "</div></html>",
                DIM, Font.PLAIN, 11.5f);
        made.setBorder(BorderFactory.createEmptyBorder(0, 24, 4, 0));
        return made;
    }

    private static JComponent left(JComponent c) {
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
        return c;
    }

    /** Play, or restart the game so it shows what is chosen here. */
    private void play() {
        if (!game.found()) {
            chooseFolder();
            return;
        }
        game.lookAgain();
        final Game.Running was = game.running();
        if (was != null) {
            List<String> reasons = Mods.restartReasons(game, Mods.all(game, waiting), was.started, !waiting.isEmpty());
            if (reasons.isEmpty()) {
                say("Delver is running and shows everything chosen here.", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            int answer = JOptionPane.showConfirmDialog(frame, "Delver needs a restart to show this:\n  " + String.join("\n  ", reasons)
                    + "\n\nRestart it now? Delver is asked to close (and you're asked before it is ended if it\n"
                    + "won't), so anything since "
                    + "you last saved (by taking the stairs) may be lost.", "DelverHD", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
            if (answer != JOptionPane.OK_OPTION) return;
        }
        work(was != null ? "Restarting Delver" : "Starting Delver", false, () -> {
            if (was != null) close(was);
            prepare(game, waiting);
            doomMaps(game);
            game.launch();
        });
    }

    /** Closes the running game, asking to end it if it won't close by itself. */
    private void close(Game.Running was) throws Exception {
        game.stop(was, false);
        if (!waitClosed(6000)) {   // Delver often ignores being asked; then it is ended, with leave
            final boolean[] force = new boolean[1];
            SwingUtilities.invokeAndWait(() -> force[0] = JOptionPane.showConfirmDialog(frame,
                    "Delver hasn't closed. End it now? Anything since you last saved is lost.", "DelverHD",
                    JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION);
            if (!force[0]) throw new IOException("Delver is still running, so nothing was changed.");
            Game.Running still = game.running();
            if (still != null) game.stop(still, true);
            if (!waitClosed(8000)) throw new IOException("Delver could not be closed. Close it yourself, then press Play.");
        }
        Thread.sleep(1000);   // for the files it held to be let go
    }

    private boolean waitClosed(long within) throws InterruptedException {
        long until = System.currentTimeMillis() + within;
        while (System.currentTimeMillis() < until) {
            Thread.sleep(500);
            game.lookAgain();
            if (game.running() == null) return true;
        }
        return false;
    }

    /**
     * With the game closed: writes the mods chosen, puts right what Play said it would (one texture
     * pack, HD-Maps only with Delver's own textures, gone mods switched off), and, with Delver HD on,
     * installs or updates the loader and the mod and chooses the HD filter.
     */
    static void prepare(Game game, Map<String, Boolean> waiting) throws IOException {
        Map<String, Boolean> chosen;
        synchronized (waiting) {
            chosen = new LinkedHashMap<String, Boolean>(waiting);
            waiting.clear();
        }
        for (Map.Entry<String, Boolean> each : chosen.entrySet()) game.setModEnabled(each.getKey(), each.getValue());
        List<Mods.Mod> mods = Mods.all(game, new LinkedHashMap<String, Boolean>());
        for (Map.Entry<String, Boolean> each : Mods.switchesFor(mods, Mods.look(mods)).entrySet()) {
            game.setModEnabled(each.getKey(), each.getValue());
        }
        for (Mods.Mod mod : mods) if (mod.on && mod.missing()) game.setModEnabled(mod.key, false);
        Mods.Mod hd = Mods.find(mods, game.hdKey());
        if (hd == null || hd.on) {
            if (!game.loaderCurrent()) game.installLoader();
            // A Workshop copy is Steam's to update; it only needs a copy in the mods folder switched off and
            // the settings written into it again (a Workshop update puts back the files as shipped).
            if (game.hdFromWorkshop() || !Game.payloadVersion().equals(game.hdVersion())) game.installHd();
            game.setModEnabled(game.hdKey(), true);
            if (!game.filterChosen()) game.chooseFilter();
        }
    }

    /**
     * Makes maps for the Doom textures in Doom Delver's My Maps folder when it has textures they don't cover
     * yet (an import added some), so Delver HD lights them as it does Delver's own. Run before the game
     * starts; it never stops the game starting. Says what it did, or null when there was nothing to do.
     */
    static String doomMaps(Game game) {
        File mod = new File(game.folder, "mods/" + MapMaker.DOOM_MAPS);
        try {
            if (!mod.isDirectory() || !MapMaker.doomStale(mod)) return null;
            return "Doom maps: " + String.join("; ", MapMaker.forDoom(mod));
        } catch (Throwable problem) {
            return "Could not make maps for Doom Delver's textures: " + problem;
        }
    }

    // ---- Setup --------------------------------------------------------------------------------------

    private Component setupPage() {
        // Where the game is: chosen once, so kept here rather than over every page.
        folderField = field();
        folderField.setText(game.folder.getPath());
        folderField.setEditable(false);
        JPanel pick = clear(new BorderLayout(8, 0));
        pick.add(folderField, BorderLayout.CENTER);
        pick.add(button("Choose a folder...", false, this::chooseFolder), BorderLayout.EAST);

        factList = clear(new GridBagLayout());

        JPanel actions = clear(null);
        actions.setLayout(new BoxLayout(actions, BoxLayout.Y_AXIS));
        actions.add(action(button("Install or update everything", true, () -> work("Installing", true, () -> installEverything(game))),
                "The loader, the Delver HD mod, the mod switched on, and the HD filter chosen."));
        actions.add(Box.createVerticalStrut(8));
        actions.add(action(button("Remove the loader", false, () -> work("Removing the loader", true, () -> game.removeLoader())),
                "Puts the game's own delver.jar back. Delver HD then runs with its shader effects only."));
        actions.add(Box.createVerticalStrut(6));
        actions.add(action(button("Remove Delver HD", false, () -> work("Removing Delver HD", true, () -> game.removeHd())),
                "Deletes the mod's folder. Choose another filter in the game's options afterwards."));

        JTextArea about = words(
                "The loader lets mods run code, which the newer HD effects need. It adds two small files to delver.jar and keeps "
                + "the untouched jar beside it as delver.jar.original; none of the game's own code is changed.\n\n"
                + "With the loader in, any mod you switch on that has a \"java\" folder runs as code, with the same access to your PC "
                + "as the game. Only switch on mods you trust, Workshop ones included.\n\n"
                + "A game update, or Steam's \"verify integrity of game files\", removes the loader. Come back here and install again.", DIM);

        JPanel page = clear(new BorderLayout(0, 12));
        JPanel upper = clear(new BorderLayout(0, 12));
        JPanel where = clear(new BorderLayout(0, 12));
        where.add(titled("Delver folder (the one that holds delver.jar)", pick), BorderLayout.NORTH);
        where.add(titled("What is in place", factList), BorderLayout.CENTER);
        upper.add(where, BorderLayout.NORTH);
        upper.add(titled("Do", actions), BorderLayout.CENTER);
        page.add(upper, BorderLayout.NORTH);
        page.add(titled("About the loader", about), BorderLayout.CENTER);
        return page;
    }

    private static JPanel action(JButton button, String says) {
        JPanel row = clear(new BorderLayout(12, 0));
        JPanel holder = clear(new BorderLayout());
        holder.setPreferredSize(new Dimension(250, button.getPreferredSize().height));
        holder.add(button, BorderLayout.CENTER);
        row.add(holder, BorderLayout.WEST);
        row.add(label(says, DIM, Font.PLAIN, 12.5f), BorderLayout.CENTER);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, button.getPreferredSize().height));
        return row;
    }

    private void refreshFacts() {
        factList.removeAll();
        GridBagConstraints at = new GridBagConstraints();
        at.anchor = GridBagConstraints.WEST;
        at.insets = new Insets(3, 0, 3, 14);
        int line = 0;
        for (final Fact fact : facts(game)) {
            at.gridy = line++;
            at.gridx = 0;
            at.weightx = 0;
            factList.add(new JComponent() {
                {
                    setPreferredSize(new Dimension(10, 10));
                }

                @Override
                protected void paintComponent(Graphics g0) {
                    Graphics2D g = smooth(g0);
                    g.setColor(fact.good ? GOOD : WANTING);
                    g.fillOval(0, 0, 9, 9);
                    g.dispose();
                }
            }, at);
            at.gridx = 1;
            factList.add(label(fact.about, TEXT, Font.PLAIN, 13f), at);
            at.gridx = 2;
            at.weightx = 1;
            factList.add(label(fact.stands, fact.good ? DIM : WANTING, Font.PLAIN, 13f), at);
        }
        factList.revalidate();
        factList.repaint();
    }

    // ---- Texture packs --------------------------------------------------------------------------------

    private Component packPage() {
        JPanel form = clear(new GridBagLayout());
        GridBagConstraints at = new GridBagConstraints();
        at.insets = new Insets(4, 0, 4, 10);
        at.fill = GridBagConstraints.HORIZONTAL;
        at.anchor = GridBagConstraints.WEST;
        packField = field();
        fallbackField = field();
        nameField = field();
        addField(form, at, 0, "Resource pack", packField, true);
        addField(form, at, 1, "Fills gaps from (optional)", fallbackField, true);
        addField(form, at, 2, "Mod name (optional)", nameField, false);
        at.gridx = 0;
        at.gridy = 3;
        at.weightx = 0;
        form.add(label("Texture size in pixels", TEXT, Font.PLAIN, 12.5f), at);
        JPanel sizes = clear(new FlowLayout(FlowLayout.LEFT, 6, 0));
        for (final String choice : new String[] {"As the pack is", "32", "64", "128"}) {
            final Flat one = new Flat(choice, false);
            one.addActionListener(e -> {
                size = choice.length() > 3 ? null : choice;
                for (Flat each : sizeButtons) each.setChosen(each == one);
            });
            one.setChosen(choice.length() > 3);
            sizeButtons.add(one);
            sizes.add(one);
        }
        at.gridx = 1;
        at.fill = GridBagConstraints.NONE;
        form.add(sizes, at);
        at.gridy = 4;
        at.insets = new Insets(10, 0, 0, 10);
        form.add(button("Convert and install", true, this::convert), at);

        packLog = new JTextArea();
        packLog.setEditable(false);
        packLog.setBackground(FIELD);
        packLog.setForeground(TEXT);
        packLog.setCaretColor(TEXT);
        packLog.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        packLog.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        packLog.setText("A Minecraft Java Edition resource pack (.zip, folder or game .jar) becomes a Delver mod that repaints "
                + "walls, floors, ceilings, sprites and items. Pick the pack, then Convert and install. A pack that doesn't "
                + "cover every block can take the rest from a second pack, such as the default one.\n");

        packList = clear(null);
        packList.setLayout(new BoxLayout(packList, BoxLayout.Y_AXIS));
        JScrollPane list = scroll(packList, CARD);
        list.setPreferredSize(new Dimension(100, 110));

        JPanel own = clear(new BorderLayout(12, 0));
        JPanel holder = clear(new BorderLayout());
        holder.add(button("Make maps for Delver's own textures", false, () -> {
            packLog.setText("");
            work("Making maps", true, () -> {
                final List<String> made = MapMaker.forGame(game);
                game.setModEnabled("mods/" + MapMaker.MOD, true);
                // Doom Delver's imported textures too, beside them in its My Maps folder.
                File doom = new File(game.folder, "mods/" + MapMaker.DOOM_MAPS);
                final List<String> doomMade = doom.isDirectory() ? MapMaker.forDoom(doom) : null;
                SwingUtilities.invokeLater(() -> {
                    for (String line : made) packLog.append(line + "\n");
                    packLog.append("\nWritten to mods\\" + MapMaker.MOD + " and switched on. Delver HD uses them, with the loader, wherever no\n"
                            + "texture mod has replaced the sheet.\n");
                    if (doomMade != null) {
                        packLog.append("\n");
                        for (String line : doomMade) packLog.append(line + "\n");
                        packLog.append("Written beside Doom Delver's textures in mods\\" + MapMaker.DOOM_MAPS + ". When an import adds\n"
                                + "textures, they are made again as DelverHD starts the game.\n");
                    }
                });
            });
        }), BorderLayout.CENTER);
        own.add(holder, BorderLayout.WEST);
        own.add(words("Works out how each of the game's wall, floor and ceiling textures is shaped and how it shines, for Delver HD to light them by.",
                DIM), BorderLayout.CENTER);
        JPanel upper = clear(new BorderLayout(0, 12));
        upper.add(titled("Convert a pack", form), BorderLayout.NORTH);
        upper.add(titled("Without a pack", own), BorderLayout.SOUTH);

        JPanel page = clear(new BorderLayout(0, 12));
        page.add(upper, BorderLayout.NORTH);
        // Side by side under the forms, sharing what height is left: what the converter is doing, and the
        // packs it has made.
        packLog.setLineWrap(true);
        packLog.setWrapStyleWord(true);
        JScrollPane progress = scroll(packLog, FIELD);
        progress.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        list.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        JPanel lower = clear(new java.awt.GridLayout(1, 2, 12, 0));
        lower.add(titled("Progress", progress));
        lower.add(titled("Your converted packs (choose one on Play)", list));
        page.add(lower, BorderLayout.CENTER);
        return page;
    }

    private void addField(JPanel form, GridBagConstraints at, int line, String name, final JTextField field, boolean browse) {
        at.gridy = line;
        at.gridx = 0;
        at.weightx = 0;
        form.add(label(name, TEXT, Font.PLAIN, 12.5f), at);
        at.gridx = 1;
        at.weightx = 1;
        form.add(field, at);
        if (!browse) return;
        at.gridx = 2;
        at.weightx = 0;
        form.add(button("Choose a file...", false, () -> {
            JFileChooser chooser = new JFileChooser(REMEMBERED.get("packs", System.getProperty("user.home")));
            chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
            if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
            field.setText(chooser.getSelectedFile().getPath());
            REMEMBERED.put("packs", chooser.getSelectedFile().getParent());
        }), at);
    }

    private void convert() {
        final List<String> arguments = new ArrayList<String>();
        if (packField.getText().trim().isEmpty()) {
            say("Pick a resource pack first.", JOptionPane.WARNING_MESSAGE);
            return;
        }
        arguments.add(packField.getText().trim());
        if (!fallbackField.getText().trim().isEmpty()) arguments.add(fallbackField.getText().trim());
        arguments.add("--game");
        arguments.add(game.folder.getPath());
        arguments.add("--out");
        arguments.add(new File(game.folder, "mods").getPath());
        if (!nameField.getText().trim().isEmpty()) {
            arguments.add("--name");
            arguments.add(nameField.getText().trim());
        }
        if (size != null) {
            arguments.add("--size");
            arguments.add(size);
        }
        packLog.setText("");
        final long started = System.currentTimeMillis() - 2000;
        work("Converting", true, () -> {
            PrintStream before = System.out;
            System.setOut(new PrintStream(new OutputStream() {
                private final StringBuilder line = new StringBuilder();

                @Override
                public void write(int b) {
                    line.append((char) b);
                    if (b == '\n') {
                        final String text = line.toString();
                        line.setLength(0);
                        SwingUtilities.invokeLater(() -> packLog.append(text));
                    }
                }
            }, true));
            try {
                int result = mcpack2delver.Main.run(arguments.toArray(new String[0]));
                if (result != 0) throw new IOException("the converter stopped; see the text in the window");
                SwingUtilities.invokeLater(() -> offerNewPack(started));
            } finally {
                System.setOut(before);
            }
        });
    }

    /** The converted packs in the game: what each is, whether it shows now, and a way to delete it. */
    private void refreshPacks() {
        packList.removeAll();
        List<Mods.Mod> mods = game.found() ? Mods.all(game, waiting) : new ArrayList<Mods.Mod>();
        Mods.Mod look = Mods.look(mods);
        java.text.SimpleDateFormat day = new java.text.SimpleDateFormat("d MMM yyyy");
        int shown = 0;
        for (final Mods.Mod mod : Mods.sorted(mods)) {
            if (!mod.pack || mod.missing()) continue;
            String when = day.format(new java.util.Date(new File(mod.folder, "mcpack2delver-report.txt").lastModified()));
            JPanel row = clear(new BorderLayout(12, 0));
            JPanel says = clear(new BorderLayout(0, 1));
            JLabel name = label(mod.name, TEXT, Font.PLAIN, 13f);
            name.setToolTipText(mod.name);
            says.add(name, BorderLayout.NORTH);
            // One made by an older converter has some plants and items too big, or with the wrong picture, until
            // it is converted again.
            JLabel state = label("converted " + when + (mod == look ? ", showing now" : "") + (mod.old ? "; older converter, convert it again" : ""),
                    mod.old ? WANTING : mod == look ? GOOD : DIM, Font.PLAIN, 11.5f);
            if (mod.old) {
                state.setToolTipText("Converted by an older DelverHD, which left plants and some items bigger than Delver's own. "
                        + "Convert the pack again with the same name to replace it.");
            }
            says.add(state, BorderLayout.SOUTH);
            row.add(says, BorderLayout.CENTER);
            row.add(button("Delete", false, () -> deletePack(mod)), BorderLayout.EAST);
            row.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
            packList.add(left(row));
            shown++;
        }
        if (shown == 0) packList.add(left(label("No converted packs yet. Convert one above.", DIM, Font.PLAIN, 12.5f)));
        packList.revalidate();
        packList.repaint();
    }

    /** Deletes a converted pack's mod folder, with the game closed; Delver's own textures show if it was showing. */
    private void deletePack(final Mods.Mod mod) {
        int answer = JOptionPane.showConfirmDialog(frame, "Delete " + mod.name + "?\nIts folder, " + mod.folder.getPath()
                + ", is deleted. The pack you converted it from isn't touched.", "DelverHD", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) return;
        work("Deleting " + mod.name, true, () -> {
            game.setModEnabled(mod.key, false);
            waiting.remove(mod.key);
            java.nio.file.Path folder = mod.folder.toPath();
            java.util.List<java.nio.file.Path> all = new ArrayList<java.nio.file.Path>();
            try (java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(folder)) {
                walk.forEach(all::add);
            }
            java.util.Collections.reverse(all);   // what is inside a folder before the folder
            for (java.nio.file.Path each : all) java.nio.file.Files.deleteIfExists(each);
        });
    }

    /** After a pack is converted: offers to show it now. */
    private void offerNewPack(long since) {
        List<Mods.Mod> mods = Mods.all(game, waiting);
        Mods.Mod newest = null;
        long newestAt = since;
        for (Mods.Mod mod : mods) {
            if (!mod.pack || mod.missing()) continue;
            long at = new File(mod.folder, "mcpack2delver-report.txt").lastModified();
            if (at >= newestAt) {
                newestAt = at;
                newest = mod;
            }
        }
        if (newest == null) return;
        int answer = JOptionPane.showConfirmDialog(frame, newest.name + " is converted and in the game.\nShow it now?",
                "DelverHD", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (answer != JOptionPane.YES_OPTION) return;
        chooseLook(newest.key);
        select(0);
    }

    // ---- HD settings ----------------------------------------------------------------------------------
    //
    // At the top, the setup: a named set of every strength, one the app comes with or one saved here, with
    // Save, Save as new, Delete and Share beside it. Under it, the look the game has now (Delver's own
    // textures or a converted pack) and whether this setup comes with that look whenever it is chosen. Then
    // Simple or Expert: Simple shows only the few strengths in each tab that change the picture most. Then
    // the strengths themselves, in tabs, the most telling tab and the most telling strength in each first.

    private static final String LOOK_OWN = "own";
    private JComboBox<String> setupBox;
    private boolean choosingSetup;
    private JLabel setupSays;
    private Flat saveSetup, deleteSetup, simpleButton, expertButton;
    private Switch effectsSwitch;
    private String lookKey = LOOK_OWN, lookName = "Delver's own textures";
    private JPanel tabCards;
    private final List<Flat> tabButtons = new ArrayList<Flat>();
    private String tabShown;
    private final List<Component> expertOnly = new ArrayList<Component>();
    private boolean expert;
    /** What each strength says beside its slider, and its name: dimmed, and saying why, while it can do nothing. */
    private final Map<String, JLabel> hints = new LinkedHashMap<String, JLabel>(), names = new LinkedHashMap<String, JLabel>();
    private final Map<String, String> idle = new LinkedHashMap<String, String>();
    private boolean mapsThere = true, packThere, loaderThere = true;
    private JLabel warning;
    private JPanel warningRow;

    private Component settingsPage() {
        // The setup.
        setupBox = styled(new JComboBox<String>());
        setupBox.setPreferredSize(new Dimension(200, 32));
        setupBox.setMaximumRowCount(20);
        setupBox.addActionListener(e -> {
            if (choosingSetup || setupBox.getSelectedItem() == null) return;
            chooseSetup((String) setupBox.getSelectedItem());
        });
        saveSetup = (Flat) button("Save", false, this::saveSetup);
        JButton saveNew = button("Save as new...", false, this::saveNewSetup);
        deleteSetup = (Flat) button("Delete", false, this::deleteSetup);
        final JButton share = button("Share...", false, () -> { });
        share.addActionListener(e -> shareMenu().show(share, 0, share.getHeight()));
        JPanel setupRow = clear(new FlowLayout(FlowLayout.LEFT, 6, 0));
        setupRow.add(label("Config", TEXT, Font.BOLD, 13f));
        setupRow.add(setupBox);
        setupRow.add(saveSetup);
        setupRow.add(saveNew);
        setupRow.add(deleteSetup);
        setupRow.add(share);
        setupSays = label(" ", DIM, Font.PLAIN, 12.5f);
        JPanel saysRow = clear(new FlowLayout(FlowLayout.LEFT, 6, 0));
        saysRow.add(setupSays);

        // Delver HD's effects, on or off: the mod stays installed either way.
        effectsSwitch = new Switch();
        effectsSwitch.addActionListener(e -> {
            switchMod(game.hdKey(), effectsSwitch.isSelected());
            refresh();
        });
        JPanel effectsRow = clear(new FlowLayout(FlowLayout.RIGHT, 6, 5));
        JLabel effectsName = label("Delver HD effects", TEXT, Font.BOLD, 13f);
        effectsSwitch.setToolTipText("Off shows Delver as it comes; the mod stays installed.");
        effectsName.setToolTipText(effectsSwitch.getToolTipText());
        effectsRow.add(effectsName);
        effectsRow.add(effectsSwitch);
        JPanel topRow = clear(new BorderLayout(6, 0));
        topRow.add(setupRow, BorderLayout.CENTER);
        topRow.add(effectsRow, BorderLayout.EAST);

        // Simple or Expert: tabs beside the strengths' tabs.
        simpleButton = new Flat("Simple", false).asTab(12.5f);
        expertButton = new Flat("Expert", false).asTab(12.5f);
        simpleButton.setToolTipText("The ones most worth changing");
        expertButton.setToolTipText("All of them");
        simpleButton.addActionListener(e -> setExpert(false));
        expertButton.addActionListener(e -> setExpert(true));
        JPanel modeBar = tabBar();
        modeBar.add(simpleButton);
        modeBar.add(expertButton);

        // What keeps the strengths from working, with the button that puts it right: only there when there is such a thing.
        warning = label(" ", WANTING, Font.PLAIN, 12.5f);
        updateHere = button("Update Delver HD", true, this::updateHd);
        warningRow = clear(new BorderLayout(12, 0));
        warningRow.add(warning, BorderLayout.CENTER);
        warningRow.add(updateHere, BorderLayout.EAST);
        warningRow.setVisible(false);
        JPanel upper = clear(new BorderLayout(0, 8));
        upper.add(topRow, BorderLayout.NORTH);
        upper.add(saysRow, BorderLayout.CENTER);
        upper.add(warningRow, BorderLayout.SOUTH);

        // The tabs, down the side.
        JPanel tabList = clear(new GridLayout(0, 1, 0, 1));
        tabCards = clear(new CardLayout());
        for (final String tab : Settings.TABS) {
            final Flat button = new Flat(tab, false).asSideTab();
            button.addActionListener(e -> showTab(tab));
            tabButtons.add(button);
            tabList.add(button);
            JScrollPane scrolled = scroll(tabList(tab), CARD);
            scrolled.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
            tabCards.add(scrolled, tab);
        }
        JPanel side = clear(new BorderLayout());
        side.add(tabList, BorderLayout.NORTH);
        JPanel key = clear(new FlowLayout(FlowLayout.LEFT, 5, 8));
        key.add(label("How much each changes the picture:", DIM, Font.PLAIN, 12f));
        for (int i = Settings.EFFECTS.length - 1; i >= 0; i--) {
            key.add(Box.createHorizontalStrut(3));
            key.add(new Mark(i));
            key.add(label(Settings.EFFECTS[i].toLowerCase(Locale.ROOT), DIM, Font.PLAIN, 12f));
        }
        JPanel strengthsHead = tabBar();
        strengthsHead.setLayout(new BorderLayout(18, 0));
        strengthsHead.add(key, BorderLayout.CENTER);
        strengthsHead.add(modeBar, BorderLayout.EAST);
        JPanel strengths = clear(new BorderLayout(16, 10));
        strengths.add(strengthsHead, BorderLayout.NORTH);
        JScrollPane sideScroll = scroll(side, CARD);   // for a small window
        sideScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sideScroll.setPreferredSize(new Dimension(158, 100));
        strengths.add(sideScroll, BorderLayout.WEST);
        strengths.add(tabCards, BorderLayout.CENTER);

        JPanel does = clear(new FlowLayout(FlowLayout.LEFT, 8, 0));
        does.add(button("Apply", true, () -> {
            final Map<String, Double> values = shown();
            work("Applying the settings", false, () -> Settings.apply(game, values));
        }));
        does.add(button("Undo changes", false, this::refreshSettings));
        applyAtOnce = tick("Apply as I move a slider", true);
        does.add(applyAtOnce);
        settingsNote = label(SHOWS, DIM, Font.PLAIN, 12f);
        JPanel foot = clear(new BorderLayout(8, 0));
        foot.add(does, BorderLayout.WEST);
        foot.add(settingsNote, BorderLayout.CENTER);

        JPanel page = clear(new BorderLayout(0, 12));
        page.add(titled("Delver HD", upper), BorderLayout.NORTH);
        page.add(titled("Strengths", strengths), BorderLayout.CENTER);
        page.add(foot, BorderLayout.SOUTH);

        expert = REMEMBERED.getBoolean("settings.expert", false);
        setExpert(expert);
        showTab(Settings.TABS[0]);
        fillSetups(REMEMBERED.get("settings.setup", "Full"));
        return page;
    }

    private static final String SHOWS = "Shows at once in a running game, or at its next start.";

    /** One tab's strengths, under its headings: a row each, how much it does, name, slider, value and what it does. */
    private JPanel tabList(String tab) {
        JPanel list = clear(new GridBagLayout());
        list.setOpaque(true);
        list.setBackground(CARD);
        GridBagConstraints at = new GridBagConstraints();
        at.insets = new Insets(3, 0, 3, 12);
        at.anchor = GridBagConstraints.WEST;
        int line = 0;
        String part = null;
        for (final Settings.Setting setting : Settings.inTab(tab)) {
            if (!setting.part.equals(part)) {
                // A heading, with a line under it; in Simple only over something shown there.
                part = setting.part;
                boolean little = part.equals(Settings.LITTLE);
                JPanel head = clear(new BorderLayout(0, 3));
                head.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createEmptyBorder(line == 0 ? 0 : 14, 0, 4, 6),
                        BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, LINE), BorderFactory.createEmptyBorder(0, 0, 5, 0))));
                head.add(label(part, little ? DIM : ACCENT_HOT, Font.BOLD, 12.5f), BorderLayout.NORTH);
                if (little) head.add(label("Tried at their lowest and highest, side by side, these are hard to tell apart.", DIM, Font.PLAIN, 12f), BorderLayout.SOUTH);
                boolean simple = false;
                for (Settings.Setting each : Settings.inTab(tab)) simple |= each.simple && each.part.equals(part);
                if (!simple) expertOnly.add(head);
                at.gridy = line++;
                at.gridx = 0;
                at.gridwidth = 5;
                at.fill = GridBagConstraints.HORIZONTAL;
                list.add(head, at);
                at.gridwidth = 1;
                at.fill = GridBagConstraints.NONE;
            }
            Mark mark = new Mark(setting.effect);
            JLabel name = label("<html><div style='width:118px'>" + setting.label + "</div></html>", TEXT, Font.PLAIN, 12.5f);
            name.setToolTipText(setting.hint);
            final JSlider slider = slider();
            slider.setToolTipText(setting.hint);
            slider.setPreferredSize(new Dimension(150, 22));
            slider.setMinimumSize(new Dimension(110, 22));
            final JLabel reading = label("", TEXT, Font.BOLD, 12.5f);
            reading.setHorizontalAlignment(JLabel.RIGHT);
            reading.setPreferredSize(new Dimension(34, 18));
            reading.setMinimumSize(reading.getPreferredSize());
            // On or off only: a switch in the slider's place. The slider is still what holds the value (it isn't
            // shown); the switch moves it to one end or the other.
            final Switch flip = setting.toggle ? new Switch() : null;
            if (flip != null) {
                flip.setToolTipText(setting.hint);
                flip.addActionListener(e -> slider.setValue(flip.isSelected() ? STEPS : 0));
                switches.put(setting.name, flip);
            }
            slider.addChangeListener(e -> {
                double value = valueOf(setting, slider);
                if (flip != null) {
                    boolean on = value > (setting.low + setting.high) * 0.5;
                    if (flip.isSelected() != on) flip.setSelected(on);
                    reading.setText(on ? "on" : "off");
                } else {
                    reading.setText(value <= 0 && setting.low <= 0 && !setting.name.equals("c_canvas") ? "off" : Settings.number(Math.round(value * 1000) / 1000.0));
                }
                if (!showing) markIdle();
                if (!showing && !slider.getValueIsAdjusting() && applyAtOnce != null && applyAtOnce.isSelected()) applyOne(setting, value);
            });
            JLabel says = label(hintOf(setting, null), DIM, Font.PLAIN, 12f);
            Component[] row = {mark, name, flip != null ? flip : slider, reading, says};
            at.gridy = line++;
            for (int i = 0; i < row.length; i++) {
                at.gridx = i;
                at.weightx = i == row.length - 1 ? 1 : 0;
                list.add(row[i], at);
                if (!setting.simple) expertOnly.add(row[i]);
            }
            at.weightx = 0;
            sliders.put(setting.name, slider);
            readings.put(setting.name, reading);
            names.put(setting.name, name);
            hints.put(setting.name, says);
        }
        at.gridy = line;
        at.weighty = 1;
        list.add(new JLabel(), at);
        JPanel padded = new JPanel(new BorderLayout());
        padded.setBackground(CARD);
        padded.add(list, BorderLayout.NORTH);
        return padded;
    }

    /** What a strength does, wrapped to a width so that a long one doesn't push the page sideways; and why it does nothing now. */
    private static String hintOf(Settings.Setting setting, String idle) {
        // A switch has no 0: its hint says "off" where a slider's says "0".
        String hint = setting.toggle ? setting.hint.replace("; 0 ", "; off ").replace(". 0 ", ". Off ") : setting.hint;
        return "<html><div style='width:255px'>" + (idle == null ? "" : "<font color='#e0a23a'>Does nothing now: " + idle + "</font><br>")
                + hint.replace("&", "&amp;").replace("<", "&lt;") + "</div></html>";
    }

    /** Dims the strengths that can do nothing as the others stand, and says what each one needs. */
    private void markIdle() {
        if (sliders.size() < Settings.ALL.size()) return;
        Map<String, Double> values = shown();
        for (Settings.Setting setting : Settings.ALL) {
            String now = Settings.idle(setting, values, mapsThere, packThere, loaderThere), was = idle.get(setting.name);
            if (now == null ? was == null : now.equals(was)) continue;
            idle.put(setting.name, now);
            names.get(setting.name).setForeground(now == null ? TEXT : new Color(0x7d838e));
            hints.get(setting.name).setText(hintOf(setting, now));
        }
    }

    private void showTab(String tab) {
        tabShown = tab;
        ((CardLayout) tabCards.getLayout()).show(tabCards, tab);
        for (Flat each : tabButtons) each.setChosen(each.getText().equals(tab));
    }

    private void setExpert(boolean on) {
        expert = on;
        REMEMBERED.putBoolean("settings.expert", on);
        simpleButton.setChosen(!on);
        expertButton.setChosen(on);
        for (Component each : expertOnly) each.setVisible(on);
        // In Simple, only the tabs with something in them.
        for (Flat button : tabButtons) {
            boolean some = on;
            for (Settings.Setting setting : Settings.inTab(button.getText())) some |= setting.simple;
            button.setVisible(some);
            if (!some && button.getText().equals(tabShown)) showTab(Settings.TABS[0]);
        }
        if (tabCards != null) {
            tabCards.revalidate();
            tabCards.repaint();
        }
    }

    /** Fills the list of setups: the app's own, then those saved here; shows the one named. */
    private void fillSetups(String chosen) {
        choosingSetup = true;
        try {
            setupBox.removeAllItems();
            for (String name : Settings.setupNames()) setupBox.addItem(name);
            setupBox.setSelectedItem(chosen);
            if (setupBox.getSelectedItem() == null || !chosen.equals(setupBox.getSelectedItem())) setupBox.setSelectedItem("Full");
        } finally {
            choosingSetup = false;
        }
        setupButtons();
    }

    private void setupButtons() {
        String setup = (String) setupBox.getSelectedItem();
        boolean ours = setup != null && !Settings.builtIn(setup);
        setupSays.setText(setup == null || ours ? "A config of yours." : Settings.says(setup));
        saveSetup.setEnabled(ours);
        deleteSetup.setEnabled(ours);
        saveSetup.setToolTipText(ours ? "Keep what the sliders say now as " + setup : "The app's own configs can't be changed: Save as new keeps them as yours");
    }

    private void chooseSetup(String name) {
        try {
            use(Settings.setup(name), name);
            REMEMBERED.put("settings.setup", name);
            setupButtons();
        } catch (IOException problem) {
            say(problem.getMessage(), JOptionPane.ERROR_MESSAGE);
        }
    }

    private void saveSetup() {
        String setup = (String) setupBox.getSelectedItem();
        if (setup == null || Settings.builtIn(setup)) return;
        try {
            Settings.save(setup, shown());
            note("Saved " + setup + ".", GOOD);
        } catch (IOException problem) {
            say(problem.getMessage(), JOptionPane.ERROR_MESSAGE);
        }
    }

    private void saveNewSetup() {
        String name = JOptionPane.showInputDialog(frame, "A name for this config:", "DelverHD", JOptionPane.PLAIN_MESSAGE);
        if (name == null || name.trim().isEmpty()) return;
        name = name.trim();
        if (Settings.builtIn(name)) {
            say(name + " is one of the app's own configs; choose another name.", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (Settings.savedFile(name).isFile() && JOptionPane.showConfirmDialog(frame, "There is already a config called " + name + ". Replace it?",
                "DelverHD", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        try {
            File file = Settings.save(name, shown());
            String saved = file.getName().substring(0, file.getName().length() - Settings.EXTENSION.length());
            REMEMBERED.put("settings.setup", saved);
            fillSetups(saved);
            note("Saved as " + saved + ".", GOOD);
        } catch (IOException problem) {
            say(problem.getMessage(), JOptionPane.ERROR_MESSAGE);
        }
    }

    private void deleteSetup() {
        String setup = (String) setupBox.getSelectedItem();
        if (setup == null || Settings.builtIn(setup)) return;
        if (JOptionPane.showConfirmDialog(frame, "Delete the config " + setup + "? The strengths shown now stay as they are.",
                "DelverHD", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        if (!Settings.savedFile(setup).delete()) {
            say("Couldn't delete " + Settings.savedFile(setup), JOptionPane.ERROR_MESSAGE);
            return;
        }
        // Looks that brought it no longer bring anything.
        try {
            for (String key : REMEMBERED.keys()) if (key.startsWith("look.") && setup.equals(REMEMBERED.get(key, null))) REMEMBERED.remove(key);
        } catch (java.util.prefs.BackingStoreException ignored) {
            // Left; choosing that look then finds no such setup and says so.
        }
        REMEMBERED.put("settings.setup", "Full");
        fillSetups("Full");
        note("Deleted " + setup + ".", DIM);
    }

    private javax.swing.JPopupMenu shareMenu() {
        javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
        javax.swing.JMenuItem copy = new javax.swing.JMenuItem("Copy to share (one line to paste to someone)");
        copy.addActionListener(e -> {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(Settings.toText(shown(), true)), null);
            note("Copied. Paste it to someone; they choose Share, then Paste shared.", GOOD);
        });
        javax.swing.JMenuItem paste = new javax.swing.JMenuItem("Paste shared");
        paste.addActionListener(e -> {
            try {
                String text = (String) java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                        .getData(java.awt.datatransfer.DataFlavor.stringFlavor);
                Map<String, Double> values = Settings.fromText(text);
                if (values.isEmpty()) note("What is on the clipboard isn't a DelverHD config.", WANTING);
                else use(values, "the pasted config");
            } catch (Exception none) {
                note("There is no text on the clipboard.", WANTING);
            }
        });
        javax.swing.JMenuItem export = new javax.swing.JMenuItem("Export to a file...");
        export.addActionListener(e -> exportSetup());
        javax.swing.JMenuItem open = new javax.swing.JMenuItem("Import a file...");
        open.addActionListener(e -> openPreset());
        menu.add(copy);
        menu.add(paste);
        menu.addSeparator();
        menu.add(export);
        menu.add(open);
        return menu;
    }

    private void exportSetup() {
        JFileChooser chooser = new JFileChooser(new File(System.getProperty("user.home")));
        String setup = (String) setupBox.getSelectedItem();
        chooser.setSelectedFile(new File(System.getProperty("user.home"), (setup == null ? "config" : setup) + Settings.EXTENSION));
        if (chooser.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        try {
            Game.write(chooser.getSelectedFile(), Settings.toText(shown(), false));
            note("Exported to " + chooser.getSelectedFile().getPath() + ".", GOOD);
        } catch (IOException problem) {
            say(problem.getMessage(), JOptionPane.ERROR_MESSAGE);
        }
    }

    private void openPreset() {
        JFileChooser chooser = new JFileChooser(new File(System.getProperty("user.home")));
        chooser.setDialogTitle("A DelverHD config (" + Settings.EXTENSION + ")");
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        try {
            Map<String, Double> values = Settings.read(chooser.getSelectedFile());
            String name = chooser.getSelectedFile().getName().replaceAll("\\" + Settings.EXTENSION + "$", "");
            if (Settings.builtIn(name)) name = name + " (imported)";
            // Kept among the setups here, so it can be chosen again and tied to a look.
            Settings.save(name, values);
            fillSetups(name);
            chooseSetup(name);
        } catch (IOException problem) {
            say(problem.getMessage(), JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Where the setup that comes with a look is remembered. */
    private static String lookPreference(String key) {
        String safe = "look." + key.replaceAll("[^A-Za-z0-9._-]", "_");
        return safe.length() > 70 ? safe.substring(0, 70) : safe;
    }

    /** The look the game has now (Delver's own textures, or a converted pack), for the setup to go with. */
    private void refreshLook() {
        if (effectsSwitch == null) return;
        List<Mods.Mod> mods = game.found() ? Mods.all(game, waiting) : new ArrayList<Mods.Mod>();
        Mods.Mod look = Mods.look(mods);
        lookKey = look == null ? LOOK_OWN : look.key;
        lookName = look == null ? "Delver's own textures" : look.name;
        // A converted pack brings its own maps; Delver's own textures have them once they are made.
        Mods.Mod maps = Mods.find(mods, Mods.MAPS);
        packThere = look != null;
        mapsThere = packThere || (maps != null && !maps.missing());
        Mods.Mod hd = Mods.find(mods, game.hdKey());
        effectsSwitch.setSelected(hd == null || hd.on);
        effectsSwitch.setEnabled(game.found());
        setupButtons();
    }

    /** A look just chosen brings the setup tied to it, if there is one. */
    private void bringSetupFor(String key) {
        String tied = REMEMBERED.get(lookPreference(key == null ? LOOK_OWN : key), null);
        if (tied == null || setupBox == null) return;
        if (!Settings.builtIn(tied) && !Settings.savedFile(tied).isFile()) {
            note("The look's config " + tied + " is gone; choose another and tie it again.", WANTING);
            return;
        }
        fillSetups(tied);
        chooseSetup(tied);
    }

    /** What the sliders say now. */
    private Map<String, Double> shown() {
        Map<String, Double> values = new LinkedHashMap<String, Double>();
        for (Settings.Setting setting : Settings.ALL) values.put(setting.name, valueOf(setting, sliders.get(setting.name)));
        return values;
    }

    private void note(String text, Color colour) {
        settingsNote.setForeground(colour);
        settingsNote.setText(text);
        settingsNote.setToolTipText(text);
    }

    /** Shows a set of values on the sliders and, with "Apply as I move a slider" ticked, applies it. */
    private void use(Map<String, Double> values, final String name) {
        showValues(values);
        if (applyAtOnce.isSelected() && game.found() && game.hdVersion() != null) {
            final Map<String, Double> all = shown();
            work("Applying " + name, false, () -> Settings.apply(game, all));
        } else {
            note(name + " is shown; press Apply to use it.", WANTING);
        }
    }

    private static int stepOf(Settings.Setting setting, double value) {
        int step = (int) Math.round((value - setting.low) / (setting.high - setting.low) * STEPS);
        return Math.max(0, Math.min(STEPS, step));
    }

    private double valueOf(Settings.Setting setting, JSlider slider) {
        Double set = exact.get(setting.name);
        if (set != null && stepOf(setting, set) == slider.getValue()) return set;
        return setting.low + (setting.high - setting.low) * slider.getValue() / STEPS;
    }

    /** One slider let go of: written at once, with no dialogs, so the game beside the app shows it. */
    private void applyOne(Settings.Setting setting, double value) {
        if (!game.found() || game.hdVersion() == null) return;
        try {
            Map<String, Double> one = new LinkedHashMap<String, Double>();
            one.put(setting.name, value);
            Settings.apply(game, one);
            exact.put(setting.name, value);
            note(setting.label + " set to " + readings.get(setting.name).getText() + "."
                    + (setupBox.getSelectedItem() != null && !Settings.builtIn((String) setupBox.getSelectedItem())
                    ? " Save keeps it in " + setupBox.getSelectedItem() + "." : " Save as new keeps it as a config of yours."), GOOD);
        } catch (IOException problem) {
            note("Not applied: " + problem.getMessage(), WANTING);
        }
    }

    private void showValues(Map<String, Double> values) {
        showing = true;
        try {
            for (Settings.Setting setting : Settings.ALL) {
                Double value = values.get(setting.name);
                if (value == null) continue;
                JSlider slider = sliders.get(setting.name);
                exact.put(setting.name, value);
                slider.setValue(stepOf(setting, value));
                // A slider already at that step tells no one, so set the reading here too.
                for (javax.swing.event.ChangeListener each : slider.getChangeListeners()) {
                    each.stateChanged(new javax.swing.event.ChangeEvent(slider));
                }
            }
        } finally {
            showing = false;
        }
        markIdle();
    }

    private JButton updateHere;

    /** Puts in what the HD settings need: at once with the game closed, or by restarting it (as Play does). */
    private void updateHd() {
        if (game.running() != null) {
            play();
            return;
        }
        work("Installing", true, () -> installEverything(game));
    }

    private void refreshSettings() {
        refreshLook();
        boolean installed = game.found() && game.hdVersion() != null;
        loaderThere = !installed || game.loaderInstalled();
        Map<String, Double> values = new LinkedHashMap<String, Double>();
        boolean missing = false;
        for (Settings.Setting setting : Settings.ALL) {
            Double value = installed ? Settings.installed(game, setting) : null;
            if (value == null) {
                missing = installed;
                try {
                    value = Settings.shipped(setting);
                } catch (IOException none) {
                    value = setting.low;
                }
            }
            values.put(setting.name, value);
        }
        showValues(values);
        for (JSlider slider : sliders.values()) slider.setEnabled(installed);
        for (Switch flip : switches.values()) flip.setEnabled(installed);
        note(SHOWS, DIM);
        warning.setText(!installed ? "Delver HD isn't installed yet, so there is nothing to change."
                : missing ? "The installed Delver HD is older than this app, so some of these are missing."
                : "The loader isn't installed, so most of these do nothing for now.");
        warningRow.setVisible(!installed || missing || !game.loaderInstalled());
        updateHere.setText(installed && !missing ? "Install the loader" : installed ? "Update Delver HD" : "Install Delver HD");
        updateHere.setVisible(game.found());
    }

    // ---- For checking the window without clicking through it ----------------------------------------

    private void takePictures(final File folder) throws Exception {
        folder.mkdirs();
        for (int i = 0; i < PAGES.length; i++) {
            final int page = i;
            SwingUtilities.invokeAndWait(() -> select(page));
            picture(folder, "tab-" + (page + 1) + ".png");
        }
        // And the HD settings in Simple and in Expert, on each of their tabs.
        final boolean was = expert;
        for (final boolean all : new boolean[] {false, true}) {
            SwingUtilities.invokeAndWait(() -> {
                select(1);
                setExpert(all);
            });
            for (final String tab : Settings.TABS) {
                SwingUtilities.invokeAndWait(() -> showTab(tab));
                picture(folder, (all ? "expert-" : "simple-") + tab.replaceAll("[^A-Za-z]", "") + ".png");
            }
        }
        SwingUtilities.invokeAndWait(() -> setExpert(was));
        System.exit(0);
    }

    private void picture(final File folder, final String name) throws Exception {
        Thread.sleep(400);
        SwingUtilities.invokeAndWait(() -> {
            Component all = frame.getContentPane();
            BufferedImage picture = new BufferedImage(all.getWidth(), all.getHeight(), BufferedImage.TYPE_INT_RGB);
            all.paint(picture.getGraphics());
            try {
                ImageIO.write(picture, "png", new File(folder, name));
            } catch (IOException problem) {
                System.err.println(problem);
            }
        });
    }
}
