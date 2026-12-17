package hddelver;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.ScreenUtils;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;
import com.interrupt.dungeoneer.gfx.drawables.DrawableSprite;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.File;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Tools for making the mod, not for playing: a small server that only this computer can reach, through
 * which the mod's own tools (an MCP server) ask the running game for pictures, move the view, and list
 * what the filter is given. Off unless hddelver-dev-tools.txt exists beside delver.jar (or
 * mods/HDDelver/dev-tools.txt, or HDDELVER_DEV=1); nothing
 * of the game is changed by it beyond where the player stands and looks while it is asked to.
 *
 * Each request becomes a job done between frames on the game's own thread, so it never races the game.
 *
 * The settings window in the game (SettingsMenu) is worked through /hdmenu?do=..., as a player's clicks and
 * controller would work it; each answer says what the window shows then (page, tab, Simple or Expert, its rows
 * with their values and whether they are dimmed, the hint line, its buttons):
 *   do=menus                       which buttons the main menu or the pause menu has (ours never twice)
 *   do=mainmenu                    from the title screen to the main menu, as any key does
 *   do=menupress&text=Options      presses a button of the game's own menu or window that is up (to see it still works);
 *                                  on the main menu, text=slot 1 (2, 3) chooses that save slot, so Play and Erase show
 *   do=overlay                     which of the game's menus and screens is up
 *   do=pause                       opens the game's pause menu, in a game
 *   do=open                        presses the Delver HD button of the main menu or the pause menu
 *   do=shortcut                    what a press of the shortcut key (Tab) does: opens the window where it was, or closes it
 *   do=report                      what the window shows
 *   do=press&text=Back             presses a button or ticks a box by its words (or name: a tab, a preset)
 *   do=tab&name=Water              shows a tab's page
 *   do=mode&name=expert            Simple or Expert
 *   do=set&name=c_corners&value=0.8  sets a setting through its own control, and writes it
 *   do=setup&name=Noir             chooses a preset (the Presets page)
 *   do=look&name=MC-Default        the Look page, and (with a name, a key or "own") presses that look on it
 *   do=saveas&name=Mine            Save as, the name typed, and Save (call again with the same name to save over it)
 *   do=delete&name=Mine            presses Delete beside one of the player's presets (again: Sure?, which deletes it)
 *   do=press&text=Reset all        on the first page, asks Sure?; do=press&text=Sure? then puts every setting back (the Full preset)
 *   do=copytext                    the one line Copy to share would put on the clipboard, without touching it
 *   do=copy, do=paste              Copy to share and Paste, with the real clipboard
 *   do=paste&text=DelverHD:...     pastes the text given, as if it were on the clipboard
 *   do=hover&name=c_x, do=focus&name=c_x   points the mouse, or the controller, at a setting or button
 *   do=key&name=down               a press of the controller's pad (up, down, left, right), or escape on the keyboard;
 *                                  name=map, next or previous: its map or shoulder buttons, which turn the hint's pages;
 *                                  name=use: its press (A), on what it has chosen
 *   do=hintclick                   a click on the hint, which turns it to its next page
 *   do=close                       closes the window
 * To see that it fits: /window?w=1024&h=768 sizes the game's window, and /uisize?v=1.5 sets the game's UI size option
 * (0.5 to 1.5; the menus use it as they next open).
 */
final class DevTools {
    /** The port asked on: HDDELVER_DEV_PORT, so a second copy of the game can run its own tools beside the first. */
    static final int PORT = portWanted();

    private static int portWanted() {
        try {
            String wanted = System.getenv("HDDELVER_DEV_PORT");
            if (wanted != null && !wanted.trim().isEmpty()) return Integer.parseInt(wanted.trim());
        } catch (NumberFormatException notNumber) {
            // The usual port.
        }
        return 47811;
    }

    private final Main main;
    private final ConcurrentLinkedQueue<Job> jobs = new ConcurrentLinkedQueue<Job>();
    private Job current;

    private DevTools(Main main) {
        this.main = main;
    }

    static DevTools startIfWanted(Main main) {
        boolean wanted = "1".equals(System.getenv("HDDELVER_DEV")) || new File("mods/HDDelver/dev-tools.txt").exists()
                || new File("hddelver-dev-tools.txt").exists();   // beside delver.jar: kept when the mod is reinstalled
        if (!wanted) return null;
        try {
            final DevTools tools = new DevTools(main);
            keepMessages();
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), PORT), 0);
            server.createContext("/", new HttpHandler() {
                @Override
                public void handle(HttpExchange exchange) {
                    tools.answer(exchange);
                }
            });
            server.start();
            System.out.println("[Delver HD] dev tools listening on 127.0.0.1:" + PORT);
            return tools;
        } catch (Throwable problem) {
            System.out.println("[Delver HD] dev tools could not start: " + problem);
            return null;
        }
    }

    /** The game's recent messages (what it prints, errors included), which go nowhere when Steam starts it. */
    private static final java.util.ArrayDeque<String> messages = new java.util.ArrayDeque<String>();

    private static void keepMessages() {
        final java.io.PrintStream out = System.out, err = System.err;
        System.setOut(new java.io.PrintStream(new Kept(out), true));
        System.setErr(new java.io.PrintStream(new Kept(err), true));
    }

    /** Passes everything on as before, and keeps the last few hundred lines. */
    private static final class Kept extends java.io.OutputStream {
        private final java.io.OutputStream on;
        private final StringBuilder line = new StringBuilder();

        Kept(java.io.OutputStream on) {
            this.on = on;
        }

        @Override
        public void write(int b) throws java.io.IOException {
            on.write(b);
            synchronized (messages) {
                if (b == '\n') {
                    messages.addLast(line.toString());
                    line.setLength(0);
                    while (messages.size() > 400) messages.removeFirst();
                } else if (b != '\r') {
                    line.append((char) b);
                }
            }
        }

        @Override
        public void flush() throws java.io.IOException {
            on.flush();
        }
    }

    /** Answered straight away, off the game's thread: the game may be what is stuck. */
    private static byte[] recentMessages() throws Exception {
        StringBuilder out = new StringBuilder();
        synchronized (messages) {
            for (String m : messages) out.append(m).append('\n');
        }
        return out.toString().getBytes("UTF-8");
    }

    /** One request: worked on over as many frames as it needs, then answered. */
    private abstract static class Job {
        final Map<String, String> ask;
        final CountDownLatch done = new CountDownLatch(1);
        int frame;
        /** How far the player stood above the floor when the job began: kept as it moves them. */
        float lift = Float.NaN;
        byte[] body;
        String type = "application/json";
        int status = 200;

        Job(Map<String, String> ask) {
            this.ask = ask;
        }

        /** Called once a frame until it says it is done. */
        abstract boolean step(DevTools tools) throws Exception;

        void json(String text) {
            body = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }

        float f(String name, float otherwise) {
            String v = ask.get(name);
            return v == null || v.isEmpty() ? otherwise : Float.parseFloat(v);
        }

        boolean has(String name) {
            return ask.get(name) != null && !ask.get(name).isEmpty();
        }
    }

    private void answer(HttpExchange exchange) {
        try {
            String path = exchange.getRequestURI().getPath();
            if (path.equals("/log")) {
                send(exchange, 200, "text/plain; charset=utf-8", recentMessages());
                return;
            }
            Map<String, String> ask = query(exchange.getRequestURI().getRawQuery());
            Job job = jobFor(path, ask);
            if (job == null) {
                send(exchange, 404, "application/json", ("{\"error\":\"unknown: " + path + "\"}").getBytes("UTF-8"));
                return;
            }
            jobs.add(job);
            if (!job.done.await(30, TimeUnit.SECONDS)) {
                send(exchange, 504, "application/json", "{\"error\":\"the game did not answer in time (paused or loading?)\"}".getBytes("UTF-8"));
                return;
            }
            send(exchange, job.status, job.type, job.body == null ? "{}".getBytes("UTF-8") : job.body);
        } catch (Throwable problem) {
            try {
                send(exchange, 500, "application/json", ("{\"error\":" + quote(String.valueOf(problem)) + "}").getBytes("UTF-8"));
            } catch (Throwable ignored) {
                // The asker went away.
            }
        }
    }

    private static void send(HttpExchange exchange, int status, String type, byte[] body) throws Exception {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, body.length);
        OutputStream out = exchange.getResponseBody();
        out.write(body);
        out.close();
    }

    private static Map<String, String> query(String raw) throws Exception {
        Map<String, String> ask = new HashMap<String, String>();
        if (raw == null) return ask;
        for (String part : raw.split("&")) {
            int eq = part.indexOf('=');
            if (eq < 0) ask.put(URLDecoder.decode(part, "UTF-8"), "");
            else ask.put(URLDecoder.decode(part.substring(0, eq), "UTF-8"), URLDecoder.decode(part.substring(eq + 1), "UTF-8"));
        }
        return ask;
    }

    /** Called once a frame, before the game runs and draws it. */
    void everyFrame() {
        if (current == null) current = jobs.poll();
        if (current == null) return;
        Job job = current;
        boolean finished;
        try {
            finished = job.step(this);
            job.frame++;
        } catch (Throwable problem) {
            job.status = 500;
            job.json("{\"error\":" + quote(String.valueOf(problem)) + "}");
            finished = true;
        }
        if (finished) {
            current = null;
            job.done.countDown();
        }
    }

    private Job jobFor(String path, Map<String, String> ask) {
        if (path.equals("/status")) return new Job(ask) {
            boolean step(DevTools tools) {
                json(tools.status());
                return true;
            }
        };
        if (path.equals("/shot")) return new Job(ask) {
            float viewWas;

            boolean step(DevTools tools) throws Exception {
                // Frame 0: put the view in place (and the debug view); then let it settle and be drawn.
                if (frame == 0) {
                    viewWas = tools.main.filterView;
                    if (has("debug")) tools.main.filterView = Main.filterViewFor(ask.get("debug"));
                    // In the test room, where there is no player: from the eye (x, y, h) towards (lx, ly, lh).
                    if (tools.main.testRoom != null && has("h")) tools.main.testRoom.lookFrom(f("x", 0), f("y", 0), f("h", 0), f("lx", 0), f("ly", 0), f("lh", 0));
                }
                boolean moved = tools.place(this);
                int settle = (int) f("frames", moved ? 4 : 2);
                if (frame < settle) return false;
                // The picture on screen is the last frame drawn, with everything above in it.
                byte[] png = tools.picture(f("scale", 0.5f));
                tools.main.filterView = viewWas;
                body = png;
                type = "image/png";
                return true;
            }
        };
        if (path.equals("/still")) return new Job(ask) {
            // Holds the clock at t, so that two pictures differ only by what was changed between them; without t it runs on.
            boolean step(DevTools tools) {
                Main.still = f("t", Float.NaN);
                json("{\"still\":" + (has("t") ? num(Main.still) : "null") + "}");
                return true;
            }
        };
        if (path.equals("/look")) return new Job(ask) {
            boolean step(DevTools tools) {
                tools.place(this);
                if (frame < (int) f("frames", 3)) return false;
                json(tools.status());
                return true;
            }
        };
        if (path.equals("/entities")) return new Job(ask) {
            boolean step(DevTools tools) {
                json(tools.entities(f("radius", 5f)));
                return true;
            }
        };
        if (path.equals("/figures")) return new Job(ask) {
            boolean step(DevTools tools) {
                json(tools.main.devFigures());
                return true;
            }
        };
        if (path.equals("/continue")) return new Job(ask) {
            boolean step(DevTools tools) {
                json(carryOn(has("slot") ? (int) f("slot", 0) : -1));
                return true;
            }
        };
        if (path.equals("/menusave")) return new Job(ask) {
            MenuSave menu;

            boolean step(DevTools tools) {
                if (frame == 0) {
                    menu = new MenuSave(has("save"));
                    com.interrupt.dungeoneer.overlays.OverlayManager.instance.push(menu);
                    return false;
                }
                if (menu.result == null && frame < 30) return false;
                json(menu.result != null ? menu.result : "{\"error\":\"the menu was never drawn\"}");
                return true;
            }
        };
        if (path.equals("/resume")) return new Job(ask) {
            boolean step(DevTools tools) {
                json(resume());
                return true;
            }
        };
        if (path.equals("/give")) return new Job(ask) {
            boolean step(DevTools tools) {
                json(tools.give(ask.get("name"), ask.get("also"), ask.get("off")));
                return true;
            }
        };
        if (path.equals("/gun")) return new Job(ask) {
            // length (parts of the picture's size the top runs back) and back (1 or -1): held guns made again.
            boolean step(DevTools tools) {
                tools.main.reshapeGuns(f("length", ItemModels.GUN_LENGTH), f("back", -1f));
                json(tools.main.handReport());
                return true;
            }
        };
        if (path.equals("/held")) return new Job(ask) {
            // What the hand holds and whether it can be a solid model, as drawStarts would find it.
            boolean step(DevTools tools) {
                json(tools.main.handReport());
                return true;
            }
        };
        if (path.equals("/leftover")) return new Job(ask) {
            // Run as the mod's drawings are out (before the game runs): any thing still holding a drawing of the
            // mod's would be caught by a save. Lists them, where they are, and what they are.
            boolean step(DevTools tools) {
                StringBuilder out = new StringBuilder();
                Level level = Game.GetLevel();
                if (level != null) {
                    for (Array<com.interrupt.dungeoneer.entities.Entity> list : java.util.Arrays.asList(level.entities, level.non_collidable_entities, level.static_entities)) {
                        if (list == null) continue;
                        for (int i = 0; i < list.size; i++) leftover(list.get(i), "level", out);
                    }
                }
                Player player = Game.instance != null ? Game.instance.player : null;
                if (player != null) {
                    leftover(player, "player", out);
                    for (int i = 0; i < player.inventory.size; i++) leftover(player.inventory.get(i), "inventory", out);
                    if (player.equippedItems != null) for (com.interrupt.dungeoneer.entities.Item item : player.equippedItems.values()) leftover(item, "equipped", out);
                }
                json("{\"left\":[" + out + "]}");
                return true;
            }
        };
        if (path.equals("/descend")) return new Job(ask) {
            // Down the stairs to the next level, as taking them does (the game saves first). For the copy of
            // the game used for pictures and tests.
            boolean step(DevTools tools) {
                if (Game.instance == null || Game.instance.player == null) {
                    json("{\"error\":\"no game\"}");
                    return true;
                }
                Game.instance.changeLevel(new com.interrupt.dungeoneer.entities.Stairs("1".equals(ask.get("up")) ? com.interrupt.dungeoneer.entities.Stairs.StairDirection.up : com.interrupt.dungeoneer.entities.Stairs.StairDirection.down));
                json("{\"going\":\"down\"}");
                return true;
            }
        };
        if (path.equals("/goto")) return new Job(ask) {
            // To a level by its file (levels/bosslevel.bin, say), as one of the game's portals takes the player
            // there (the game saves first). For the copy of the game used for pictures and tests.
            boolean step(DevTools tools) {
                if (Game.instance == null || Game.instance.player == null || !has("file")) {
                    json("{\"error\":\"no game, or no file\"}");
                    return true;
                }
                com.interrupt.dungeoneer.entities.triggers.TriggeredWarp warp = new com.interrupt.dungeoneer.entities.triggers.TriggeredWarp();
                warp.levelToLoad = ask.get("file");
                warp.travelPath = java.util.UUID.randomUUID().toString();
                if (has("theme")) warp.levelTheme = ask.get("theme");
                Game.instance.warpToLevel(warp.travelPath, warp);
                json("{\"going\":" + quote(warp.levelToLoad) + "}");
                return true;
            }
        };
        if (path.equals("/window")) return new Job(ask) {
            boolean step(DevTools tools) {
                int w = (int) f("w", 1920), h = (int) f("h", 1080);
                boolean done = ((com.badlogic.gdx.backends.lwjgl.LwjglGraphics) Gdx.graphics).setWindowedMode(w, h);
                json("{\"set\":" + done + ",\"w\":" + w + ",\"h\":" + h + "}");
                return true;
            }
        };
        if (path.equals("/uisize")) return new Job(ask) {
            // The game's own UI size option, as its Options page sets it: for seeing that menus fit at every size.
            boolean step(DevTools tools) {
                com.interrupt.dungeoneer.game.Options.instance.uiSize = Math.max(0.5f, Math.min(1.5f, f("v", 1f)));
                json("{\"uiSize\":" + com.interrupt.dungeoneer.game.Options.instance.uiSize + "}");
                return true;
            }
        };
        if (path.equals("/hud")) return new Job(ask) {
            boolean step(DevTools tools) {
                com.interrupt.dungeoneer.game.Options.instance.hideUI = "0".equals(ask.get("on"));
                json("{\"hidden\":" + com.interrupt.dungeoneer.game.Options.instance.hideUI + "}");
                return true;
            }
        };
        if (path.equals("/find")) return new Job(ask) {
            // Where the water and the lava are in this level: how many tiles of each, and some of them, nearest
            // the player first.
            boolean step(DevTools tools) {
                Level level = Game.GetLevel();
                Player player = Game.instance != null ? Game.instance.player : null;
                if (level == null || player == null) {
                    json("{\"error\":\"no level\"}");
                    return true;
                }
                StringBuilder out = new StringBuilder("{\"level\":" + quote(level.levelName) + ",\"theme\":" + quote(level.theme));
                for (String kind : new String[] {"water", "lava"}) {
                    java.util.List<float[]> found = new java.util.ArrayList<float[]>();
                    for (int y = 0; y < level.height; y++) {
                        for (int x = 0; x < level.width; x++) {
                            com.interrupt.dungeoneer.tiles.Tile t = level.getTileOrNull(x, y);
                            if (t == null || t.renderSolid || t.data == null) continue;
                            if (kind.equals("water") ? t.data.isWater && !t.data.isLava : t.data.isLava) {
                                float d = (float) Math.hypot(x + 0.5 - player.x, y + 0.5 - player.y);
                                found.add(new float[] {x + 0.5f, y + 0.5f, d, t.floorHeight});
                            }
                        }
                    }
                    java.util.Collections.sort(found, (m, n) -> Float.compare(m[2], n[2]));
                    out.append(",\"").append(kind).append("\":{\"tiles\":").append(found.size()).append(",\"near\":[");
                    for (int i = 0; i < Math.min(found.size(), 12); i++) {
                        if (i > 0) out.append(',');
                        out.append('[').append(num(found.get(i)[0])).append(',').append(num(found.get(i)[1])).append(',').append(num(found.get(i)[3])).append(']');
                    }
                    out.append("]}");
                }
                json(out.append('}').toString());
                return true;
            }
        };
        if (path.equals("/tiles")) return new Job(ask) {
            // The level round a place, a row a line: '#' solid, '~' water, '^' lava, '.' open; and each open
            // tile's floor and ceiling heights. For choosing where to stand for a picture.
            boolean step(DevTools tools) {
                Level level = Game.GetLevel();
                if (level == null) {
                    json("{\"error\":\"no level\"}");
                    return true;
                }
                int cx = (int) f("x", level.width / 2f), cy = (int) f("y", level.height / 2f), r = (int) f("r", 12);
                StringBuilder rows = new StringBuilder(), floors = new StringBuilder();
                for (int y = cy - r; y <= cy + r; y++) {
                    if (rows.length() > 0) { rows.append(','); floors.append(','); }
                    rows.append('"');
                    floors.append('[');
                    for (int x = cx - r; x <= cx + r; x++) {
                        com.interrupt.dungeoneer.tiles.Tile t = level.getTileOrNull(x, y);
                        char c = t == null || t.renderSolid ? '#' : t.data != null && t.data.isLava ? '^' : t.data != null && t.data.isWater ? '~' : '.';
                        rows.append(c);
                        if (x > cx - r) floors.append(',');
                        floors.append(c == '#' ? "null" : "[" + num(t.floorHeight) + "," + num(t.ceilHeight) + "]");
                    }
                    rows.append('"');
                    floors.append(']');
                }
                json("{\"x0\":" + (cx - r) + ",\"y0\":" + (cy - r) + ",\"rows\":[" + rows + "],\"heights\":[" + floors + "]}");
                return true;
            }
        };
        if (path.equals("/sprite")) return new Job(ask) {
            // A plain picture of a sheet (sheet, tex) standing at a place, as a level's decorations are: for pictures.
            boolean step(DevTools tools) {
                Level level = Game.GetLevel();
                if (level == null) {
                    json("{\"error\":\"no level\"}");
                    return true;
                }
                com.interrupt.dungeoneer.entities.Sprite made = new com.interrupt.dungeoneer.entities.Sprite();
                made.spriteAtlas = ask.get("sheet");
                made.tex = (int) f("tex", 0);
                made.x = f("x", 0);
                made.y = f("y", 0);
                made.z = has("z") ? f("z", 0) : floorAt(made.x, made.y, Float.NaN) + 0.5f;
                made.isSolid = false;
                level.SpawnEntity(made);
                json("{\"placed\":" + quote(made.spriteAtlas + "/" + made.tex) + "}");
                return true;
            }
        };
        if (path.equals("/spawn")) return new Job(ask) {
            // A monster of this level's kind (or one named) at a place, held still unless asked: for pictures.
            // burn=1 sets it alight, and it lives through it; still=1 keeps it from walking.
            boolean step(DevTools tools) {
                Level level = Game.GetLevel();
                if (level == null) {
                    json("{\"error\":\"no level\"}");
                    return true;
                }
                com.interrupt.managers.MonsterManager monsters = com.interrupt.managers.MonsterManager.instance;
                String theme = has("theme") ? ask.get("theme") : level.theme;
                com.interrupt.dungeoneer.entities.Monster made = has("name") ? monsters.GetMonster(theme, ask.get("name")) : monsters.GetRandomMonster(theme);
                if (made == null) {
                    json("{\"error\":" + quote("no monster for " + theme) + "}");
                    return true;
                }
                made.x = f("x", 0);
                made.y = f("y", 0);
                made.z = has("z") ? f("z", 0) : floorAt(made.x, made.y, Float.NaN) + 0.5f;
                level.SpawnEntity(made);
                if (has("still")) {
                    made.speed = 0f;
                    made.hostile = false;
                }
                if (has("burn")) {
                    made.hp = made.maxHp = 9999;
                    com.interrupt.dungeoneer.statuseffects.BurningEffect burning = new com.interrupt.dungeoneer.statuseffects.BurningEffect();
                    burning.timer = f("life", 6000);
                    made.addStatusEffect(burning);
                }
                json("{\"spawned\":" + quote(made.name) + "}");
                return true;
            }
        };
        if (path.equals("/burn")) return new Job(ask) {
            // For testing in a copy of the game only: something that burns, at a place. what is fire, magicfire, self
            // (the player), prefab (category, name), model (mesh, texture), torch (sheet, tex, end), hit (an enchanted sword's, r, g, b)
            // or blast (sheet, start, end, scale). "up" raises it off the floor.
            boolean step(DevTools tools) {
                Level level = Game.GetLevel();
                Player player = Game.instance != null ? Game.instance.player : null;
                if (level == null || player == null) {
                    json("{\"error\":\"no level\"}");
                    return true;
                }
                String what = has("what") ? ask.get("what") : "fire";
                Entity made = null;
                if (what.equals("self")) {
                    player.addStatusEffect(new com.interrupt.dungeoneer.statuseffects.BurningEffect());
                    json("{\"burning\":\"player\"}");
                    return true;
                } else if (what.equals("fire") || what.equals("magicfire")) {
                    com.interrupt.dungeoneer.entities.Fire fire = new com.interrupt.dungeoneer.entities.Fire();
                    fire.lifeTime = f("life", 4000);
                    if (what.equals("magicfire")) {
                        fire.color = new com.badlogic.gdx.graphics.Color(com.badlogic.gdx.graphics.Color.PURPLE);
                        fire.scaleMod = 0f;
                        fire.particleEffect = "Magic Fire Effect";
                    }
                    made = fire;
                } else if (what.equals("prefab")) {
                    made = com.interrupt.managers.EntityManager.instance.getEntity(ask.get("category"), ask.get("name"));
                    if (made instanceof com.interrupt.dungeoneer.entities.items.FusedBomb) ((com.interrupt.dungeoneer.entities.items.FusedBomb) made).isLit = true;
                } else if (what.equals("model")) {
                    com.interrupt.dungeoneer.entities.Model model = new com.interrupt.dungeoneer.entities.Model();
                    model.meshFile = has("mesh") ? ask.get("mesh") : "meshes/campfire.obj";
                    model.textureFile = has("texture") ? ask.get("texture") : "meshes.png";
                    model.isDynamic = true;
                    made = model;
                } else if (what.equals("torch")) {
                    com.interrupt.dungeoneer.entities.Torch torch = new com.interrupt.dungeoneer.entities.Torch();
                    torch.spriteAtlas = ask.get("sheet");
                    torch.texAnimStart = torch.tex = (int) f("tex", 0);
                    torch.texAnimEnd = (int) f("end", torch.tex);
                    made = torch;
                } else if (what.equals("hit")) {
                    com.interrupt.dungeoneer.entities.Particle p = com.interrupt.dungeoneer.game.CachePools.getParticle(0f, 0f, 0f, 0f, 0f, 0.01f, 4, com.badlogic.gdx.graphics.Color.WHITE, true);
                    p.spriteAtlas = "vfx";
                    p.shader = "fire";
                    p.checkCollision = false;
                    p.floating = true;
                    p.lifetime = 30f;
                    p.startScale = p.scale = 0.5f;
                    p.endScale = 0.2f;
                    p.color.set(0.3f * f("r", 1), 0.3f * f("g", 0), 0.3f * f("b", 0), 0.0325f);
                    p.endColor = new com.badlogic.gdx.graphics.Color(f("r", 1), f("g", 0), f("b", 0), 1f);
                    p.fullbrite = false;
                    p.playAnimation(0, 4, 30f);
                    made = p;
                } else if (what.equals("blast")) {
                    com.interrupt.dungeoneer.entities.Explosion blast = new com.interrupt.dungeoneer.entities.Explosion();
                    blast.spriteAtlas = has("sheet") ? ask.get("sheet") : "particle_large";
                    blast.explosionStartTex = (int) f("start", 0);
                    blast.explosionEndTex = (int) f("end", 8);
                    blast.explosionAnimSpeed = f("speed", 30);
                    blast.scale = f("scale", 2);
                    blast.impulseAmount = 0f;
                    blast.makeDustRing = has("ring");
                    made = blast;
                }
                if (made == null) {
                    json("{\"error\":" + quote("nothing called " + what) + "}");
                    return true;
                }
                made.x = f("x", 0);
                made.y = f("y", 0);
                made.z += floorAt(made.x, made.y, Float.NaN) + 0.5f + f("up", 0);
                if (what.equals("hit")) level.SpawnNonCollidingEntity(made);
                else level.SpawnEntity(made);
                json("{\"burning\":" + quote(made.getClass().getSimpleName()) + ",\"z\":" + made.z + "}");
                return true;
            }
        };
        if (path.equals("/quiet")) return new Job(ask) {
            // For testing in a copy of the game only: takes every monster out of the level.
            boolean step(DevTools tools) {
                Level level = Game.GetLevel();
                int gone = 0;
                if (level != null) {
                    for (int i = 0; i < level.entities.size; i++) {
                        Entity e = level.entities.get(i);
                        if (e instanceof com.interrupt.dungeoneer.entities.Monster && e.isActive) {
                            e.isActive = false;
                            gone++;
                        }
                    }
                }
                // And whatever is open over the game (a note being read) is closed, and the player is well.
                if (com.interrupt.dungeoneer.overlays.OverlayManager.instance != null) com.interrupt.dungeoneer.overlays.OverlayManager.instance.clear();
                Player player = Game.instance != null ? Game.instance.player : null;
                if (player != null) player.hp = player.getMaxHp();
                // "god=1": and nothing hurts the player from here on (a level can still spring monsters on them).
                if (player != null && "1".equals(ask.get("god"))) player.godMode = true;
                json("{\"monstersTakenOut\":" + gone + "}");
                return true;
            }
        };
        if (path.equals("/use")) return new Job(ask) {
            // Holds the attack down for "hold" frames, lets go, and watches "after" frames more; every "every"
            // frames a picture goes to the folder "out" (named prefix-frame.png), and the hand is noted.
            StringBuilder notes = new StringBuilder();
            int before = -1;

            boolean step(DevTools tools) throws Exception {
                Player player = Game.instance != null ? Game.instance.player : null;
                if (player == null) {
                    json("{\"error\":\"no player\"}");
                    return true;
                }
                int hold = (int) f("hold", 20), after = (int) f("after", 40), every = (int) f("every", 4);
                if (frame == 0) before = tools.thingsAbout();
                pressAttack(frame < hold);
                if (has("out") && frame % every == 0) {
                    String name = ask.get("prefix") != null ? ask.get("prefix") : "use";
                    File out = new File(ask.get("out"), name + "-" + (frame < 10 ? "0" : "") + frame + ".png");
                    out.getParentFile().mkdirs();
                    Files.write(out.toPath(), tools.picture(f("scale", 0.5f)));
                }
                com.interrupt.dungeoneer.entities.Item held = player.GetHeldItem();
                if (frame % every == 0) {
                    notes.append(notes.length() > 0 ? "," : "").append("{\"frame\":").append(frame)
                            .append(",\"held\":").append(quote(held == null ? "nothing" : held.name))
                            .append(",\"drawable\":").append(quote(held == null || held.drawable == null ? "none" : held.drawable.getClass().getSimpleName()))
                            .append(",\"viewMesh\":").append(quote(held == null ? "" : String.valueOf(held.viewMeshFile)))
                            .append(",\"playing\":").append(player.handAnimation != null && player.handAnimation.playing)
                            .append(",\"texOffset\":").append(player.handAnimation != null ? player.handAnimation.getTexOffset() : 0)
                            .append(",\"charge\":").append(num(player.attackCharge)).append("}");
                }
                if (frame < hold + after) return false;
                pressAttack(false);
                json("{\"thingsBefore\":" + before + ",\"thingsAfter\":" + tools.thingsAbout() + ",\"frames\":[" + notes + "]}");
                return true;
            }
        };
        if (path.equals("/smash")) return new Job(ask) {
            // For testing in a copy of the game only: breaks what can be broken within "radius" tiles of the
            // player, as a blow from the player's side would.
            boolean step(DevTools tools) {
                Level level = Game.GetLevel();
                Player player = Game.instance != null ? Game.instance.player : null;
                int broken = 0;
                if (level != null && player != null) {
                    float reach = f("radius", 3f);
                    for (int i = 0; i < level.entities.size; i++) {
                        Entity e = level.entities.get(i);
                        if (!(e instanceof com.interrupt.dungeoneer.entities.Breakable) || !e.isActive) continue;
                        float dx = e.x - player.x, dy = e.y - player.y;
                        float far = (float) Math.sqrt(dx * dx + dy * dy);
                        if (far > reach) continue;
                        e.hit(dx / Math.max(far, 0.01f), dy / Math.max(far, 0.01f), 1000, 0.1f, com.interrupt.dungeoneer.entities.items.Weapon.DamageType.PHYSICAL, player);
                        broken++;
                    }
                }
                json("{\"hit\":" + broken + "}");
                return true;
            }
        };
        if (path.equals("/slay")) return new Job(ask) {
            // For testing in a copy of the game only: the monsters within "radius" tiles of the player (those
            // called "name", if given) die, as by a blow of "damage" (over 500 past their health and the game
            // leaves no body). The player gains nothing by it, so no level-up screen comes over the picture.
            boolean step(DevTools tools) {
                Level level = Game.GetLevel();
                Player player = Game.instance != null ? Game.instance.player : null;
                int dead = 0;
                if (level != null && player != null) {
                    float reach = f("radius", 4f);
                    int had = player.exp;
                    // So far short of the next level that no kill here reaches it.
                    player.exp = Integer.MIN_VALUE / 2;
                    try {
                        for (int i = 0; i < level.entities.size; i++) {
                            Entity e = level.entities.get(i);
                            if (!(e instanceof com.interrupt.dungeoneer.entities.Monster) || !e.isActive) continue;
                            if (Math.hypot(e.x - player.x, e.y - player.y) > reach) continue;
                            com.interrupt.dungeoneer.entities.Monster monster = (com.interrupt.dungeoneer.entities.Monster) e;
                            if (has("name") && !ask.get("name").equalsIgnoreCase(monster.name)) continue;
                            monster.hp = -(int) f("damage", 1f);
                            monster.die(level);
                            dead++;
                        }
                    } finally {
                        player.exp = had;
                    }
                }
                json("{\"died\":" + dead + "}");
                return true;
            }
        };
        if (path.equals("/vanilla")) return new Job(ask) {
            // As F8 does: on=1 the game's own look, on=0 Delver HD's; neither switches.
            boolean step(DevTools tools) {
                boolean wanted = ask.containsKey("on") ? !"0".equals(ask.get("on")) : !tools.main.vanilla.on();
                json("{\"look\":" + quote(tools.main.vanilla.set(wanted)) + "}");
                return true;
            }
        };
        if (path.equals("/hdmenu")) return new Job(ask) {
            // The settings window in the game, worked as a player would (see the top of this file).
            boolean step(DevTools tools) {
                json(tools.main.settingsMenu.dev(ask));
                return true;
            }
        };
        if (path.equals("/burst")) return new Job(ask) {
            // Every solid figure bursts into its blocks: for the test room, where nothing dies.
            boolean step(DevTools tools) {
                tools.main.burstFigures();
                json("{\"burst\":true}");
                return true;
            }
        };
        if (path.equals("/hitwall")) return new Job(ask) {
            // For the test room, where nothing can be fired: from the eye (x, y, h) towards (lx, ly, lh), what a
            // shot leaves (kind=gun, the mark Gun and Explosion make; pellets=n for several), what a bomb there
            // leaves (kind=bomb, a mark each way), or a real arrow let fly (kind=arrow; kind=snap, one that breaks). With out=folder, a
            // picture every "every" frames for "after" frames.
            boolean step(DevTools tools) throws Exception {
                if (tools.main.testRoom == null) {
                    json("{\"error\":\"only in the test room\"}");
                    return true;
                }
                Level level = GameManager.renderer.loadedLevel;
                if (frame == 0 && has("x")) tools.main.testRoom.lookFrom(f("x", 0), f("y", 0), f("h", 0), f("lx", 0), f("ly", 0), f("lh", 0));
                if (frame == 3) hitWall(level, ask.get("kind"), (int) f("pellets", 1));
                int since = frame - 3, every = (int) f("every", 4);
                if (has("out") && since >= 0 && since % every == 0) {
                    File out = new File(ask.get("out"), ask.get("prefix") + "-" + (since < 100 ? since < 10 ? "00" : "0" : "") + since + ".png");
                    out.getParentFile().mkdirs();
                    Files.write(out.toPath(), tools.picture(f("scale", 0.5f)));
                }
                if (since < (int) f("after", 40)) return false;
                json(tools.main.wallChips.report());
                return true;
            }
        };
        if (path.equals("/emptystore")) return new Job(ask) {
            // Empties the game's store of textures and models as a new game does, for finding models freed
            // twice (the answer is then the error). For the test room only: what is on screen goes with it.
            boolean step(DevTools tools) {
                if (System.getenv("HDDELVER_ROOM") == null) {
                    json("{\"error\":\"only in the test room\"}");
                    return true;
                }
                com.interrupt.dungeoneer.Art.KillCache();
                json("{\"emptied\":true}");
                return true;
            }
        };
        if (path.equals("/pieces")) return new Job(ask) {
            boolean step(DevTools tools) {
                json(tools.main.piecesReport());
                return true;
            }
        };
        if (path.equals("/debug")) return new Job(ask) {
            boolean step(DevTools tools) {
                tools.main.filterView = Main.filterViewFor(ask.get("view"));
                json("{\"view\":" + quote(String.valueOf(ask.get("view"))) + "}");
                return true;
            }
        };
        return null;
    }

    private static void leftover(com.interrupt.dungeoneer.entities.Entity e, String where, StringBuilder out) {
        if (e == null) return;
        String what = e.drawable == null ? null : e.drawable.getClass().getName();
        boolean ours = what != null && what.startsWith("hddelver");
        if (e instanceof com.interrupt.dungeoneer.entities.Item) {
            com.interrupt.dungeoneer.entities.Item item = (com.interrupt.dungeoneer.entities.Item) e;
            ours |= item.meshFile != null && item.meshFile.startsWith("hd-");
            ours |= item.viewMeshFile != null && item.viewMeshFile.startsWith("hd-");
        }
        if (!ours) return;
        if (out.length() > 0) out.append(',');
        out.append("{\"where\":").append(quote(where)).append(",\"class\":").append(quote(e.getClass().getSimpleName()))
                .append(",\"name\":").append(quote(e instanceof com.interrupt.dungeoneer.entities.Item ? ((com.interrupt.dungeoneer.entities.Item) e).name : "")).append(",\"drawable\":").append(quote(what)).append('}');
    }

    /** Presses (or lets go of) the attack, as a game controller does. */
    private static void pressAttack(boolean down) {
        if (Game.gamepadManager != null && Game.gamepadManager.controllerState != null) Game.gamepadManager.controllerState.attack = down;
    }

    /** How many things are in the level: what an attack throws or casts adds to it. */
    private int thingsAbout() {
        Level level = Game.GetLevel();
        if (level == null) return 0;
        return level.entities.size + level.non_collidable_entities.size;
    }

    /** The items given by /give, taken back when the next is given so the bag never fills. */
    private final Array<com.interrupt.dungeoneer.entities.Item> given = new Array<com.interrupt.dungeoneer.entities.Item>();
    private com.interrupt.dungeoneer.entities.Item givenOff;

    /**
     * Makes the item of that name (as the game names it in its item lists) and puts it in the player's
     * hand, taking back what was given before; "also" is another to put in the bag with it (arrows for a bow).
     */
    private String give(String name, String also, String off) {
        Player player = Game.instance != null ? Game.instance.player : null;
        if (player == null) return "{\"error\":\"no player\"}";
        if (name == null) return "{\"error\":\"give needs a name\"}";
        for (int i = 0; i < given.size; i++) player.removeFromInventory(given.get(i));
        given.clear();
        if (givenOff != null && player.equippedItems.get("OFFHAND") == givenOff) player.equippedItems.remove("OFFHAND");
        givenOff = null;
        player.godMode = true;   // monsters about don't end the test
        com.interrupt.dungeoneer.entities.Item item = Game.GetItemManager().FindItem(name, com.interrupt.dungeoneer.entities.Item.ItemCondition.normal);
        if (item == null) return "{\"error\":" + quote("no item called " + name) + "}";
        if (also != null && !also.isEmpty()) {
            com.interrupt.dungeoneer.entities.Item extra = Game.GetItemManager().FindItem(also, com.interrupt.dungeoneer.entities.Item.ItemCondition.normal);
            if (extra != null && player.addToInventory(extra, false)) given.add(extra);
        }
        // And something for the other hand, when nothing is in it.
        if (off != null && !off.isEmpty() && player.equippedItems.get("OFFHAND") == null) {
            givenOff = Game.GetItemManager().FindItem(off, com.interrupt.dungeoneer.entities.Item.ItemCondition.normal);
            if (givenOff != null) player.equippedItems.put("OFFHAND", givenOff);
        }
        // The hand's own place on the bar: free it first if the bar is full.
        if (!player.hasFreeInventorySpace() && player.inventory.size >= player.inventorySize) {
            return "{\"error\":\"the bag is full\"}";
        }
        if (!player.addToInventory(item, false)) return "{\"error\":\"could not put it in the bag\"}";
        given.add(item);
        player.ChangeHeldItem(player.inventory.indexOf(item, true), false);
        com.interrupt.dungeoneer.entities.Item held = player.GetHeldItem();
        return "{\"held\":" + quote(held == null ? "nothing" : held.name) + ",\"class\":" + quote(item.getClass().getSimpleName())
                + ",\"tex\":" + item.tex + ",\"heldTex\":" + item.getHeldTex() + ",\"sheet\":" + quote(String.valueOf(item.spriteAtlas))
                + ",\"mesh\":" + quote(String.valueOf(item.meshFile)) + ",\"viewMesh\":" + quote(String.valueOf(item.viewMeshFile)) + "}";
    }

    /**
     * Puts the player (and so the view) where asked: x, y in tiles, z the player's height (kept if not
     * given), and either rot/yrot as the game keeps them, or a place to look at (lx, ly, lh). Held each
     * frame of the job, so the player's own mouse and feet don't move it while the picture is taken.
     */
    private boolean place(Job job) {
        Player player = Game.instance != null ? Game.instance.player : null;
        if (player == null) return false;
        boolean any = job.has("x") || job.has("rot") || job.has("lx");
        if (!any) return false;
        if (Float.isNaN(job.lift)) job.lift = player.z - floorAt(player.x, player.y, player.z);
        if (job.has("x")) player.x = job.f("x", player.x);
        if (job.has("y")) player.y = job.f("y", player.y);
        // Without a height asked for, the player stays as high above the floor as they were (down stairs too).
        if (job.has("z")) player.z = job.f("z", player.z);
        else if (job.has("x") || job.has("y")) player.z = floorAt(player.x, player.y, player.z - job.lift) + job.lift;
        player.xa = 0f;
        player.ya = 0f;
        player.za = 0f;
        if (job.has("rot")) player.rot = job.f("rot", player.rot);
        if (job.has("yrot")) player.yrot = job.f("yrot", player.yrot);
        if (job.has("lx")) {
            PerspectiveCamera camera = GameManager.renderer != null ? GameManager.renderer.camera : null;
            float eyeHeight = camera != null ? camera.position.y : player.z + 0.5f;
            float dx = job.f("lx", player.x) - player.x, dy = job.f("ly", player.y) - player.y;
            float dh = job.f("lh", eyeHeight) - eyeHeight;
            // The game turns its view from straight along -y: by yrot up, then by rot + 3.14 round.
            player.rot = (float) Math.atan2(-dx, -dy) - 3.14f;
            player.yrot = (float) Math.atan2(dh, Math.sqrt(dx * dx + dy * dy));
        }
        return true;
    }

    private static float floorAt(float x, float y, float otherwise) {
        Level level = GameManager.renderer != null ? GameManager.renderer.loadedLevel : null;
        if (level == null) return otherwise;
        com.interrupt.dungeoneer.tiles.Tile tile = level.getTileOrNull((int) Math.floor(x), (int) Math.floor(y));
        return tile != null ? tile.getFloorHeight(x, y) : otherwise;
    }

    /** Loads a save slot, as the title screen does (the most recently saved one if none is given). */
    private static String carryOn(int slot) {
        // Delver only loads a game from its title screen: loading over one being played breaks its drawing.
        com.interrupt.dungeoneer.GameApplication app = com.interrupt.dungeoneer.GameApplication.instance;
        if (app != null && app.getScreen() instanceof com.interrupt.dungeoneer.screens.GameScreen) {
            return "{\"loaded\":false,\"why\":\"a game is being played: Delver only loads one from its title screen\"}";
        }
        if (slot < 0) {
            long newest = -1;
            for (int i = 0; i < 3; i++) {
                File folder = new File("save/" + i);
                long when = newestIn(folder);
                if (when > newest) {
                    newest = when;
                    slot = i;
                }
            }
        }
        if (slot < 0) return "{\"loaded\":false,\"why\":\"no saves\"}";
        com.interrupt.dungeoneer.GameApplication.SetScreen(new com.interrupt.dungeoneer.screens.LoadingScreen(
                com.interrupt.managers.StringManager.get("screens.MainMenuScreen.loadingSaveSlot"), slot));
        return "{\"loading\":" + slot + "}";
    }

    private static long newestIn(File folder) {
        File[] files = folder.listFiles();
        if (files == null) return -1;
        long newest = -1;
        for (File file : files) newest = Math.max(newest, file.isDirectory() ? newestIn(file) : file.lastModified());
        return newest;
    }

    /**
     * A menu that does nothing but look, as it is drawn (after the world, where the game's own menus are, and
     * so where leaving the game from one saves it), for any of this mod's models among the level's things,
     * and save the game there if asked: what a save made from a menu would hold.
     */
    private static final class MenuSave extends com.interrupt.dungeoneer.overlays.Overlay {
        final boolean save;
        volatile String result;

        MenuSave(boolean save) {
            this.save = save;
        }

        @Override
        public void tick(float delta) {
            if (result != null) return;
            int ours = 0, looked = 0;
            Level level = GameManager.renderer != null ? GameManager.renderer.loadedLevel : null;
            if (level != null) {
                Array<?>[] lists = {level.entities, level.non_collidable_entities, level.static_entities};
                for (Array<?> list : lists) {
                    if (list == null) continue;
                    for (int i = 0; i < list.size; i++) {
                        Entity e = (Entity) list.get(i);
                        looked++;
                        if (e.drawable instanceof DrawableMesh && ((DrawableMesh) e.drawable).meshFile != null
                                && (((DrawableMesh) e.drawable).meshFile.startsWith("hd-item/") || ((DrawableMesh) e.drawable).meshFile.startsWith("hd-torch/"))) ours++;
                    }
                }
            }
            String saved = "false";
            if (save) {
                try {
                    GameManager.getGame().save();
                    saved = "true";
                } catch (Throwable problem) {
                    saved = quote(String.valueOf(problem));
                }
            }
            result = "{\"looked\":" + looked + ",\"modelsIn\":" + ours + ",\"saved\":" + saved + "}";
            com.interrupt.dungeoneer.overlays.OverlayManager.instance.remove(this);
        }

        @Override
        public void onShow() {
        }

        @Override
        public void onHide() {
        }
    }

    /** Closes the pause menu (or whatever menu is over the game). */
    private static String resume() {
        com.interrupt.dungeoneer.overlays.OverlayManager overlays = com.interrupt.dungeoneer.overlays.OverlayManager.instance;
        com.interrupt.dungeoneer.overlays.Overlay current = overlays != null ? overlays.current() : null;
        if (current == null || !current.visible) return "{\"resumed\":false,\"why\":\"nothing over the game\"}";
        String what = current.getClass().getSimpleName();
        overlays.remove(current);
        return "{\"resumed\":true,\"closed\":" + quote(what) + "}";
    }

    private byte[] picture(float scale) throws Exception {
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        org.lwjgl.opengl.GL11.glReadBuffer(org.lwjgl.opengl.GL11.GL_FRONT);
        Pixmap shot = ScreenUtils.getFrameBufferPixmap(0, 0, w, h);
        org.lwjgl.opengl.GL11.glReadBuffer(org.lwjgl.opengl.GL11.GL_BACK);
        scale = Math.max(0.1f, Math.min(scale, 1f));
        int ow = Math.max(1, Math.round(w * scale)), oh = Math.max(1, Math.round(h * scale));
        // Turned the right way up, then made the size asked for.
        Pixmap upright = new Pixmap(w, h, Pixmap.Format.RGB888);
        for (int y = 0; y < h; y++) upright.drawPixmap(shot, 0, y, 0, h - 1 - y, w, 1);
        Pixmap out = new Pixmap(ow, oh, Pixmap.Format.RGB888);
        out.setFilter(Pixmap.Filter.BiLinear);
        out.drawPixmap(upright, 0, 0, w, h, 0, 0, ow, oh);
        upright.dispose();
        File file = File.createTempFile("hddelver-shot", ".png");
        PixmapIO.writePNG(new FileHandle(file), out);
        shot.dispose();
        out.dispose();
        byte[] bytes = Files.readAllBytes(file.toPath());
        file.delete();
        return bytes;
    }

    /** The garbage collectors so far: how many times each has run and for how long in all, and the memory in use. */
    private static String gcReport() {
        StringBuilder out = new StringBuilder("{");
        for (java.lang.management.GarbageCollectorMXBean gc : java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()) {
            if (out.length() > 1) out.append(',');
            out.append(quote(gc.getName())).append(":[").append(gc.getCollectionCount()).append(',').append(gc.getCollectionTime()).append(']');
        }
        Runtime rt = Runtime.getRuntime();
        out.append(",\"usedMb\":").append((rt.totalMemory() - rt.freeMemory()) / (1024 * 1024));
        return out.append('}').toString();
    }

    /**
     * How many of the four ways the player can take a step, by the game's own test. 0 is stuck: put by hand
     * under a low roof, say, where the game lets them turn but not walk.
     */
    private static int waysOn(Level level, Player player) {
        if (level == null) return 0;
        int ways = 0;
        for (int i = 0; i < 4; i++) {
            float x = player.x + (i == 0 ? 0.05f : i == 1 ? -0.05f : 0f), y = player.y + (i == 2 ? 0.05f : i == 3 ? -0.05f : 0f);
            if (level.isFree(x, y, player.z, player.collision, 0.35f, false, null) && level.checkEntityCollision(x, y, player.z, player.collision, player) == null) ways++;
        }
        return ways;
    }

    private String status() {
        StringBuilder out = new StringBuilder("{");
        Player player = Game.instance != null ? Game.instance.player : null;
        Level level = GameManager.renderer != null ? GameManager.renderer.loadedLevel : null;
        out.append("\"fps\":").append(Gdx.graphics.getFramesPerSecond());
        out.append(",\"screen\":[").append(Gdx.graphics.getWidth()).append(',').append(Gdx.graphics.getHeight()).append(']');
        out.append(",\"debugView\":").append(main.filterView);
        out.append(",\"gpuWorldMs\":").append(num(main.worldTimer.milliseconds())).append(",\"gpuFilterMs\":").append(num(main.filterTimer.milliseconds()))
                .append(",\"modCpuMs\":").append(num(main.modMilliseconds()))
                .append(",\"cpuBeforeMs\":").append(num(main.partMillis[0])).append(",\"cpuWorldMs\":").append(num(main.partMillis[1]))
                .append(",\"cpuFilterMs\":").append(num(main.partMillis[2])).append(",\"worldCalls\":").append(num(main.worldCallsAverage))
                .append(",\"steps\":").append(Prof.report())
                .append(",\"gc\":").append(gcReport())
                .append(",\"modKbPerFrame\":").append(num(main.modKbPerFrame)).append(",\"frameMs\":").append(num(Gdx.graphics.getDeltaTime() * 1000f));
        if (level != null) {
            out.append(",\"level\":{\"name\":").append(quote(level.levelName)).append(",\"file\":").append(quote(level.levelFileName))
                    .append(",\"theme\":").append(quote(level.theme)).append(",\"size\":[").append(level.width).append(',').append(level.height).append("]}");
        }
        if (player != null) {
            out.append(",\"player\":{\"x\":").append(num(player.x)).append(",\"y\":").append(num(player.y)).append(",\"z\":").append(num(player.z))
                    .append(",\"rot\":").append(num(player.rot)).append(",\"yrot\":").append(num(player.yrot))
                    .append(",\"floor\":").append(num(floorAt(player.x, player.y, Float.NaN)))
                    .append(",\"ways\":").append(waysOn(level, player)).append('}');
        }
        PerspectiveCamera camera = GameManager.renderer != null ? GameManager.renderer.camera : null;
        if (camera != null) {
            // In the level's terms: across, along, height.
            out.append(",\"eye\":[").append(num(camera.position.x)).append(',').append(num(camera.position.z)).append(',').append(num(camera.position.y))
                    .append("],\"looking\":[").append(num(camera.direction.x)).append(',').append(num(camera.direction.z)).append(',').append(num(camera.direction.y)).append(']');
        }
        return out.append('}').toString();
    }

    private String entities(float radius) {
        Player player = Game.instance != null ? Game.instance.player : null;
        Level level = GameManager.renderer != null ? GameManager.renderer.loadedLevel : null;
        StringBuilder out = new StringBuilder("[");
        if (level == null) return "[]";
        float px = player != null ? player.x : 0f, py = player != null ? player.y : 0f;
        boolean first = true;
        Array<?>[] lists = {level.entities, level.non_collidable_entities, level.static_entities};
        String[] names = {"entities", "non_collidable", "static"};
        for (int l = 0; l < lists.length; l++) {
            if (lists[l] == null) continue;
            for (int i = 0; i < lists[l].size; i++) {
                Entity e = (Entity) lists[l].get(i);
                if (e == null || e == player) continue;
                float d = (float) Math.hypot(e.x - px, e.y - py);
                if (d > radius) continue;
                if (!first) out.append(',');
                first = false;
                out.append("{\"class\":").append(quote(e.getClass().getSimpleName())).append(",\"list\":").append(quote(names[l]))
                        .append(",\"x\":").append(num(e.x)).append(",\"y\":").append(num(e.y)).append(",\"z\":").append(num(e.z))
                        .append(",\"distance\":").append(num(d)).append(",\"solid\":").append(e.isSolid).append(",\"active\":").append(e.isActive)
                        .append(",\"scale\":").append(num(e.scale));
                if (e.drawable instanceof DrawableSprite) {
                    DrawableSprite s = (DrawableSprite) e.drawable;
                    out.append(",\"draws\":\"sprite\",\"tex\":").append(s.tex).append(",\"sheet\":").append(quote(s.atlas != null ? s.atlas.name : null));
                } else if (e.drawable instanceof DrawableMesh) {
                    DrawableMesh m = (DrawableMesh) e.drawable;
                    out.append(",\"draws\":\"mesh\",\"mesh\":").append(quote(m.meshFile)).append(",\"texture\":").append(quote(m.textureFile));
                } else if (e.drawable != null) {
                    out.append(",\"draws\":").append(quote(e.drawable.getClass().getSimpleName()));
                }
                out.append('}');
            }
        }
        return out.append(']').toString();
    }

    static String num(float v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }

    private static void hitWall(Level level, String kind, int pellets) {
        com.badlogic.gdx.math.Vector3 eye = GameManager.renderer.camera.position, way = GameManager.renderer.camera.direction;
        if ("arrow".equals(kind) || "snap".equals(kind)) {
            com.interrupt.dungeoneer.entities.projectiles.Missile arrow = new com.interrupt.dungeoneer.entities.projectiles.Missile() {
                @Override
                public Array<Entity> lineCollidesWithEntities(com.badlogic.gdx.math.Vector3 from, com.badlogic.gdx.math.Vector3 to, com.badlogic.gdx.math.Vector3 wall) {
                    return new Array<Entity>();   // it looks for the player, and the test room has none
                }

                // Nor is there a game for its dust and its broken halves to go into.
                @Override
                public void makeDustEffect() {
                }

                @Override
                public void doHitEffect(float x, float y, float z, Level into) {
                }

                @Override
                public void doBreak() {
                    isActive = false;
                }
            };
            arrow.breakChance = "snap".equals(kind) ? 1f : 0f;
            arrow.x = eye.x + way.x * 0.3f;
            arrow.y = eye.z + way.z * 0.3f;
            arrow.z = eye.y + way.y * 0.3f + 0.45f;
            arrow.xa = way.x * 0.3f;
            arrow.ya = way.z * 0.3f;
            arrow.za = way.y * 0.3f;
            arrow.updateDrawable();
            level.entities.add(arrow);
            return;
        }
        boolean bomb = "bomb".equals(kind);
        for (int i = 0; i < pellets; i++) {
            com.badlogic.gdx.math.collision.Ray ray = new com.badlogic.gdx.math.collision.Ray(eye.cpy(), way.cpy());
            if (i > 0) ray.direction.add((float) Math.random() * 0.14f - 0.07f, (float) Math.random() * 0.14f - 0.07f, (float) Math.random() * 0.14f - 0.07f).nor();
            com.badlogic.gdx.math.Vector3 at = new com.badlogic.gdx.math.Vector3(), normal = new com.badlogic.gdx.math.Vector3();
            if (!com.interrupt.dungeoneer.collision.Collidor.intersectRayTriangles(ray, GameManager.renderer.GetCollisionTrianglesAlong(ray, 20f), at, normal)) continue;
            at.mulAdd(ray.direction, bomb ? -0.3f : -0.1f);
            float[][] ways = bomb ? new float[][] {{0, 0, -1}, {1, 0, 0}, {0, 1, 0}, {-1, 0, 0}, {0, -1, 0}, {0, 0, 1}} : new float[][] {{-normal.x, -normal.z, -normal.y}};
            for (float[] w : ways) {
                float wide = bomb ? 1.2f : 0.5f;
                com.interrupt.dungeoneer.entities.ProjectedDecal mark = new com.interrupt.dungeoneer.entities.ProjectedDecal(Entity.ArtType.sprite, 19, wide);
                mark.direction = new com.badlogic.gdx.math.Vector3(w[0] + 0.0005f, w[1] + 0.0003f, w[2] + 0.0004f);
                mark.x = at.x;
                mark.y = at.z;
                mark.z = at.y;
                mark.end = wide * 0.6f;
                mark.start = 0.01f;
                level.entities.add(mark);
            }
        }
    }

    static String quote(String text) {
        if (text == null) return "null";
        StringBuilder out = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 32) out.append(String.format("\\u%04x", (int) c));
            else out.append(c);
        }
        return out.append('"').toString();
    }
}
