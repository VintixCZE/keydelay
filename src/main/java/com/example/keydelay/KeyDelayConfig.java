package com.example.keydelay;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Shared config: a list of (keyboard key, delay in ms) entries, saved to config/keydelay.json. */
public final class KeyDelayConfig {
    public static final int MAX_DELAY = 2000;
    public static final int MAX_ENTRIES = 8;
    public static final int DEFAULT_DELAY = 100;

    public static final class Entry {
        public String key;   // e.g. "key.keyboard.space"
        public int delay;    // milliseconds, 0 = off

        public Entry() {}

        public Entry(String key, int delay) {
            this.key = key;
            this.delay = delay;
        }
    }

    public static final List<Entry> ENTRIES = new ArrayList<>();
    /** GLFW key codes by Minecraft key name (the part after "key.keyboard."). */
    public static final Map<String, Integer> KEY_CODES = buildKeyCodes();

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type LIST_TYPE = new TypeToken<List<Entry>>() {}.getType();
    private static final Map<String, Integer> CACHE = new HashMap<>();

    private KeyDelayConfig() {}

    /** Delay for a key's saved name (KeyMapping.saveString()), or 0. */
    public static int delayFor(String keyString) {
        Integer d = CACHE.get(keyString);
        return d == null ? 0 : d;
    }

    public static Entry find(String keyString) {
        for (Entry e : ENTRIES) {
            if (e.key != null && e.key.equals(keyString)) return e;
        }
        return null;
    }

    public static String displayName(String keyString) {
        String n = keyString;
        if (n.startsWith("key.keyboard.")) n = n.substring("key.keyboard.".length());
        else if (n.startsWith("key.mouse.")) n = "mouse " + n.substring("key.mouse.".length());
        return n.replace('.', ' ').toUpperCase();
    }

    private static void rebuildCache() {
        CACHE.clear();
        for (Entry e : ENTRIES) {
            if (e.key != null && e.delay > 0) CACHE.put(e.key, Math.min(e.delay, MAX_DELAY));
        }
    }

    public static void load() {
        Path p = path();
        ENTRIES.clear();
        if (Files.exists(p)) {
            try (Reader r = Files.newBufferedReader(p)) {
                List<Entry> loaded = GSON.fromJson(r, LIST_TYPE);
                if (loaded != null) {
                    for (Entry e : loaded) {
                        if (e != null && e.key != null && ENTRIES.size() < MAX_ENTRIES) ENTRIES.add(e);
                    }
                }
            } catch (IOException | RuntimeException ex) {
                System.err.println("[keydelay] Could not read config: " + ex);
            }
        }
        rebuildCache();
    }

    public static void save() {
        rebuildCache();
        try (Writer w = Files.newBufferedWriter(path())) {
            GSON.toJson(ENTRIES, LIST_TYPE, w);
        } catch (IOException ex) {
            System.err.println("[keydelay] Could not save config: " + ex);
        }
    }

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("keydelay.json");
    }

    private static Map<String, Integer> buildKeyCodes() {
        Map<String, Integer> m = new HashMap<>();
        for (char c = 'a'; c <= 'z'; c++) m.put(String.valueOf(c), GLFW.GLFW_KEY_A + (c - 'a'));
        for (int d = 0; d <= 9; d++) m.put(String.valueOf(d), GLFW.GLFW_KEY_0 + d);
        for (int f = 1; f <= 12; f++) m.put("f" + f, GLFW.GLFW_KEY_F1 + (f - 1));
        m.put("space", GLFW.GLFW_KEY_SPACE);
        m.put("left.shift", GLFW.GLFW_KEY_LEFT_SHIFT);
        m.put("right.shift", GLFW.GLFW_KEY_RIGHT_SHIFT);
        m.put("left.control", GLFW.GLFW_KEY_LEFT_CONTROL);
        m.put("right.control", GLFW.GLFW_KEY_RIGHT_CONTROL);
        m.put("left.alt", GLFW.GLFW_KEY_LEFT_ALT);
        m.put("right.alt", GLFW.GLFW_KEY_RIGHT_ALT);
        m.put("tab", GLFW.GLFW_KEY_TAB);
        m.put("enter", GLFW.GLFW_KEY_ENTER);
        m.put("backspace", GLFW.GLFW_KEY_BACKSPACE);
        m.put("escape", GLFW.GLFW_KEY_ESCAPE);
        m.put("caps.lock", GLFW.GLFW_KEY_CAPS_LOCK);
        m.put("grave.accent", GLFW.GLFW_KEY_GRAVE_ACCENT);
        m.put("minus", GLFW.GLFW_KEY_MINUS);
        m.put("equal", GLFW.GLFW_KEY_EQUAL);
        m.put("comma", GLFW.GLFW_KEY_COMMA);
        m.put("period", GLFW.GLFW_KEY_PERIOD);
        m.put("slash", GLFW.GLFW_KEY_SLASH);
        m.put("backslash", GLFW.GLFW_KEY_BACKSLASH);
        m.put("semicolon", GLFW.GLFW_KEY_SEMICOLON);
        m.put("apostrophe", GLFW.GLFW_KEY_APOSTROPHE);
        m.put("left.bracket", GLFW.GLFW_KEY_LEFT_BRACKET);
        m.put("right.bracket", GLFW.GLFW_KEY_RIGHT_BRACKET);
        m.put("up", GLFW.GLFW_KEY_UP);
        m.put("down", GLFW.GLFW_KEY_DOWN);
        m.put("left", GLFW.GLFW_KEY_LEFT);
        m.put("right", GLFW.GLFW_KEY_RIGHT);
        m.put("insert", GLFW.GLFW_KEY_INSERT);
        m.put("delete", GLFW.GLFW_KEY_DELETE);
        m.put("home", GLFW.GLFW_KEY_HOME);
        m.put("end", GLFW.GLFW_KEY_END);
        m.put("page.up", GLFW.GLFW_KEY_PAGE_UP);
        m.put("page.down", GLFW.GLFW_KEY_PAGE_DOWN);
        return m;
    }
}
