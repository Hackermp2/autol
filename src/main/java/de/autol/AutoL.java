package de.autol;

import java.io.*;
import java.nio.file.*;
import java.util.Properties;
import java.util.HashSet;
import java.util.Set;
import org.lwjgl.glfw.GLFW;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.Items;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public class AutoL implements ClientModInitializer {
    private final Properties cfg = new Properties();
    private boolean openMenu = false;
    private boolean panicHeld = false;
    private boolean keyHeld = false;
    private boolean freeBefore = false; // im letzten Tick war kein Fenster offen
    private String lastCause = null; // zuletzt gesendete Ursache
    private float sentHp = 0;        // Leben beim letzten Senden
    private int pending = 0;         // Ticks, bis der Standardbefehl als Ersatz kommt
    private float pendingHp = 0;
    private boolean pendingAuto = false;
    private boolean failed = false;  // Server hat den Befehl abgelehnt
    private Object lastLevel = null;
    private Vec3 lastPos = null;
    private static final String[] FEHLER = {"unknown command", "unknown or incomplete", "unbekannt",
        "permission", "berechtigung", "keine rechte", "nicht erlaubt", "not allowed", "existiert nicht"};
    private float lastHp = -1;
    private float lastHit = 0;
    private int hitAge = 0;
    private int schutzTicks = 0;   // nach Beitritt/Weltwechsel keine automatische Ausloesung
    private int ruhe = 0;          // Ticks ohne Gefahr
    private int seitSenden = 0;    // Ticks seit dem letzten Befehl
    private int elytraTicks = 0;   // so viele Ticks nacheinander droht ein Elytra-Aufprall
    private int totems = -1;
    private int totemWeg = 0;      // Ticks, in denen ein verschwundenes Totem noch zaehlt
    private int totemAlarm = 0;
    private KeyMapping menuTaste, schalterTaste;
    String zuletzt = "";           // letzte Ausloesung, Anzeige im Menue
    private String pvp = null;     // Art des letzten Spielerschadens, sonst null

    @Override
    public void onInitializeClient() {
        load();
        ClientCommandRegistrationCallback.EVENT.register((d, access) -> d.register(
            ClientCommandManager.literal("autol")
                .executes(c -> { openMenu = true; return 1; })
                .then(ClientCommandManager.literal("toggle").executes(c -> {
                    set("aktiv", String.valueOf(!on("aktiv")));
                    save();
                    c.getSource().sendFeedback(Component.literal("AutoL: " + (on("aktiv") ? "AN" : "AUS")));
                    return 1;
                }))
                .then(ClientCommandManager.literal("reload").executes(c -> {
                    load();
                    c.getSource().sendFeedback(Component.literal("AutoL: Config neu geladen"));
                    return 1;
                }))));
        menuTaste = taste("key.autol.menu");
        schalterTaste = taste("key.autol.toggle");
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (pending == 0) return;
            String text = message.getString().toLowerCase(java.util.Locale.ROOT);
            if (text.startsWith("autol")) return;
            for (String f : FEHLER)
                if (text.contains(f)) { failed = true; pending = 1; return; }
        });
    }

    private static KeyMapping taste(String name) {
        return KeyBindingHelper.registerKeyBinding(new KeyMapping(name, InputConstants.Type.KEYSYM,
                InputConstants.UNKNOWN.getValue(), KeyMapping.Category.MISC));
    }

    static final String[][] TRIGGER = {
        {"leben", "Wenig Leben"}, {"naechster", "Nächster Treffer"}, {"lava", "Lava/Feuer"},
        {"void", "Void"}, {"fall", "Fallschaden"}, {"elytra", "Elytra-Crash"},
        {"elytraKaputt", "Elytra fast kaputt"}, {"totem", "Totem verbraucht"},
        {"creeper", "Creeper"}, {"tnt", "TNT/Lore"}, {"kristall", "Endkristall"},
        {"warden", "Warden"}, {"feuerball", "Feuerball"}, {"block", "Amboss/Tropfstein"},
        {"falle", "Bett/Anker"}};
    static final String[][] PVP = {
        {"pvpNahkampf", "Nahkampf"}, {"pvpMace", "Mace"}, {"pvpSpeer", "Speer"},
        {"pvpPfeil", "Pfeile"}, {"pvpDreizack", "Dreizack"}, {"pvpTrank", "Tränke"},
        {"pvpFeuerwerk", "Feuerwerk"}};

    private void load() {
        cfg.clear();
        cfg.setProperty("aktiv", "true");
        cfg.setProperty("nachricht", "/l");
        cfg.setProperty("panik", "true");
        cfg.setProperty("panikTasten", "3");
        cfg.setProperty("panikTasteAn", "true");
        cfg.setProperty("panikTaste", String.valueOf(GLFW.GLFW_KEY_P));
        cfg.setProperty("panikOhneLaufen", "true");
        cfg.setProperty("herzen", "4");
        cfg.setProperty("lavaHerzen", "5");
        cfg.setProperty("feuerHerzen", "3");
        cfg.setProperty("minY_overworld", "-66");
        cfg.setProperty("minY_nether", "-2");
        cfg.setProperty("minY_end", "30");
        cfg.setProperty("fallModus", "0");          // 0 automatisch, 1 ab Falldistanz, 2 beides
        cfg.setProperty("fallDistanz", "20");       // Bloecke
        cfg.setProperty("fallVorlauf", "20");       // Ticks vor dem Aufprall
        cfg.setProperty("elytraVorlauf", "24");
        cfg.setProperty("elytraHaltbarkeit", "10");
        cfg.setProperty("explosionGenau", "true");
        cfg.setProperty("pause", "0");              // Ticks zwischen zwei Befehlen
        cfg.setProperty("schutzzeit", "20");        // Ticks nach Beitritt/Weltwechsel
        cfg.setProperty("ton", "true");
        cfg.setProperty("testmodus", "false");
        for (String[] t : TRIGGER) cfg.setProperty(t[0], "true");
        for (String[] t : PVP) cfg.setProperty(t[0], "false");
        Path file = FabricLoader.getInstance().getConfigDir().resolve("autol.properties");
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file)) { cfg.load(r); }
            catch (IOException | IllegalArgumentException e) { e.printStackTrace(); }
        } else {
            save();
        }
    }

    void save() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("autol.properties");
        try (Writer w = Files.newBufferedWriter(file)) { cfg.store(w, "AutoL"); }
        catch (IOException e) { e.printStackTrace(); }
    }

    String get(String key) { return cfg.getProperty(key, ""); }
    void set(String key, String value) { cfg.setProperty(key, value); }
    boolean on(String key) { return Boolean.parseBoolean(get(key)); }

    double num(String key, double fallback) {
        try { return Double.parseDouble(get(key).trim()); }
        catch (Exception e) { return fallback; }
    }

    private static String pvpKind(DamageSource src) {
        Entity direct = src.getDirectEntity();
        if (direct instanceof Player a) {
            var item = a.getMainHandItem().getItem();
            if (item == Items.MACE) return "pvpMace";
            if (BuiltInRegistries.ITEM.getKey(item).getPath().endsWith("_spear")) return "pvpSpeer";
            return "pvpNahkampf";
        }
        if (direct instanceof Projectile shot && shot.getOwner() instanceof Player) {
            EntityType<?> t = shot.getType();
            if (t == EntityType.TRIDENT) return "pvpDreizack";
            if (t == EntityType.SPLASH_POTION || t == EntityType.LINGERING_POTION) return "pvpTrank";
            if (t == EntityType.FIREWORK_ROCKET) return "pvpFeuerwerk";
            return "pvpPfeil";
        }
        return null;
    }

    private void tick(Minecraft mc) {
        if (openMenu) { openMenu = false; mc.setScreen(new MenuScreen(this)); }
        while (menuTaste.consumeClick()) if (mc.screen == null) mc.setScreen(new MenuScreen(this));
        boolean umschalten = false;
        while (schalterTaste.consumeClick()) umschalten = !umschalten;
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) { lastHp = -1; lastHit = 0; lastCause = null; pvp = null; pending = 0; failed = false; lastPos = null; lastLevel = null; totems = -1; totemAlarm = 0; return; }
        if (umschalten) {
            set("aktiv", String.valueOf(!on("aktiv")));
            save();
            p.displayClientMessage(Component.literal("AutoL: " + (on("aktiv") ? "AN" : "AUS")), true);
        }

        float hp = p.getHealth() + p.getAbsorptionAmount();
        seitSenden++;
        if (mc.level != lastLevel) { schutzTicks = (int) num("schutzzeit", 20); lastCause = null; totems = -1; totemAlarm = 0; }
        // Waehrend der Schutzzeit laedt das Leben erst: Aenderungen sind dann keine Treffer
        if (schutzTicks > 0 || mc.level != lastLevel) { lastHp = hp; lastHit = 0; }
        if (lastHp >= 0 && hp < lastHp) { lastHit = lastHp - hp; hitAge = 0; }
        lastHp = hp;
        if (++hitAge > 40) lastHit = 0;

        // Ersatz: eigener Befehl ohne Wirkung -> Standardbefehl
        Vec3 pos = p.position();
        boolean teleport = mc.level != lastLevel || (lastPos != null && pos.distanceTo(lastPos) > 8);
        lastLevel = mc.level;
        lastPos = pos;
        if (pending > 0) {
            if (teleport || hp >= pendingHp + 3 || !p.isAlive() || !on("aktiv")) {
                pending = 0;
            } else if (--pending == 0 && (failed || !pendingAuto || danger(mc, p, hp) != null)) {
                sendText(p, get("nachricht").trim());
                p.displayClientMessage(Component.literal("AutoL: Ersatzbefehl gesendet"), false);
            }
            if (pending == 0) failed = false;
        }

        // Mehrtasten-Panik: im Spiel, Chat und Esc-Menue, erst nach Loslassen erneut
        boolean panic = on("aktiv") && on("panik")
                && (mc.screen == null || mc.screen instanceof ChatScreen || mc.screen instanceof PauseScreen)
                && pressedKeys(mc) >= (int) num("panikTasten", 3);
        // Eigene Paniktaste (P oeffnet selbst ein Fenster, daher auch den Tick davor pruefen)
        int code = (int) num("panikTaste", GLFW.GLFW_KEY_P);
        boolean key = code > 0 && GLFW.glfwGetKey(GLFW.glfwGetCurrentContext(), code) == GLFW.GLFW_PRESS;
        boolean keyNow = key && !keyHeld && (mc.screen == null || mc.screen instanceof PauseScreen || freeBefore)
                && on("aktiv") && on("panikTasteAn");
        keyHeld = key;
        freeBefore = mc.screen == null;

        if (keyNow || (panic && !panicHeld)) {
            ausloesen(p, keyNow ? "panikEinzel" : "panikMehr", "Panik");
        }
        panicHeld = panic;

        totemPruefen(p);
        if (schutzTicks > 0) { schutzTicks--; return; }
        if (!on("aktiv") || p.isCreative() || p.isSpectator() || !p.isAlive()) return;

        String grund = danger(mc, p, hp);
        // Erst nach einer halben Sekunde Ruhe gilt dieselbe Ursache wieder als neu
        if (grund == null) { if (++ruhe >= 10) lastCause = null; return; }
        ruhe = 0;
        String[] teile = grund.split("\\|", 2); // Ursache|Anzeigetext
        String cause = teile[0];

        // Erneut nur bei neuer Ursache oder neuem Schaden
        boolean neu = !cause.equals(lastCause) || hp < sentHp;
        if (neu && seitSenden < num("pause", 0)) return; // wird nach der Pause nachgeholt
        sentHp = hp;
        if (neu) {
            lastCause = cause;
            ausloesen(p, cause, teile[1]);
        }
    }

    private void ausloesen(LocalPlayer p, String ursache, String text) {
        boolean test = on("testmodus");
        zuletzt = text;
        seitSenden = 0;
        if (!test) send(p, ursache);
        if (on("ton")) p.playSound(SoundEvents.NOTE_BLOCK_PLING.value(), 1f, 1.5f);
        p.displayClientMessage(Component.literal((test ? "AutoL Test (nichts gesendet): " : "AutoL ausgelöst: ") + text), false);
    }

    // Ein verbrauchtes Totem erkennt man am fehlenden Totem und der langen Regeneration danach
    private void totemPruefen(LocalPlayer p) {
        int jetzt = p.getInventory().countItem(Items.TOTEM_OF_UNDYING);
        if (totems >= 0 && jetzt < totems) totemWeg = 10;
        totems = jetzt;
        if (totemAlarm > 0) totemAlarm--;
        if (totemWeg > 0) {
            totemWeg--;
            var regen = p.getEffect(MobEffects.REGENERATION);
            if (regen != null && regen.getDuration() > 850) { totemAlarm = 20; totemWeg = 0; }
        }
    }

    // Vorlauf in Ticks; die Laufzeit zum Server kommt automatisch dazu
    private int vorlauf(Minecraft mc, LocalPlayer p, String key) {
        var info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(p.getUUID());
        int ping = info == null ? 0 : Math.clamp(info.getLatency(), 0, 1000);
        return (int) num(key, 20) + (ping + 49) / 50;
    }

    private static String herzen(double schaden) {
        return String.format(java.util.Locale.GERMAN, "ca. %.1f Herzen Schaden", schaden / 2);
    }

    // Eigener Befehl je Ursache, sonst der Standardbefehl
    private void send(LocalPlayer p, String ursache) {
        String standard = get("nachricht").trim();
        String msg = get("cmd_" + ursache).trim();
        if (msg.isEmpty()) msg = standard;
        if (!msg.equals(standard) && pending == 0) {
            pending = 20; // 1 Sekunde auf eine Wirkung warten
            pendingHp = p.getHealth() + p.getAbsorptionAmount();
            pendingAuto = !ursache.startsWith("panik");
        }
        sendText(p, msg);
    }

    private void sendText(LocalPlayer p, String msg) {
        if (msg.isEmpty()) return;
        if (msg.startsWith("/")) p.connection.sendCommand(msg.substring(1));
        else p.connection.sendChat(msg);
    }

    // Nur gueltige GLFW-Tastencodes (von, bis)
    private static final int[][] KEYS = {{32, 32}, {39, 39}, {44, 57}, {59, 59}, {61, 61}, {65, 93},
        {96, 96}, {161, 162}, {256, 269}, {280, 284}, {290, 314}, {320, 336}, {340, 348}};

    private int pressedKeys(Minecraft mc) {
        long window = GLFW.glfwGetCurrentContext();
        Set<Integer> ignore = new HashSet<>();
        if (on("panikOhneLaufen")) {
            var o = mc.options;
            for (KeyMapping k : new KeyMapping[] {o.keyUp, o.keyDown, o.keyLeft, o.keyRight,
                    o.keyJump, o.keyShift, o.keySprint})
                ignore.add(KeyBindingHelper.getBoundKeyOf(k).getValue());
        }
        int count = 0;
        for (int[] range : KEYS)
            for (int key = range[0]; key <= range[1]; key++)
                if (!ignore.contains(key) && GLFW.glfwGetKey(window, key) == GLFW.GLFW_PRESS) count++;
        return count;
    }

    private String danger(Minecraft mc, LocalPlayer p, float hp) {
        double limit = num("herzen", 4) * 2;
        Vec3 v = p.getDeltaMovement();

        DamageSource src = p.getLastDamageSource();
        if (src != null) pvp = pvpKind(src);
        if (totemAlarm > 0 && on("totem") && (pvp == null || on(pvp))) return "totem|Totem verbraucht";
        boolean feuerfest = p.hasEffect(MobEffects.FIRE_RESISTANCE);
        boolean feuer = !feuerfest && (p.isInLava() || p.isOnFire());
        if (feuer && p.isInLava()) limit = num("lavaHerzen", 5) * 2;
        else if (feuer) limit = num("feuerHerzen", 3) * 2;
        if (hp > Math.max(limit, num("herzen", 4) * 2)) pvp = null;

        if (pvp == null || on(pvp)) {
            if (hp <= limit && on(feuer ? "lava" : "leben")) return (pvp != null ? pvp : feuer ? "lava" : "leben") + "|wenig Leben";
            if (on("naechster") && lastHit > 0 && hp <= lastHit + 1) return (pvp != null ? pvp : "naechster") + "|nächster Treffer wäre tödlich";
        }

        // Mace-Angriff von oben
        if (on("pvpMace")) for (Player other : mc.level.players()) {
            if (other != p && other.getMainHandItem().is(Items.MACE)
                    && other.getY() > p.getY() + 3 && other.distanceTo(p) < 16) return "pvpMace|Mace-Angriff";
        }

        double minY = mc.level.dimension() == Level.NETHER ? num("minY_nether", -2)
                : mc.level.dimension() == Level.END ? num("minY_end", 30)
                : num("minY_overworld", -66);
        if (on("void") && p.getY() < minY && v.y < -0.5) return "void|Void";

        // Betten (Nether/End) und geladene Seelenanker (sonst) explodieren beim Anklicken
        if (on("falle")) {
            boolean nether = mc.level.dimension() == Level.NETHER;
            boolean end = mc.level.dimension() == Level.END;
            for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(p.getX() - 5, p.getY() - 5, p.getZ() - 5),
                    BlockPos.containing(p.getX() + 5, p.getY() + 6, p.getZ() + 5))) {
                var state = mc.level.getBlockState(pos);
                boolean gefahr = ((nether || end) && state.is(BlockTags.BEDS))
                        || (!nether && state.is(Blocks.RESPAWN_ANCHOR) && state.getValue(RespawnAnchorBlock.CHARGE) > 0);
                if (gefahr && explosionGefaehrlich(p, Math.sqrt(pos.distToCenterSqr(p.position())), 5, hp, limit))
                    return "falle|Explosionsfalle";
            }
        }

        String sturz = p.isFallFlying() ? elytra(mc, p, hp, limit) : fall(mc, p, hp, limit, feuerfest);
        if (!p.isFallFlying()) elytraTicks = 0;
        if (sturz != null) return sturz;

        // Gefahren, die auch bei vollem Leben toeten koennen
        for (Entity e : mc.level.getEntities(p, p.getBoundingBox().inflate(20))) {
            double d = e.distanceTo(p);
            EntityType<?> t = e.getType();
            if (on("creeper") && e instanceof Creeper c && c.getSwellDir() > 0 && Vorhersage.explosion(p, d, c.isPowered() ? 6 : 3) >= hp - 2) return "creeper|Creeper";
            if (on("tnt") && (t == EntityType.TNT || t == EntityType.TNT_MINECART) && d < 9
                    && explosionGefaehrlich(p, d, t == EntityType.TNT ? 4 : 6, hp, limit)) return "tnt|TNT";
            if (on("kristall") && t == EntityType.END_CRYSTAL && d < 8
                    && explosionGefaehrlich(p, d, 6, hp, limit)) return "kristall|Endkristall";
            if (on("warden") && t == EntityType.WARDEN && d < 20) return "warden|Warden";
            if (on("feuerball") && (t == EntityType.FIREBALL || t == EntityType.WITHER_SKULL) && d < 16) return "feuerball|Feuerball";
            if (on("block") && e instanceof FallingBlockEntity fb && e.getY() > p.getY()
                    && Math.hypot(e.getX() - p.getX(), e.getZ() - p.getZ()) < 1.5
                    && (fb.getBlockState().is(BlockTags.ANVIL) || fb.getBlockState().is(Blocks.POINTED_DRIPSTONE)))
                return "block|fallender Block";
        }

        return null;
    }

    // Ausgeschaltet zaehlt wie frueher nur die Entfernung
    private boolean explosionGefaehrlich(LocalPlayer p, double abstand, double staerke, float hp, double limit) {
        return !on("explosionGenau") || hp - Vorhersage.explosion(p, abstand, staerke) <= limit;
    }

    private String fall(Minecraft mc, LocalPlayer p, float hp, double limit, boolean feuerfest) {
        if (p.getDeltaMovement().y > -0.5 || p.onGround() || p.isInWater() || p.isInLava() || p.isPassenger()
                || p.onClimbable() || p.getAbilities().mayfly || p.hasEffect(MobEffects.SLOW_FALLING)) return null;
        boolean imFall = on("fall"), inLava = on("lava") && !feuerfest;
        if (!imFall && !inLava) return null;
        int vor = vorlauf(mc, p, "fallVorlauf");
        Flugbahn.Ergebnis e = Vorhersage.fall(mc, p, Math.max(vor, 60));
        boolean bald = e.ticks() <= vor;
        if (e.art() == Flugbahn.Art.LAVA) return inLava && bald ? "lava|Sturz in Lava" : null;
        if (!imFall || e.art() == Flugbahn.Art.WEICH) return null;
        boolean boden = e.art() == Flugbahn.Art.BODEN;
        if (boden && Vorhersage.weicherBoden(p, e)) return null;

        int modus = (int) num("fallModus", 0);
        if (modus != 1 && boden && bald) {
            double schaden = Vorhersage.fallSchaden(p, e, e.hoehe());
            if (schaden > 0 && hp - schaden <= limit)
                return "fall|Fallschaden (" + Math.round(e.hoehe()) + " Blöcke, " + herzen(schaden) + ")";
        }
        if (modus != 0) {
            double grenze = num("fallDistanz", 20);
            if (p.fallDistance >= grenze || (boden && bald && e.hoehe() >= grenze))
                return "fall|Falldistanz (" + Math.round(boden ? e.hoehe() : p.fallDistance) + " Blöcke)";
        }
        return null;
    }

    private String elytra(Minecraft mc, LocalPlayer p, float hp, double limit) {
        if (on("elytraKaputt")) {
            ItemStack elytra = p.getItemBySlot(EquipmentSlot.CHEST);
            int rest = elytra.isDamageableItem() ? elytra.getMaxDamage() - elytra.getDamageValue() - 1 : Integer.MAX_VALUE;
            int grenze = (int) num("elytraHaltbarkeit", 10);
            if (rest <= grenze) {
                // Nur gefaehrlich, wenn der Absturz von hier aus zu viel Schaden macht
                BlockHitResult unten = ray(p, p.position().add(0, -400, 0));
                boolean wasser = unten.getType() != HitResult.Type.MISS
                        && mc.level.getFluidState(unten.getBlockPos()).is(FluidTags.WATER);
                double hoehe = unten.getType() == HitResult.Type.MISS ? 400 : p.getY() - unten.getLocation().y;
                if (!wasser && hp - Vorhersage.fallSchaden(p, null, hoehe) <= limit)
                    return "elytraKaputt|Elytra fast kaputt (noch " + rest + ")";
            } else if (rest <= grenze + 30 && p.tickCount % 20 == 0) {
                p.displayClientMessage(Component.literal("Elytra fast kaputt: noch " + rest), true);
            }
        }
        if (!on("elytra")) return null;

        int vor = vorlauf(mc, p, "elytraVorlauf");
        double schutz = Vorhersage.schutz(p, false, false);
        double minWand = schutz <= 0 ? Double.MAX_VALUE : Math.max((hp - limit) / schutz, 0.5);
        Flugbahn.Ergebnis e = Vorhersage.elytra(mc, p, minWand, vor);
        String grund = null;
        if (e.art() == Flugbahn.Art.WAND) {
            grund = "elytra|Elytra-Crash (" + herzen(e.wand() * schutz) + ")";
        } else if (e.art() == Flugbahn.Art.LAVA && !p.hasEffect(MobEffects.FIRE_RESISTANCE)) {
            grund = "elytra|Elytra-Flug in Lava";
        } else if (e.art() == Flugbahn.Art.BODEN) {
            double schaden = Vorhersage.fallSchaden(p, e, e.hoehe());
            if (schaden > 0 && hp - schaden <= limit) grund = "elytra|Elytra-Sturz (" + herzen(schaden) + ")";
        }
        // Kurzes Umsehen soll nicht ausloesen: 3 Ticks nacheinander, ausser es wird sehr knapp
        elytraTicks = grund == null ? 0 : elytraTicks + 1;
        return grund != null && (elytraTicks >= 3 || e.ticks() <= 8) ? grund : null;
    }

    private BlockHitResult ray(LocalPlayer p, Vec3 end) {
        return p.level().clip(new ClipContext(p.position(), end,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, p));
    }
}
