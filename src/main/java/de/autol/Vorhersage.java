package de.autol;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Verbindet Physik und Flugbahn mit der echten Welt und der Ausruestung des Spielers. */
final class Vorhersage {
    private Vorhersage() {}

    private static final EquipmentSlot[] RUESTUNG =
            {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    static Flugbahn.Ergebnis fall(Minecraft mc, LocalPlayer p, int ticks) {
        var o = mc.options;
        boolean lenkt = o.keyUp.isDown() || o.keyDown.isDown() || o.keyLeft.isDown() || o.keyRight.isDown();
        return bahn(p).fallen(p.getGravity(), lenkt, ticks);
    }

    static Flugbahn.Ergebnis elytra(Minecraft mc, LocalPlayer p, double minWand, int ticks) {
        double g = p.getGravity();
        if (p.hasEffect(MobEffects.SLOW_FALLING) && p.getDeltaMovement().y <= 0) g = Math.min(g, 0.01);
        boolean rakete = !mc.level.getEntities(p, p.getBoundingBox().inflate(3),
                e -> e.getType() == EntityType.FIREWORK_ROCKET).isEmpty();
        return bahn(p).gleiten(g, p.getXRot(), p.getYRot(), rakete, minWand, ticks);
    }

    private static Flugbahn bahn(LocalPlayer p) {
        Vec3 v = p.getDeltaMovement();
        return new Flugbahn(welt(p), p.getBbWidth() / 2, p.getBbHeight(),
                p.getX(), p.getY(), p.getZ(), v.x, v.y, v.z, p.fallDistance);
    }

    private static Flugbahn.Welt welt(LocalPlayer p) {
        Level level = p.level();
        return new Flugbahn.Welt() {
            @Override public boolean blockiert(double x0, double y0, double z0, double x1, double y1, double z1) {
                return level.getBlockCollisions(p, new AABB(x0, y0, z0, x1, y1, z1)).iterator().hasNext();
            }
            @Override public int stoff(double x0, double y0, double z0, double x1, double y1, double z1) {
                boolean weich = false;
                for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(x0, y0, z0), BlockPos.containing(x1, y1, z1))) {
                    BlockState s = level.getBlockState(pos);
                    if (s.isAir()) continue;
                    if (s.getFluidState().is(FluidTags.LAVA)) return Flugbahn.LAVA;
                    if (s.getFluidState().is(FluidTags.WATER) || s.is(Blocks.COBWEB) || s.is(Blocks.POWDER_SNOW)
                            || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(BlockTags.CLIMBABLE)) weich = true;
                }
                return weich ? Flugbahn.WEICH : Flugbahn.NICHTS;
            }
        };
    }

    /** Fallschaden nach Untergrund, Federfall, Schutz und Resistenz. e == null: harter Boden angenommen. */
    static double fallSchaden(LocalPlayer p, Flugbahn.Ergebnis e, double hoehe) {
        if (p.hasEffect(MobEffects.SLOW_FALLING) || p.getAbilities().mayfly) return 0;
        double faktor = p.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER);
        BlockState boden = e == null ? null : boden(p, e);
        if (boden != null) {
            if (boden.is(Blocks.POINTED_DRIPSTONE)) { hoehe += 2.5; faktor *= 2; }
            else faktor *= bodenFaktor(boden);
        }
        return Physik.fallSchaden(hoehe, p.getAttributeValue(Attributes.SAFE_FALL_DISTANCE), faktor) * schutz(p, true, false);
    }

    /** true, wenn der Untergrund den Sturz ganz abfaengt (Schleim, Pulverschnee). */
    static boolean weicherBoden(LocalPlayer p, Flugbahn.Ergebnis e) {
        BlockState boden = boden(p, e);
        return boden != null && bodenFaktor(boden) == 0;
    }

    private static double bodenFaktor(BlockState s) {
        if (s.is(Blocks.SLIME_BLOCK) || s.is(Blocks.POWDER_SNOW)) return 0;
        if (s.is(Blocks.HAY_BLOCK) || s.is(Blocks.HONEY_BLOCK)) return 0.2;
        if (s.getBlock() instanceof BedBlock) return 0.5;
        return 1;
    }

    // Der feste Block unter der Hitbox, der der Mitte am naechsten liegt
    private static BlockState boden(LocalPlayer p, Flugbahn.Ergebnis e) {
        double r = p.getBbWidth() / 2 - 0.01, best = Double.MAX_VALUE;
        BlockState gefunden = null;
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(e.x() - r, e.y() - 0.2, e.z() - r),
                BlockPos.containing(e.x() + r, e.y() - 0.2, e.z() + r))) {
            BlockState s = p.level().getBlockState(pos);
            if (s.getCollisionShape(p.level(), pos).isEmpty() && !s.is(Blocks.POWDER_SNOW)) continue;
            double d = Math.hypot(pos.getX() + 0.5 - e.x(), pos.getZ() + 0.5 - e.z());
            if (d < best) { best = d; gefunden = s; }
        }
        return gefunden;
    }

    /** Explosionsschaden nach Schwierigkeit, Ruestung, Verzauberungen und Resistenz. */
    static double explosion(LocalPlayer p, double abstand, double staerke) {
        double dmg = Physik.explosion(Math.max(abstand - 1, 0), staerke); // 1 Block Reserve
        dmg = Physik.schwierigkeit(dmg, p.level().getDifficulty().getId());
        dmg = Physik.ruestung(dmg, p.getArmorValue(), p.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
        return dmg * schutz(p, false, true);
    }

    /** Anteil des Schadens, der nach Schutz-Verzauberungen und Resistenz uebrig bleibt. */
    static double schutz(LocalPlayer p, boolean fall, boolean explosion) {
        int punkte = 0;
        for (EquipmentSlot slot : RUESTUNG)
            for (var eintrag : p.getItemBySlot(slot).getEnchantments().entrySet()) {
                Holder<Enchantment> art = eintrag.getKey();
                int stufe = eintrag.getIntValue();
                if (art.is(Enchantments.PROTECTION)) punkte += stufe;
                else if (fall && art.is(Enchantments.FEATHER_FALLING)) punkte += stufe * 3;
                else if (explosion && art.is(Enchantments.BLAST_PROTECTION)) punkte += stufe * 2;
            }
        var resistenz = p.getEffect(MobEffects.RESISTANCE);
        return Physik.schutzFaktor(punkte, resistenz == null ? 0 : resistenz.getAmplifier() + 1);
    }
}
