package com.example.keydelay;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * Core logic. The mixin on KeyMapping calls interceptSet/interceptClick for every
 * key event the game receives. For a key with a delay (while playing, no screen open)
 * the event is swallowed and queued; tick() re-injects it once its due time has passed.
 * Swallowing the events at the source means the game never sees the early input at all.
 */
public final class KeyDelayHandler {
    private record Pending(long due, InputConstants.Key key, boolean down) {}

    private static final Map<String, ArrayDeque<Pending>> QUEUES = new HashMap<>();
    private static final Map<String, Boolean> PHYS_DOWN = new HashMap<>();
    private static boolean injecting = false;

    // Counters for /keydelay debug
    public static int swallowedSets = 0;
    public static int swallowedClicks = 0;
    public static int injected = 0;

    private KeyDelayHandler() {}

    private static boolean playing(Minecraft mc) {
        return mc != null && mc.player != null && mc.screen == null;
    }

    private static long nowMs() {
        return System.nanoTime() / 1_000_000L;
    }

    /** Called at the start of KeyMapping.set(key, down). Returns true to cancel the original call. */
    public static boolean interceptSet(InputConstants.Key key, boolean down) {
        if (injecting) return false;
        if (!playing(Minecraft.getInstance())) return false;
        String name = key.getName();
        int delay = KeyDelayConfig.delayFor(name);
        if (delay <= 0) return false;

        boolean wasDown = PHYS_DOWN.getOrDefault(name, false);
        if (down) {
            if (wasDown) {
                swallowedSets++;
                return true; // key repeat while held: ignore
            }
            PHYS_DOWN.put(name, true);
        } else {
            if (!wasDown) return false; // released something we never delayed (e.g. pressed in a menu)
            PHYS_DOWN.put(name, false);
        }
        QUEUES.computeIfAbsent(name, k -> new ArrayDeque<>()).add(new Pending(nowMs() + delay, key, down));
        swallowedSets++;
        return true;
    }

    /** Called at the start of KeyMapping.click(key). Returns true to cancel the original call. */
    public static boolean interceptClick(InputConstants.Key key) {
        if (injecting) return false;
        if (!playing(Minecraft.getInstance())) return false;
        if (KeyDelayConfig.delayFor(key.getName()) <= 0) return false;
        swallowedClicks++; // the delayed press re-creates the click when it comes due
        return true;
    }

    /** Called at the start of every client tick. */
    public static void tick(Minecraft mc) {
        if (!playing(mc)) {
            QUEUES.clear();
            PHYS_DOWN.clear();
            return;
        }
        long now = nowMs();
        injecting = true;
        try {
            for (ArrayDeque<Pending> q : QUEUES.values()) {
                while (!q.isEmpty() && q.peek().due() <= now) {
                    Pending p = q.poll();
                    KeyMapping.set(p.key(), p.down());
                    if (p.down()) {
                        KeyMapping.click(p.key()); // as if the key was just pressed
                    }
                    injected++;
                }
            }
        } finally {
            injecting = false;
        }
    }

    public static String debugLine() {
        int pending = 0;
        for (ArrayDeque<Pending> q : QUEUES.values()) pending += q.size();
        return "[keydelay] entries=" + KeyDelayConfig.ENTRIES.size()
                + " swallowedSets=" + swallowedSets
                + " swallowedClicks=" + swallowedClicks
                + " injected=" + injected
                + " pending=" + pending
                + " held=" + PHYS_DOWN.values().stream().filter(b -> b).count();
    }
}
