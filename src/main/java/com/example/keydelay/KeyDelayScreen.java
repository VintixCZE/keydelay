package com.example.keydelay;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Map;

/**
 * Config screen opened from Mod Menu. Each row is one keyboard key plus a delay in ms.
 * The delay applies to every game action bound to that key.
 *
 * To avoid depending on version-specific key event classes, "press a key"
 * capture polls GLFW from tick() instead of overriding keyPressed().
 */
public class KeyDelayScreen extends Screen {
    private final Screen parent;

    private boolean capturing = false;
    private boolean armed = false;     // true once all keys have been released after starting capture
    private int captureIndex = -1;     // -1 = adding a new entry, otherwise the row being changed

    public KeyDelayScreen(Screen parent) {
        super(Component.literal("Key Delay"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Font f = this.font;
        int cx = this.width / 2;

        addLabel(this.title, cx, 12);

        if (capturing) {
            addLabel(Component.literal("Press a key on your keyboard..."), cx, this.height / 2 - 16);
            addLabel(Component.literal("(Esc or Cancel to abort)"), cx, this.height / 2 - 4);
            addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> {
                capturing = false;
                rebuildWidgets();
            }).bounds(cx - 50, this.height / 2 + 12, 100, 20).build());
            return;
        }

        List<KeyDelayConfig.Entry> entries = KeyDelayConfig.ENTRIES;
        int y = 36;
        for (int i = 0; i < entries.size(); i++) {
            final int idx = i;
            KeyDelayConfig.Entry e = entries.get(i);

            addRenderableWidget(Button.builder(Component.literal(KeyDelayConfig.displayName(e.key)),
                    b -> startCapture(idx)).bounds(cx - 150, y, 140, 20).build());

            EditBox box = new EditBox(f, cx - 5, y, 60, 20, Component.literal("Delay"));
            box.setFilter(s -> s.matches("\\d{0,4}"));
            box.setValue(String.valueOf(e.delay));
            box.setResponder(s -> {
                int v = 0;
                try {
                    v = s.isEmpty() ? 0 : Math.min(Integer.parseInt(s), KeyDelayConfig.MAX_DELAY);
                } catch (NumberFormatException ignored) {
                }
                KeyDelayConfig.ENTRIES.get(idx).delay = v;
                KeyDelayConfig.save();
            });
            addRenderableWidget(box);

            StringWidget ms = new StringWidget(Component.literal("ms"), f);
            ms.setPosition(cx + 60, y + 6);
            addRenderableWidget(ms);

            addRenderableWidget(Button.builder(Component.literal("X"), b -> {
                KeyDelayConfig.ENTRIES.remove(idx);
                KeyDelayConfig.save();
                rebuildWidgets();
            }).bounds(cx + 90, y, 20, 20).build());

            y += 24;
        }

        Button add = Button.builder(Component.literal("+ Add key"), b -> startCapture(-1))
                .bounds(cx - 150, y + 4, 140, 20).build();
        add.active = entries.size() < KeyDelayConfig.MAX_ENTRIES;
        addRenderableWidget(add);

        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
                .bounds(cx + 10, y + 4, 100, 20).build());

        addLabel(Component.literal("Delay applies to every game action bound to that key. 0 = off."), cx, y + 32);
    }

    private void addLabel(Component text, int centerX, int y) {
        StringWidget w = new StringWidget(text, this.font);
        w.setPosition(centerX - this.font.width(text) / 2, y);
        addRenderableWidget(w);
    }

    private void startCapture(int index) {
        capturing = true;
        armed = false;
        captureIndex = index;
        rebuildWidgets();
    }

    @Override
    public void tick() {
        super.tick();
        if (!capturing) return;

        long window = GLFW.glfwGetCurrentContext();
        if (window == 0L) return;

        String pressed = null;
        for (Map.Entry<String, Integer> e : KeyDelayConfig.KEY_CODES.entrySet()) {
            if (GLFW.glfwGetKey(window, e.getValue()) == GLFW.GLFW_PRESS) {
                pressed = e.getKey();
                break;
            }
        }

        if (!armed) {
            if (pressed == null) armed = true; // wait until everything is released first
            return;
        }
        if (pressed == null) return;

        if (!pressed.equals("escape")) {
            String keyString = "key.keyboard." + pressed;
            KeyDelayConfig.Entry existing = KeyDelayConfig.find(keyString);
            if (captureIndex < 0) {
                if (existing == null && KeyDelayConfig.ENTRIES.size() < KeyDelayConfig.MAX_ENTRIES) {
                    KeyDelayConfig.ENTRIES.add(new KeyDelayConfig.Entry(keyString, KeyDelayConfig.DEFAULT_DELAY));
                }
            } else if (existing == null && captureIndex < KeyDelayConfig.ENTRIES.size()) {
                KeyDelayConfig.ENTRIES.get(captureIndex).key = keyString;
            }
            KeyDelayConfig.save();
        }
        capturing = false;
        rebuildWidgets();
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return !capturing; // Esc cancels a capture instead of closing the screen
    }

    @Override
    public void onClose() {
        KeyDelayConfig.save();
        this.minecraft.setScreen(parent);
    }
}
