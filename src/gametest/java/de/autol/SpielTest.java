package de.autol;

import java.nio.file.*;
import java.util.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;

@SuppressWarnings("UnstableApiUsage")
public class SpielTest implements FabricClientGameTest {
    final List<String> log = new ArrayList<>();
    AutoL mod; ClientGameTestContext c; TestSingleplayerContext sp;
    void cmd(String s) { sp.getServer().runCommand(s); }
    void ok(String name, boolean gut, Object info) { log.add((gut ? "OK   " : "FEHL ") + name + " -> " + info); schreiben(); }
    void schreiben() { try { Files.write(Path.of(System.getenv("ERGEBNIS")), log); } catch (Exception e) { throw new RuntimeException(e); } }
    float hp() { return c.computeOnClient(mc -> mc.player.getHealth() + mc.player.getAbsorptionAmount()); }

    void neu() {
        if (hp() <= 0) { c.runOnClient(mc -> { mc.player.respawn(); mc.setScreen(null); }); c.waitTicks(40); }
        cmd("clear @a"); cmd("effect clear @a"); cmd("kill @e[type=!player]");
        cmd("fill -20 -60 -20 20 -51 20 air"); cmd("fill -20 -61 -20 20 -61 20 grass_block"); cmd("tp @a 0 -60 0 0 0");
        c.waitTicks(5);
        cmd("effect give @a instant_health 1 10"); 
        c.waitTicks(30); cmd("effect clear @a"); c.waitTicks(15);
        c.runOnClient(mc -> { mod.zuletzt = ""; for (String k : new String[]{"fallModus"}) mod.set(k, "0"); mod.set("fallDistanz", "20"); });
    }
    /** erster Ausloeser innerhalb von n Ticks, danach Lebensverlust */
    String warten(int n) {
        String erst = "";
        for (int i = 0; i < n; i++) {
            c.waitTick();
            String s = c.computeOnClient(mc -> mod.zuletzt);
            if (erst.isEmpty() && !s.isEmpty()) erst = s + " [Tick " + i + "]";
        }
        return erst;
    }
    void fall(String name, int hoehe, String erwartet) {
        cmd("tp @a 0.5 " + (-60 + hoehe) + " 0.5 0 0");
        String s = warten(20 + hoehe * 2);
        ok(name, erwartet.isEmpty() ? s.isEmpty() : s.startsWith(erwartet), "'" + s + "' Leben danach " + hp());
    }
    void fliegen(double vx, double vy, double vz) {
        sp.getServer().runOnServer(srv -> { var q = srv.getPlayerList().getPlayers().get(0); q.setDeltaMovement(vx, vy, vz); });
        c.runOnClient(mc -> {
            mc.player.setDeltaMovement(vx, vy, vz);
            mc.player.startFallFlying();
            mc.player.connection.send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
        });
    }

    @Override public void runTest(ClientGameTestContext ctx) {
        c = ctx;
        try { lauf(); log.add("FERTIG"); }
        catch (Throwable t) { try { log.add("ZUSTAND " + c.computeOnClient(mc -> (mc.screen == null ? "kein Fenster" : mc.screen.getClass().getName()) + " spieler=" + (mc.player != null) + " welt=" + (mc.level != null) + " server=" + (mc.getSingleplayerServer() == null ? "-" : mc.getSingleplayerServer().isReady() + "/" + mc.getSingleplayerServer().getTickCount()))); } catch (Throwable x) { log.add("ZUSTAND? " + x); }
            log.add("ABBRUCH " + t + " " + Arrays.toString(Arrays.copyOf(t.getStackTrace(), 6))); }
        schreiben();
    }

    void lauf() throws Exception {
        mod = (AutoL) FabricLoader.getInstance().getEntrypoints("client", ClientModInitializer.class).stream().filter(x -> x instanceof AutoL).findFirst().get();
        if ("1".equals(System.getenv("NURLADEN"))) { long t0 = System.nanoTime(); sp = c.worldBuilder().create(); log.add("OK   geladen in " + (System.nanoTime() - t0) / 1000000 + " ms"); schreiben(); sp.close(); return; }
        sp = c.worldBuilder().create();
        sp.getClientWorld().waitForChunksRender();
        cmd("gamemode survival @a"); cmd("difficulty normal"); cmd("gamerule naturalRegeneration false"); cmd("gamerule natural_health_regeneration false");
        c.runOnClient(mc -> mod.set("testmodus", "true"));
        c.waitTicks(30);

        // Menue: passen alle Seiten auf den Bildschirm, ueberlappt nichts?
        for (int i = 0; i < 7; i++) {
            final int n = i;
            String r = c.computeOnClient(mc -> {
                try {
                    MenuScreen m = new MenuScreen(mod);
                    var f = MenuScreen.class.getDeclaredField("tab"); f.setAccessible(true); f.setInt(m, n);
                    mc.setScreen(m);
                    List<AbstractWidget> w = new ArrayList<>(); for (var x : m.children()) if (x instanceof AbstractWidget a) w.add(a);
                    StringBuilder b = new StringBuilder();
                    for (int x = 0; x < w.size(); x++) {
                        var a = w.get(x);
                        if (a.getX() < 0 || a.getY() < 0 || a.getRight() > m.width || a.getBottom() > m.height) b.append("raus:" + a.getMessage().getString() + "; ");
                        for (int y = x + 1; y < w.size(); y++) { var q = w.get(y);
                            if (a.getX() < q.getRight() && q.getX() < a.getRight() && a.getY() < q.getBottom() && q.getY() < a.getBottom())
                                b.append(a.getMessage().getString() + " x " + q.getMessage().getString() + "; "); }
                    }
                    return w.size() + " Elemente bei " + m.width + "x" + m.height + " " + (b.isEmpty() ? "sauber" : b);
                } catch (Exception e) { return "Fehler " + e; }
            });
            c.waitTicks(3);
            ok("Menue Seite " + i, r.endsWith("sauber"), r);
        }
        c.runOnClient(mc -> mc.setScreen(null));

        neu(); fall("Fall 10, volles Leben", 10, "");
        neu(); fall("Fall 20", 20, "Fallschaden (20");
        neu(); c.runOnClient(mc -> { mod.set("fallModus", "1"); mod.set("fallDistanz", "6"); }); fall("Falldistanz 6, Fall 10", 10, "Falldistanz");
        neu(); c.runOnClient(mc -> { mod.set("fallModus", "1"); mod.set("fallDistanz", "15"); }); fall("Falldistanz 15, Fall 10", 10, "");
        neu(); cmd("fill -3 -60 -3 3 -59 3 water"); fall("Fall 30 in Wasser", 30, "");
        neu(); cmd("fill -3 -60 -3 3 -60 3 slime_block"); fall("Fall 30 auf Schleim", 30, "");
        neu(); cmd("fill -3 -60 -3 3 -60 3 hay_block"); fall("Fall 30 auf Heu", 30, "");
        neu(); cmd("item replace entity @a armor.feet with netherite_boots[enchantments={feather_falling:4,protection:4}]"); fall("Fall 20 Federfall IV + Schutz IV", 20, "");
        neu(); cmd("fill -3 -60 -3 3 -60 3 lava"); fall("Fall 10 in Lava", 10, "Sturz in Lava");
        neu(); cmd("effect give @a slow_falling 30"); fall("Fall 20 Sanfter Fall", 20, "");

        // Elytra
        cmd("fill -20 -30 45 20 30 46 stone"); cmd("forceload add -32 -32 32 64");
        neu(); cmd("item replace entity @a armor.chest with elytra"); cmd("tp @a 0.5 0 0.5 0 0"); c.waitTicks(3); fliegen(0, 0, 2.6);
        String s = warten(35); ok("Elytra frontal gegen Wand", s.startsWith("Elytra-Crash"), "'" + s + "' Leben danach " + hp());
        neu(); cmd("item replace entity @a armor.chest with elytra"); cmd("tp @a 0.5 0 0.5 0 0"); c.waitTicks(3); fliegen(0, 0, 1.2);
        s = warten(50); ok("Elytra langsam gegen Wand (ungefaehrlich)", s.isEmpty(), "'" + s + "' Leben danach " + hp());
        // Schaetzung gegen Wirklichkeit, Herzgrenze hoch, damit immer ausgeloest wird
        for (double v : new double[]{1.4, 1.8, 2.2}) {
            neu(); c.runOnClient(mc -> mod.set("herzen", "9.8")); cmd("item replace entity @a armor.chest with elytra"); cmd("tp @a 0.5 0 0.5 0 0"); c.waitTicks(3); fliegen(0, 0, v);
            s = warten(60); ok("Vergleich Elytra Tempo " + v, s.startsWith("Elytra-Crash"), "'" + s + "' echter Schaden Herzen " + (20 - hp()) / 2);
        }
        for (int h : new int[]{8, 13, 19}) { neu(); cmd("item replace entity @a armor.feet with diamond_boots[enchantments={feather_falling:2,protection:3}]"); fall("Vergleich Federfall II + Schutz III, Fall " + h, h, "Fallschaden"); }
        for (int h : new int[]{8, 15, 21}) { neu(); fall("Vergleich ohne Schutz, Fall " + h, h, "Fallschaden"); }
        c.runOnClient(mc -> mod.set("herzen", "4"));
        neu(); cmd("item replace entity @a armor.chest with elytra"); cmd("tp @a 0.5 0 0.5 180 0"); c.waitTicks(3); fliegen(0, 0, -1.2);
        s = warten(40); ok("Elytra freier Flug", s.isEmpty(), "'" + s + "'");
        neu(); cmd("item replace entity @a armor.chest with elytra"); cmd("tp @a 0.5 -52 0.5 180 0"); c.waitTicks(3); fliegen(0, -0.1, -0.7);
        s = warten(100); ok("Elytra sanfte Landung", s.isEmpty(), "'" + s + "' Leben danach " + hp());
        neu(); cmd("item replace entity @a armor.chest with elytra"); cmd("tp @a 0.5 -10 0.5 180 85"); c.waitTicks(3); fliegen(0, -1, 0);
        s = warten(50); ok("Elytra Sturzflug auf Boden", s.startsWith("Elytra-Sturz"), "'" + s + "' Leben danach " + hp());
        neu(); cmd("item replace entity @a armor.chest with elytra[damage=425]"); cmd("tp @a 0.5 0 0.5 180 0"); c.waitTicks(3); fliegen(0, 0, -0.7);
        s = warten(15); ok("Elytra fast kaputt", s.startsWith("Elytra fast kaputt"), "'" + s + "'");

        neu(); cmd("item replace entity @a armor.chest with elytra[damage=425]"); cmd("tp @a 0.5 -56 0.5 180 0"); c.waitTicks(1); fliegen(0, 0, -0.7);
        s = warten(15); ok("Elytra fast kaputt, aber niedrig", s.isEmpty(), "'" + s + "'");
        neu(); cmd("item replace entity @a weapon.offhand with totem_of_undying"); c.waitTicks(5); cmd("damage @p 100 minecraft:generic");
        s = warten(20); ok("Totem", s.startsWith("Totem"), "'" + s + "' Leben " + hp());
        neu(); cmd("summon tnt 2 -60 0 {fuse:60}"); s = warten(10); ok("TNT nah", s.startsWith("TNT"), "'" + s + "'");
        neu(); for (String t : new String[]{"head with netherite_helmet", "chest with netherite_chestplate", "legs with netherite_leggings", "feet with netherite_boots"}) cmd("item replace entity @a armor." + t + "[enchantments={protection:4}]");
        c.waitTicks(5); cmd("summon tnt 7 -60 0 {fuse:60}"); s = warten(10); ok("TNT fern mit Netherit", s.isEmpty(), "'" + s + "'");
        // Kein Testmodus: Befehl geht wirklich raus und das Spiel laeuft weiter
        neu(); c.runOnClient(mc -> mod.set("testmodus", "false")); fall("Fall 20 mit echtem Befehl", 20, "Fallschaden");
        // Nach Weltwechsel mit wenig Leben: Schutzzeit
        sp.close();
    }
}
