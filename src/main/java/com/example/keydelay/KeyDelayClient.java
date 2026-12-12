package com.example.keydelay;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Adds a configurable delay between physically pressing a key and the game
 * reacting to it. Delays are set per keyboard key in the Mod Menu screen
 * (or with /keydelay) and apply to every game binding on that key.
 *
 * How it works: at the start of every client tick the mod looks at the real
 * (GLFW) state of each binding whose key has a delay. Press and release
 * changes are queued with a due time = now + delay. The game's own key state
 * for that binding is overwritten each tick with the delayed state, and the
 * game's own immediate click events for it are thrown away. When a queued
 * press comes due, the mod re-injects it as a normal key press.
 *
 * Delays are applied on tick boundaries, so the real delay is rounded up to
 * the next 50 ms tick. Only active while no screen is open.
 */
public class KeyDelayClient implements ClientModInitializer {
    private final Map<KeyMapping, Tracked> tracked = new IdentityHashMap<>();
    private boolean screenWasOpen = true;
    private static boolean debug = false;
    private int debugTicks = 0;

    private record PhysKey(boolean mouse, int code) {
        boolean isDown(long window) {
            return mouse
                    ? GLFW.glfwGetMouseButton(window, code) == GLFW.GLFW_PRESS
                    : GLFW.glfwGetKey(window, code) == GLFW.GLFW_PRESS;
        }

        InputConstants.Key toKey() {
            return (mouse ? InputConstants.Type.MOUSE : InputConstants.Type.KEYSYM).getOrCreate(code);
        }
    }

    private record Event(long due, boolean down) {}

    private static final class Tracked {
        final PhysKey key;
        boolean last;
        boolean applied;
        final ArrayDeque<Event> queue = new ArrayDeque<>();

        Tracked(PhysKey key, boolean last) {
            this.key = key;
            this.last = last;
        }
    }

    @Override
    public void onInitializeClient() {
        KeyDelayConfig.load();
        ClientTickEvents.START_CLIENT_TICK.register(this::onTick);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommandManager.literal("keydelay")
                        .then(ClientCommandManager.literal("set")
                                .then(ClientCommandManager.argument("binding", StringArgumentType.word())
                                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(shortNames(), builder))
                                        .then(ClientCommandManager.argument("ms", IntegerArgumentType.integer(0, KeyDelayConfig.MAX_DELAY))
                                                .executes(ctx -> setDelay(
                                                        ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "binding"),
                                                        IntegerArgumentType.getInteger(ctx, "ms"))))))
                        .then(ClientCommandManager.literal("list")
                                .executes(ctx -> listDelays(ctx.getSource())))
                        .then(ClientCommandManager.literal("clear")
                                .executes(ctx -> clearDelays(ctx.getSource())))
                        .then(ClientCommandManager.literal("debug")
                                .executes(ctx -> {
                                    debug = !debug;
                                    ctx.getSource().sendFeedback(Component.literal(
                                            "Key Delay debug " + (debug ? "ON (prints once per second)" : "OFF")));
                                    return 1;
                                }))));
    }

    // ---- per-tick logic -------------------------------------------------

    private void debugReport(Minecraft mc) {
        long window = GLFW.glfwGetCurrentContext();
        StringBuilder sb = new StringBuilder("[keydelay] ctx=").append(window != 0L)
                .append(" screen=").append(mc.screen == null ? "none" : mc.screen.getClass().getSimpleName())
                .append(" tracked=").append(tracked.size())
                .append(" entries=").append(KeyDelayConfig.ENTRIES.size())
                .append(" | jump=").append(mc.options.keyJump.saveString())
                .append(" delay(jump)=").append(KeyDelayConfig.delayFor(mc.options.keyJump.saveString()));
        for (Map.Entry<KeyMapping, Tracked> e : tracked.entrySet()) {
            Tracked t = e.getValue();
            sb.append(" | ").append(e.getKey().getName())
                    .append(" phys=").append(t.last)
                    .append(" applied=").append(t.applied)
                    .append(" queued=").append(t.queue.size());
        }
        mc.gui.getChat().addMessage(Component.literal(sb.toString()));
    }

    private void onTick(Minecraft mc) {
        if (debug && ++debugTicks % 20 == 0) debugReport(mc);
        if (mc.player == null || mc.screen != null) {
            tracked.clear();
            screenWasOpen = true;
            return;
        }
        long window = GLFW.glfwGetCurrentContext();
        if (window == 0L) return;

        long now = System.nanoTime() / 1_000_000L;
        boolean resync = screenWasOpen;
        screenWasOpen = false;

        for (KeyMapping m : mc.options.keyMappings) {
            String saved = m.saveString();
            int delay = KeyDelayConfig.delayFor(saved);
            Tracked t = tracked.get(m);
            PhysKey key = delay > 0 ? parse(saved) : null;

            if (key == null) {
                if (t != null) {
                    // Delay removed or key unbound: hand control back to the game.
                    m.setDown(t.key.isDown(window));
                    tracked.remove(m);
                }
                continue;
            }
            if (t == null || !t.key.equals(key)) {
                // Start tracking; a key that is already held is ignored until released.
                t = new Tracked(key, key.isDown(window));
                tracked.put(m, t);
            }

            boolean phys = key.isDown(window);
            if (resync) {
                // A screen just closed: a still-held key must be released and pressed again.
                t.last = phys;
                t.applied = false;
                t.queue.clear();
            } else if (phys != t.last) {
                t.last = phys;
                t.queue.add(new Event(now + delay, phys));
            }

            // Throw away the game's own immediate presses for this binding.
            while (m.consumeClick()) { /* discard */ }

            while (!t.queue.isEmpty() && t.queue.peek().due() <= now) {
                Event e = t.queue.poll();
                t.applied = e.down();
                if (e.down()) {
                    KeyMapping.click(t.key.toKey()); // delayed press, as if just pressed
                }
            }
            m.setDown(t.applied);
        }
    }

    private static PhysKey parse(String saved) {
        if (saved == null) return null;
        if (saved.startsWith("key.mouse.")) {
            String n = saved.substring("key.mouse.".length());
            switch (n) {
                case "left": return new PhysKey(true, 0);
                case "right": return new PhysKey(true, 1);
                case "middle": return new PhysKey(true, 2);
                default:
                    try {
                        return new PhysKey(true, Integer.parseInt(n) - 1);
                    } catch (NumberFormatException ex) {
                        return null;
                    }
            }
        }
        if (saved.startsWith("key.keyboard.")) {
            Integer code = KeyDelayConfig.KEY_CODES.get(saved.substring("key.keyboard.".length()));
            return code == null ? null : new PhysKey(false, code);
        }
        return null;
    }

    // ---- commands -------------------------------------------------------

    private static List<String> shortNames() {
        List<String> out = new ArrayList<>();
        for (KeyMapping m : Minecraft.getInstance().options.keyMappings) {
            String n = m.getName();
            out.add(n.startsWith("key.") ? n.substring(4) : n);
        }
        return out;
    }

    private static KeyMapping resolve(String arg) {
        for (KeyMapping m : Minecraft.getInstance().options.keyMappings) {
            String n = m.getName();
            if (n.equals(arg) || n.equals("key." + arg)) return m;
        }
        return null;
    }

    /** /keydelay set <binding> <ms>: sets the delay for whatever key that binding is on right now. */
    private static int setDelay(FabricClientCommandSource src, String arg, int ms) {
        KeyMapping m = resolve(arg);
        if (m == null) {
            src.sendFeedback(Component.literal("No key binding called '" + arg + "'. Press Tab to see the list."));
            return 0;
        }
        String keyString = m.saveString();
        if (!keyString.startsWith("key.keyboard.") || parse(keyString) == null) {
            src.sendFeedback(Component.literal(arg + " is not on a supported keyboard key. Use the Mod Menu screen instead."));
            return 0;
        }
        KeyDelayConfig.Entry e = KeyDelayConfig.find(keyString);
        if (e == null) {
            if (KeyDelayConfig.ENTRIES.size() >= KeyDelayConfig.MAX_ENTRIES) {
                src.sendFeedback(Component.literal("Too many entries (max " + KeyDelayConfig.MAX_ENTRIES + ")."));
                return 0;
            }
            e = new KeyDelayConfig.Entry(keyString, ms);
            KeyDelayConfig.ENTRIES.add(e);
        } else {
            e.delay = ms;
        }
        KeyDelayConfig.save();
        src.sendFeedback(Component.literal("Delay for key " + KeyDelayConfig.displayName(keyString) + " set to " + ms + " ms"));
        return 1;
    }

    private static int listDelays(FabricClientCommandSource src) {
        if (KeyDelayConfig.ENTRIES.isEmpty()) {
            src.sendFeedback(Component.literal("No key delays set. Use Mod Menu > Key Delay > Configure."));
            return 1;
        }
        for (KeyDelayConfig.Entry e : KeyDelayConfig.ENTRIES) {
            src.sendFeedback(Component.literal(KeyDelayConfig.displayName(e.key) + ": " + e.delay + " ms"));
        }
        return 1;
    }

    private static int clearDelays(FabricClientCommandSource src) {
        KeyDelayConfig.ENTRIES.clear();
        KeyDelayConfig.save();
        src.sendFeedback(Component.literal("All key delays cleared"));
        return 1;
    }
}
