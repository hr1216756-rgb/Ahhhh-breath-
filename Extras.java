package com.exterleo.breathe;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;

/**
 * Efek tambahan Breathe: cahaya portal End, pelangi, berkas sinar matahari (di darat dan di dalam air),
 * air terjun, dan kawanan serangga kecil.
 */
public final class Extras {
    private Extras() {}

    private static void beam(ClientLevel level, double x, double y, double z, double halfHeight, float r, float g, float b, float alpha, int life) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double yaw = rnd.nextDouble(0, Math.PI);
        for (int k = 0; k < 2; k++) {
            BreatheParticle.Extra e = new BreatheParticle.Extra();
            e.life = life;
            e.r = r;
            e.g = g;
            e.b = b;
            e.alpha = alpha;
            e.fade = 3;
            Fx.spawn(level, "sky_beam", x, y, z, yaw + k * Math.PI / 2, halfHeight, 0.0, e);
        }
    }

    private static double sunHeight(long t) {
        return Math.sin(2 * Math.PI * ((t % 24000L) / 24000.0));
    }

    // ---------- portal End: cahaya naik dari bidang portal ----------
    private static final List<double[]> endCells = new ArrayList<>();

    static void endCellsClear() {
        endCells.clear();
    }

    static void endCellAdd(int x, int y, int z) {
        if (endCells.size() < 400) endCells.add(new double[] { x, y, z });
    }

    private static void endPortal(ClientLevel level, long t) {
        if (endCells.isEmpty()) return;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        if (t % 2 == 0) {
            for (int i = 0; i < 5; i++) {
                double[] c = endCells.get(r.nextInt(endCells.size()));
                BreatheParticle.Extra e = new BreatheParticle.Extra();
                e.life = r.nextInt(40, 70);
                e.size = (float) r.nextDouble(0.04, 0.09);
                e.r = 0.45f;
                e.g = 1.0f;
                e.b = 0.85f;
                e.alpha = 0.9f;
                e.fade = 3;
                e.gravity = -0.35f;
                e.friction = 0.97f;
                Fx.spawn(level, "sounds_glow_speck", c[0] + r.nextDouble(), c[1] + 0.75, c[2] + r.nextDouble(),
                    r.nextDouble(-0.004, 0.004), 0.012, r.nextDouble(-0.004, 0.004), e);
            }
        }
        if (t % 8 == 0) {
            double[] c = endCells.get(r.nextInt(endCells.size()));
            beam(level, c[0] + 0.5, c[1] + 2.0, c[2] + 0.5, 2.0, 0.45f, 1.0f, 0.9f, 0.28f, 50);
        }
    }

    // ---------- pelangi setelah hujan reda ----------
    private static boolean wasRaining = false;
    private static long bowBorn = -1L;
    private static double bowSide = 1.0;
    private static final int BOW_LIFE = 95 * 20;

    private static void rainbow(ClientLevel level, LocalPlayer p, long t) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        if (wasRaining && !Env.raining && Env.bright && sunHeight(t) > 0.1 && r.nextDouble() < 0.8) {
            bowBorn = t + r.nextInt(100, 401);
            double cs = Math.cos(2 * Math.PI * ((t % 24000L) / 24000.0));
            bowSide = cs >= 0 ? -1.0 : 1.0;
        }
        wasRaining = Env.raining;
        if (bowBorn < 0 || !Env.bright) return;
        double age = (t - bowBorn) / 20.0;
        if (age < 0) return;
        if (t - bowBorn >= BOW_LIFE) {
            bowBorn = -1L;
            return;
        }
        double level01 = Math.max(0.0, Math.min(1.0, Math.min(age / 12.0, (95.0 - age) / 25.0)));
        double rad = Math.toRadians(12.0);
        double dist = 30.0;
        double bx = p.getX() + bowSide * Math.cos(rad) * dist;
        double by = p.getEyeY() - Math.sin(rad) * dist;
        double bz = p.getZ();
        // bidang pelangi menghadap pemain
        double yaw = Math.atan2(p.getX() - bx, p.getZ() - bz);
        BreatheParticle.Extra e = new BreatheParticle.Extra();
        e.life = 3;
        e.alpha = (float) level01;
        e.fade = 4;
        Fx.spawn(level, "sky_rainbow", bx, by, bz, yaw, 22.0, 0.0, e);
    }

    // ---------- berkas sinar matahari ----------
    private static void sunShafts(ClientLevel level, LocalPlayer p, long t) {
        if (t % 4 != 0 || !Env.bright || Env.raining) return;
        double sh = sunHeight(t);
        if (sh < 0.25) return;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 8; i++) {
            int x = (int) Math.floor(p.getX()) + r.nextInt(-12, 13);
            int z = (int) Math.floor(p.getZ()) + r.nextInt(-12, 13);
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            if (Math.abs(top - p.getY()) > 14) continue;
            if (!level.getBlockState(m.set(x, top - 1, z)).is(BlockTags.LEAVES)) continue;
            int gap = 0;
            int y = top - 2;
            while (gap < 14 && level.getBlockState(m.set(x, y, z)).isAir()) {
                gap++;
                y--;
            }
            if (gap < 3) continue;
            beam(level, x + 0.5, top - 1 - gap / 2.0, z + 0.5, gap / 2.0, 1.0f, 0.95f, 0.7f, (float) (0.22 * sh), 70);
            return;
        }
    }

    private static void underwaterBeams(ClientLevel level, LocalPlayer p, long t) {
        if (t % 5 != 0 || !Env.bright) return;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int x = (int) Math.floor(p.getX()) + r.nextInt(-9, 10);
        int z = (int) Math.floor(p.getZ()) + r.nextInt(-9, 10);
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        double depth = top - p.getY();
        if (depth < 1 || depth > 16) return;
        double half = Math.min(6.0, Math.max(2.0, depth * 0.5));
        beam(level, x + 0.5, top - half, z + 0.5, half, 0.7f, 0.92f, 1.0f, (float) (0.2 * Math.max(0.3, sunHeight(t))), 60);
        BreatheParticle.Extra e = new BreatheParticle.Extra();
        e.life = 50;
        e.alpha = 0.5f;
        e.r = 0.8f;
        e.g = 0.95f;
        e.b = 1.0f;
        e.fade = 3;
        Fx.spawn(level, "sounds_water_ray", p.getX() + r.nextDouble(-6, 6), p.getY() + r.nextDouble(-2, 4), p.getZ() + r.nextDouble(-6, 6),
            0.0, 0.004, 0.0, e);
    }

    // ---------- air terjun ----------
    private static final class Fall {
        final int x, y, z;
        final boolean base;
        long seen;

        Fall(int x, int y, int z, boolean base) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.base = base;
        }
    }

    private static final List<Fall> falls = new ArrayList<>();

    private static boolean flowingWater(ClientLevel level, BlockPos.MutableBlockPos m, int x, int y, int z) {
        FluidState f = level.getFluidState(m.set(x, y, z));
        return f.is(FluidTags.WATER) && !f.isSource();
    }

    private static boolean anyWater(ClientLevel level, BlockPos.MutableBlockPos m, int x, int y, int z) {
        return level.getFluidState(m.set(x, y, z)).is(FluidTags.WATER);
    }

    private static void scanFalls(ClientLevel level, LocalPlayer p, long t) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int px = (int) Math.floor(p.getX()), py = (int) Math.floor(p.getY()), pz = (int) Math.floor(p.getZ());
        for (int i = 0; i < 120; i++) {
            int x = px + r.nextInt(-18, 19);
            int y = py + r.nextInt(-10, 11);
            int z = pz + r.nextInt(-18, 19);
            if (!flowingWater(level, m, x, y, z) || !anyWater(level, m, x, y + 1, z)) continue;
            boolean base = !flowingWater(level, m, x, y - 1, z);
            boolean known = false;
            for (Fall f : falls) {
                if (f.x == x && f.y == y && f.z == z) {
                    f.seen = t;
                    known = true;
                    break;
                }
            }
            if (!known && falls.size() < 160) {
                Fall f = new Fall(x, y, z, base);
                f.seen = t;
                falls.add(f);
            }
        }
        Iterator<Fall> it = falls.iterator();
        while (it.hasNext()) {
            Fall f = it.next();
            if (t - f.seen > 400L) it.remove();
        }
    }

    private static void waterfalls(ClientLevel level, LocalPlayer p, long t) {
        if (t % 10 == 0) scanFalls(level, p, t);
        if (falls.isEmpty()) return;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int budget = 10;
        for (int tries = 0; tries < 24 && budget > 0; tries++) {
            Fall f = falls.get(r.nextInt(falls.size()));
            double dx = f.x + 0.5 - p.getX(), dz = f.z + 0.5 - p.getZ();
            if (dx * dx + dz * dz > 30.0 * 30.0) continue;
            budget--;
            if (f.base) {
                for (int i = 0; i < 3; i++) {
                    BreatheParticle.Extra e = new BreatheParticle.Extra();
                    e.life = r.nextInt(12, 22);
                    e.size = (float) r.nextDouble(0.03, 0.06);
                    e.gravity = 0.7f;
                    Fx.spawn(level, "water_fall_spray", f.x + r.nextDouble(), f.y + 0.1, f.z + r.nextDouble(),
                        r.nextDouble(-0.06, 0.06), r.nextDouble(0.08, 0.2), r.nextDouble(-0.06, 0.06), e);
                }
                if (r.nextInt(2) == 0) {
                    BreatheParticle.Extra e = new BreatheParticle.Extra();
                    e.life = r.nextInt(14, 22);
                    e.size = (float) r.nextDouble(0.3, 0.55);
                    e.alpha = 0.55f;
                    e.fade = 3;
                    e.friction = 0.95f;
                    e.gravity = 0.0f;
                    Fx.spawn(level, "water_fall_foam", f.x + r.nextDouble(), f.y + 0.15, f.z + r.nextDouble(),
                        r.nextDouble(-0.015, 0.015), 0.01, r.nextDouble(-0.015, 0.015), e);
                }
                if (r.nextInt(3) == 0) {
                    BreatheParticle.Extra e = new BreatheParticle.Extra();
                    e.life = r.nextInt(30, 50);
                    e.size = (float) r.nextDouble(0.25, 0.45);
                    e.alpha = 0.35f;
                    e.fade = 3;
                    e.gravity = -0.05f;
                    e.friction = 0.97f;
                    Fx.spawn(level, "water_mist", f.x + r.nextDouble(), f.y + 0.3, f.z + r.nextDouble(),
                        r.nextDouble(-0.01, 0.01), 0.025, r.nextDouble(-0.01, 0.01), e);
                }
            } else if (r.nextInt(2) == 0) {
                BreatheParticle.Extra e = new BreatheParticle.Extra();
                e.life = r.nextInt(8, 14);
                e.size = (float) r.nextDouble(0.04, 0.09);
                e.alpha = 0.8f;
                e.gravity = 0.8f;
                Fx.spawn(level, "water_fall_curtain", f.x + r.nextDouble(), f.y + r.nextDouble(), f.z + r.nextDouble(),
                    0.0, -0.1, 0.0, e);
            }
        }
    }

    // ---------- serangga kecil ----------
    private static void gnats(ClientLevel level, LocalPlayer p) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        if (!(Env.forest || Env.swamp || Env.jungle || Env.river) || r.nextInt(40) != 0) return;
        int x = (int) Math.floor(p.getX()) + r.nextInt(-10, 11);
        int z = (int) Math.floor(p.getZ()) + r.nextInt(-10, 11);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        if (Math.abs(y - p.getY()) > 6) return;
        for (int i = 0; i < 6; i++) {
            BreatheParticle.Extra e = new BreatheParticle.Extra();
            e.life = r.nextInt(80, 140);
            e.size = 0.035f;
            e.wander = true;
            e.gravity = 0.0f;
            e.friction = 0.9f;
            e.alpha = 0.9f;
            Fx.spawn(level, "sounds_gnats", x + 0.5 + r.nextDouble(-0.6, 0.6), y + 1.2 + r.nextDouble(0, 1.0), z + 0.5 + r.nextDouble(-0.6, 0.6),
                0.0, 0.0, 0.0, e);
        }
    }

    // ---------- pintu masuk ----------
    /** Dipanggil tiap tick ketika pemain TIDAK di bawah air. */
    public static void tick(ClientLevel level, LocalPlayer p, long t) {
        endPortal(level, t);
        rainbow(level, p, t);
        sunShafts(level, p, t);
        waterfalls(level, p, t);
        if (Env.outdoors && Env.bright && !Env.raining) gnats(level, p);
    }

    /** Dipanggil tiap tick ketika pemain di bawah air. */
    public static void tickUnderwater(ClientLevel level, LocalPlayer p, long t) {
        underwaterBeams(level, p, t);
    }

    /** Dipakai Fx.portalScan untuk menandai blok portal End. */
    static boolean isEndPortal(net.minecraft.world.level.block.state.BlockState s) {
        return s.is(Blocks.END_PORTAL);
    }
}
