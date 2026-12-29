package de.autol;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;

public class MenuScreen extends Screen {
    private static final String[] TABS = {"Allgemein", "Auslöser", "Sturz", "PvP", "Panik", "Befehle", "Mehr"};
    private static final String[] MODI = {"Automatisch", "Ab Falldistanz", "Beides"};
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
            half("testmodus", "Testmodus", 0, 176, "Zeigt nur an, was ausgelöst hätte. Es wird kein Befehl gesendet.");
            half("ton", "Ton", 1, 176, "Spielt beim Auslösen einen Ton ab.");
        } else if (tab == 1) {
            grid(AutoL.TRIGGER, 46);
        } else if (tab == 2) {
            half("fall", "Fallschaden", 0, 48, "Löst vor einem gefährlichen Aufprall aus.");
            half("elytra", "Elytra-Crash", 1, 48, "Löst aus, bevor du gegen eine Wand, auf den Boden oder in Lava fliegst.");
            int modus = Math.clamp((int) mod.num("fallModus", 0), 0, 2);
            Button b = Button.builder(Component.literal("Fallschutz: " + MODI[modus]), x -> {
                mod.set("fallModus", String.valueOf((modus + 1) % 3)); rebuildWidgets();
            }).bounds(width / 2 - 100, 71, 200, 20).build();
            b.setTooltip(Tooltip.create(Component.literal("Automatisch: nach berechnetem Schaden und deiner Herzgrenze.\n"
                    + "Ab Falldistanz: nur nach der Zahl der Blöcke.\nBeides: was zuerst zutrifft.")));
            addRenderableWidget(b);
            slider("fallDistanz", "Falldistanz", 3, 150, " Blöcke", 94).active = modus != 0;
            zeit("fallVorlauf", "Fall-Vorlauf", 4, 60, 117);
            zeit("elytraVorlauf", "Elytra-Vorlauf", 4, 60, 140);
            slider("elytraHaltbarkeit", "Elytra-Haltbarkeit", 1, 100, "", 163);
            half("elytraKaputt", "Elytra kaputt", 0, 186, "Löst aus, wenn die Elytra unter die eingestellte Haltbarkeit fällt und ein Absturz gefährlich wäre.");
            half("lava", "Lava/Feuer", 1, 186, "Gilt auch für einen Sturz in Lava.");
        } else if (tab == 3) {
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
                b.setMessage(Component.literal("Taste drücken (Entf = keine)"));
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
            addRenderableWidget(Button.builder(Component.literal("< Zurück"), x -> {
                page = (page + pages - 1) % pages; rebuildWidgets();
            }).bounds(left, 188, 153, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Weiter >"), x -> {
                page = (page + 1) % pages; rebuildWidgets();
            }).bounds(left + 157, 188, 153, 20).build());
        } else {
            slider("minY_overworld", "Oberwelt Y", -128, 200, "", 60);
            slider("minY_nether", "Nether Y", -64, 120, "", 84);
            slider("minY_end", "End Y", -64, 120, "", 108);
            zeit("pause", "Pause zwischen Befehlen", 0, 100, 132);
            zeit("schutzzeit", "Schutzzeit nach Beitritt", 0, 100, 156);
            Button b = toggle("explosionGenau", "Explosionen berechnen", width / 2 - 100, 180, 200);
            b.setTooltip(Tooltip.create(Component.literal("AN: TNT, Kristalle, Betten und Anker lösen nur aus, wenn sie dich "
                    + "trotz Rüstung unter die Herzgrenze bringen.\nAUS: Es zählt nur die Entfernung.")));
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

    // Halbbreiter Schalter mit Erklaerung; spalte 0 links, 1 rechts
    private void half(String key, String name, int spalte, int y, String hilfe) {
        toggle(key, name, width / 2 - 155 + spalte * 157, y, 153).setTooltip(Tooltip.create(Component.literal(hilfe)));
    }

    private Button toggle(String key, String name, int x, int y, int w) {
        return addRenderableWidget(Button.builder(label(key, name), b -> {
            mod.set(key, String.valueOf(!mod.on(key)));
            b.setMessage(label(key, name));
        }).bounds(x, y, w, 20).build());
    }

    private Component label(String key, String name) {
        return Component.literal(name + ": " + (mod.on(key) ? "AN" : "AUS"));
    }

    private AbstractSliderButton slider(String key, String name, int min, int max, String unit, int y) {
        return slider(key, name, min, max, y, n -> n + unit);
    }

    // Wert in Ticks, Anzeige in Sekunden
    private void zeit(String key, String name, int min, int max, int y) {
        slider(key, name, min, max, y, n -> String.format(Locale.GERMAN, "%.2f s", n / 20.0));
    }

    private AbstractSliderButton slider(String key, String name, int min, int max, int y, IntFunction<String> text) {
        double start = Math.clamp((mod.num(key, min) - min) / (max - min), 0.0, 1.0);
        AbstractSliderButton s = new AbstractSliderButton(width / 2 - 100, y, 200, 20, Component.empty(), start) {
            { updateMessage(); }
            private int current() { return (int) Math.round(min + value * (max - min)); }
            @Override protected void updateMessage() {
                setMessage(Component.literal(name + ": " + text.apply(current())));
            }
            @Override protected void applyValue() { mod.set(key, String.valueOf(current())); }
        };
        return addRenderableWidget(s);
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
        if (tab == 0 && !mod.zuletzt.isEmpty() && height >= 250)
            g.drawCenteredString(font, "Zuletzt: " + mod.zuletzt, width / 2, 204, 0xFFAAAAAA);
    }

    @Override
    public void onClose() {
        mod.save();
        super.onClose();
    }
}
