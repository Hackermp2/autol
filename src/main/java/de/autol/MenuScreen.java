package de.autol;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.ArrayList;
import java.util.List;

public class MenuScreen extends Screen {
    private static final String[] TABS = {"Allgemein", "Ausloeser", "PvP", "Void", "Panik", "Befehle"};
    private final AutoL mod;
    private int tab = 0;
    private static final int ROWS = 6;
    private int page = 0;
    private boolean waiting = false; // wartet auf neue Paniktaste

    MenuScreen(AutoL mod) {
        super(Component.literal("AutoL"));
        this.mod = mod;
    }

    @Override
    protected void init() {
        int left = width / 2 - 155;
        int tw = Math.min(62, (width - 8) / TABS.length);
        for (int i = 0; i < TABS.length; i++) {
            final int n = i;
            Button b = Button.builder(Component.literal(TABS[i]), x -> { tab = n; waiting = false; rebuildWidgets(); })
                    .bounds(width / 2 - tw * TABS.length / 2 + i * tw, 24, tw - 2, 20).build();
            b.active = i != tab;
            addRenderableWidget(b);
        }
        if (tab == 0) {
            toggle("aktiv", "Mod", left + 55, 50, 200);
            slider("herzen", "Herzgrenze", 1, 10, " Herzen", 72);
            slider("lavaHerzen", "Lava", 1, 10, " Herzen", 94);
            slider("feuerHerzen", "Feuer", 1, 10, " Herzen", 116);
            EditBox box = new EditBox(font, left + 55, 152, 200, 20, Component.literal("Nachricht"));
            box.setMaxLength(256);
            box.setValue(mod.get("nachricht"));
            box.setResponder(text -> mod.set("nachricht", text));
            addRenderableWidget(box);
        } else if (tab == 1) {
            grid(AutoL.TRIGGER, 50);
        } else if (tab == 2) {
            addRenderableWidget(Button.builder(Component.literal("Alle PvP an"), x -> all(true))
                    .bounds(left, 50, 153, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Alle PvP aus"), x -> all(false))
                    .bounds(left + 157, 50, 153, 20).build());
            grid(AutoL.PVP, 76);
        } else if (tab == 4) {
            toggle("panik", "Mehrtasten-Panik", left + 55, 50, 200);
            slider("panikTasten", "Mindestens", 2, 8, " Tasten", 74);
            toggle("panikOhneLaufen", "Lauftasten ignorieren", left + 55, 98, 200);
            addRenderableWidget(Button.builder(keyLabel(), b -> {
                waiting = true;
                b.setMessage(Component.literal("Taste druecken (Entf = keine)"));
            }).bounds(left + 55, 146, 200, 20).build());
            toggle("panikTasteAn", "Paniktaste aktiv", left + 55, 170, 200);
        } else if (tab == 5) {
            List<String[]> all = causes();
            int pages = (all.size() + ROWS - 1) / ROWS;
            for (int i = 0; i < ROWS && page * ROWS + i < all.size(); i++) {
                String key = "cmd_" + all.get(page * ROWS + i)[0];
                EditBox box = new EditBox(font, left + 115, 50 + i * 22, 195, 20,
                        Component.literal(all.get(page * ROWS + i)[1]));
                box.setMaxLength(256);
                box.setHint(Component.literal(mod.get("nachricht")));
                box.setValue(mod.get(key));
                box.setResponder(text -> mod.set(key, text));
                addRenderableWidget(box);
            }
            addRenderableWidget(Button.builder(Component.literal("< Zurueck"), x -> {
                page = (page + pages - 1) % pages; rebuildWidgets();
            }).bounds(left, 188, 153, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Weiter >"), x -> {
                page = (page + 1) % pages; rebuildWidgets();
            }).bounds(left + 157, 188, 153, 20).build());
        } else {
            slider("minY_overworld", "Oberwelt Y", -128, 200, "", 60);
            slider("minY_nether", "Nether Y", -64, 120, "", 84);
            slider("minY_end", "End Y", -64, 120, "", 108);
        }
        addRenderableWidget(Button.builder(Component.literal("Fertig"), x -> onClose())
                .bounds(width / 2 - 75, height - 24, 150, 20).build());
    }

    private static List<String[]> causes() {
        List<String[]> all = new ArrayList<>(List.of(AutoL.TRIGGER));
        for (String[] t : AutoL.PVP) all.add(new String[] {t[0], "PvP " + t[1]});
        all.add(new String[] {"panikMehr", "Mehrtasten-Panik"});
        all.add(new String[] {"panikEinzel", "Paniktaste"});
        return all;
    }

    private Component keyLabel() {
        int code = (int) mod.num("panikTaste", 80);
        Component name = code > 0 ? InputConstants.Type.KEYSYM.getOrCreate(code).getDisplayName()
                : Component.literal("keine");
        return Component.literal("Paniktaste: ").append(name);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (!waiting) return super.keyPressed(event);
        int code = event.key();
        if (code != 256) // Esc bricht ab
            mod.set("panikTaste", String.valueOf(code == 261 ? -1 : code));
        waiting = false;
        rebuildWidgets();
        return true;
    }

    private void grid(String[][] entries, int top) {
        for (int i = 0; i < entries.length; i++)
            toggle(entries[i][0], entries[i][1], width / 2 - 155 + (i % 2) * 157, top + (i / 2) * 21, 153);
    }

    private void all(boolean value) {
        for (String[] t : AutoL.PVP) mod.set(t[0], String.valueOf(value));
        rebuildWidgets();
    }

    private void toggle(String key, String name, int x, int y, int w) {
        addRenderableWidget(Button.builder(label(key, name), b -> {
            mod.set(key, String.valueOf(!mod.on(key)));
            b.setMessage(label(key, name));
        }).bounds(x, y, w, 20).build());
    }

    private Component label(String key, String name) {
        return Component.literal(name + ": " + (mod.on(key) ? "AN" : "AUS"));
    }

    private void slider(String key, String name, int min, int max, String unit, int y) {
        double start = Math.clamp((mod.num(key, min) - min) / (max - min), 0.0, 1.0);
        AbstractSliderButton s = new AbstractSliderButton(width / 2 - 100, y, 200, 20, Component.empty(), start) {
            { updateMessage(); }
            private int current() { return (int) Math.round(min + value * (max - min)); }
            @Override protected void updateMessage() {
                setMessage(Component.literal(name + ": " + current() + unit));
            }
            @Override protected void applyValue() { mod.set(key, String.valueOf(current())); }
        };
        addRenderableWidget(s);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        g.drawCenteredString(font, title, width / 2, 8, 0xFFFFFFFF);
        if (tab == 5) {
            List<String[]> all = causes();
            for (int i = 0; i < ROWS && page * ROWS + i < all.size(); i++)
                g.drawString(font, all.get(page * ROWS + i)[1], width / 2 - 155, 56 + i * 22, 0xFFFFFFFF);
        }
        if (tab == 0) g.drawCenteredString(font, "Standardbefehl:", width / 2, 140, 0xFFFFFFFF);
    }

    @Override
    public void onClose() {
        mod.save();
        super.onClose();
    }
}
