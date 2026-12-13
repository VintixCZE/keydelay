package com.example.keydelay;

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

import java.util.ArrayList;
import java.util.List;

/**
 * Entry point. The real work happens in KeyDelayHandler, which a mixin on
 * KeyMapping feeds with every key event (see KeyMappingMixin).
 *
 * Commands:  /keydelay set <binding> <ms>   (0 removes the delay)
 *            /keydelay list | clear | debug
 */
public class KeyDelayClient implements ClientModInitializer {
    private static boolean debug = false;
    private int debugTicks = 0;

    @Override
    public void onInitializeClient() {
        KeyDelayConfig.load();
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            KeyDelayHandler.tick(mc);
            if (debug && mc.gui != null && ++debugTicks % 20 == 0) {
                mc.gui.getChat().addMessage(Component.literal(KeyDelayHandler.debugLine()));
            }
        });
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
        if (keyString.equals("key.keyboard.unknown")) {
            src.sendFeedback(Component.literal(arg + " has no key assigned."));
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
