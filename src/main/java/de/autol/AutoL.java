package de.autol;

import java.io.*;
import java.nio.file.*;
import java.util.Properties;
import java.util.HashSet;
import java.util.Set;
import org.lwjgl.glfw.GLFW;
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
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.Difficulty;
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
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (pending == 0) return;
            String text = message.getString().toLowerCase(java.util.Locale.ROOT);
            if (text.startsWith("autol")) return;
            for (String f : FEHLER)
                if (text.contains(f)) { failed = true; pending = 1; return; }
        });
    }

    static final String[][] TRIGGER = {
        {"leben", "Wenig Leben"}, {"naechster", "Naechster Treffer"}, {"lava", "Lava/Feuer"},
        {"void", "Void"}, {"fall", "Fallschaden"}, {"elytra", "Elytra-Crash"},
        {"creeper", "Creeper"}, {"tnt", "TNT/Lore"}, {"kristall", "Endkristall"},
        {"warden", "Warden"}, {"feuerball", "Feuerball"}, {"block", "Amboss/Tropfstein"},
        {"falle", "Bett/Anker"}};
    static final String[][] PVP = {
        {"pvpNahkampf", "Nahkampf"}, {"pvpMace", "Mace"}, {"pvpSpeer", "Speer"},
        {"pvpPfeil", "Pfeile"}, {"pvpDreizack", "Dreizack"}, {"pvpTrank", "Traenke"},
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
        for (String[] t : TRIGGER) cfg.setProperty(t[0], "true");
        for (String[] t : PVP) cfg.setProperty(t[0], "false");
        Path file = FabricLoader.getInstance().getConfigDir().resolve("autol.properties");
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file)) { cfg.load(r); }
            catch (IOException e) { e.printStackTrace(); }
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
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) { lastHp = -1; lastHit = 0; lastCause = null; pvp = null; pending = 0; failed = false; lastPos = null; return; }

        float hp = p.getHealth() + p.getAbsorptionAmount();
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
            send(p, keyNow ? "panikEinzel" : "panikMehr");
            p.displayClientMessage(Component.literal("AutoL ausgeloest: Panik"), false);
        }
        panicHeld = panic;

        if (!on("aktiv") || p.isCreative() || p.isSpectator() || !p.isAlive()) return;

        String grund = danger(mc, p, hp);
        if (grund == null) { lastCause = null; return; }
        String cause = grund.split("\\|", 2)[0];
        // Ohne Zeitpause: erneut nur bei neuer Ursache oder neuem Schaden
        boolean neu = !cause.equals(lastCause) || hp < sentHp;
        sentHp = hp;
        if (neu) {
            lastCause = cause;
            String[] teile = grund.split("\\|", 2); // Ursache|Anzeigetext
            send(p, teile[0]);
            p.displayClientMessage(Component.literal("AutoL ausgeloest: " + teile[1]), false);
        }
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
        boolean feuer = p.isInLava() || p.isOnFire();
        if (p.isInLava()) limit = num("lavaHerzen", 5) * 2;
        else if (p.isOnFire()) limit = num("feuerHerzen", 3) * 2;
        if (hp > Math.max(limit, num("herzen", 4) * 2)) pvp = null;

        if (pvp == null || on(pvp)) {
            if (hp <= limit && on(feuer ? "lava" : "leben")) return (pvp != null ? pvp : feuer ? "lava" : "leben") + "|wenig Leben";
            if (on("naechster") && lastHit > 0 && hp <= lastHit + 1) return (pvp != null ? pvp : "naechster") + "|naechster Treffer waere toedlich";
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
        boolean nether = mc.level.dimension() == Level.NETHER;
        boolean end = mc.level.dimension() == Level.END;
        if (net.minecraft.core.BlockPos.betweenClosedStream(p.getBoundingBox().inflate(5)).anyMatch(pos -> {
            if (!on("falle")) return false;
            var state = mc.level.getBlockState(pos);
            return ((nether || end) && state.is(BlockTags.BEDS))
                    || (!nether && state.is(Blocks.RESPAWN_ANCHOR)
                        && state.getValue(net.minecraft.world.level.block.RespawnAnchorBlock.CHARGE) > 0);
        })) return "falle|Explosionsfalle";

        if (p.isFallFlying() && on("elytra")) {
            double speed = v.horizontalDistance();
            BlockHitResult hit = ray(p, p.position().add(v.scale(20)));
            double damage = Math.max(speed * 10 - 3, 0);
            if (hit.getType() != HitResult.Type.MISS && hp - damage <= limit) return "elytra|Elytra-Crash";
        } else if (on("fall") && !p.isFallFlying() && v.y < -0.6 && !p.isInWater()) {
            BlockHitResult hit = ray(p, p.position().add(v.x * 10, v.y * 20 - 4, v.z * 10));
            if (hit.getType() != HitResult.Type.MISS
                    && !mc.level.getFluidState(hit.getBlockPos()).is(FluidTags.WATER)) {
                double damage = p.fallDistance + (p.getY() - hit.getLocation().y) - 3;
                if (mc.level.getBlockState(hit.getBlockPos()).is(Blocks.POINTED_DRIPSTONE)) damage *= 2;
                if (hp - damage <= limit) return "fall|Fallschaden";
            }
        }

        // Gefahren, die auch bei vollem Leben toeten koennen
        for (Entity e : mc.level.getEntities(p, p.getBoundingBox().inflate(20))) {
            double d = e.distanceTo(p);
            EntityType<?> t = e.getType();
            if (on("creeper") && e instanceof Creeper c && c.getSwellDir() > 0 && creeperDamage(mc, p, c) >= hp - 2) return "creeper|Creeper";
            if (on("tnt") && (t == EntityType.TNT || t == EntityType.TNT_MINECART) && d < 9) return "tnt|TNT";
            if (on("kristall") && t == EntityType.END_CRYSTAL && d < 8) return "kristall|Endkristall";
            if (on("warden") && t == EntityType.WARDEN && d < 20) return "warden|Warden";
            if (on("feuerball") && (t == EntityType.FIREBALL || t == EntityType.WITHER_SKULL) && d < 16) return "feuerball|Feuerball";
            if (on("block") && e instanceof FallingBlockEntity fb && e.getY() > p.getY()
                    && Math.hypot(e.getX() - p.getX(), e.getZ() - p.getZ()) < 1.5
                    && (fb.getBlockState().is(BlockTags.ANVIL) || fb.getBlockState().is(Blocks.POINTED_DRIPSTONE)))
                return "block|fallender Block";
        }

        return null;
    }

    // Schaetzt den Creeper-Schaden (ohne Explosionsschutz, also eher zu hoch)
    private double creeperDamage(Minecraft mc, LocalPlayer p, Creeper c) {
        Difficulty diff = mc.level.getDifficulty();
        if (diff == Difficulty.PEACEFUL) return 0;
        double power = c.isPowered() ? 6 : 3;
        double dist = Math.max(c.distanceTo(p) - 1, 0); // 1 Block Reserve
        double impact = Math.max(1 - dist / (power * 2), 0);
        if (impact == 0) return 0;
        double dmg = (impact * impact + impact) / 2 * 7 * power * 2 + 1;
        if (diff == Difficulty.EASY) dmg = Math.min(dmg / 2 + 1, dmg);
        if (diff == Difficulty.HARD) dmg *= 1.5;
        double armor = p.getArmorValue();
        double tough = p.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        double def = Math.min(20, Math.max(armor / 5, armor - 4 * dmg / (tough + 8)));
        return dmg * (1 - def / 25);
    }

    private BlockHitResult ray(LocalPlayer p, Vec3 end) {
        return p.level().clip(new ClipContext(p.position(), end,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, p));
    }
}
