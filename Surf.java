package com.exterleo.breathe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;

/**
 * Ombak pantai (meniru waves/waves.js + waves/surf.js Bedrock).
 *
 * Alur: pindai sel pantai -> tiap 5,5-8,5 detik luncurkan satu set gelombang (garis titik, jarak 0,8 blok)
 * dari laut ke arah pantai -> gelombang membesar (SWELL) -> pecah (BREAK, bibir + semburan) -> naik ke pasir
 * (BORE, buih + karpet + pasir basah) -> surut (BACK) -> hilang (DEAD).
 * Semua tampilan dibuat dari butir kecil (waves_swell_seg, waves_lip, waves_foam_seg, waves_carpet, ...).
 */
public final class Surf {
    private Surf() {}

    private static final int REACH = 40;
    private static final int DRAW_RANGE = 34;
    private static final double DT = 0.05;
    private static final double SPACING = 0.8;
    private static final double APPEAR = 1.1;
    private static final int MAX_WAVES = 6;

    private static final int SWELL = 0, BREAK = 1, BORE = 2, BACK = 3, DEAD = 4;
    private static final int[][] DIRS = { {1, 0}, {-1, 0}, {0, 1}, {0, -1} };

    private static final class Cell {
        final int x, y, z;
        final double nx, nz;
        long seen;

        Cell(int x, int y, int z, double nx, double nz) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.nx = nx;
            this.nz = nz;
        }
    }

    private static final class Pt {
        double x, z, along, land, h, level, u, back, run;
        int phase = SWELL;
        int age, inPhase;
        boolean justBroke, hitWall;
    }

    private static final class Wave {
        final List<Pt> pts = new ArrayList<>();
        final Set<Long> wet = new HashSet<>();
        double nx, nz, speed, amp, maxRun;
        int y;
        long startAt;
        boolean big;
    }

    private static final Map<Long, Cell> cells = new HashMap<>();
    private static final List<Wave> waves = new ArrayList<>();
    private static long nextSet = 0L;
    private static long lastCrash = -100L;
    private static int setCount = 0;

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private static double clamp(double v, double a, double b) {
        return Math.max(a, Math.min(b, v));
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static boolean water(ClientLevel level, BlockPos.MutableBlockPos m, int x, int y, int z) {
        m.set(x, y, z);
        return level.getFluidState(m).is(FluidTags.WATER);
    }

    // ---------- pemindaian garis pantai ----------
    private static void scanShore(ClientLevel level, LocalPlayer p, long t) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int px = (int) Math.floor(p.getX()), pz = (int) Math.floor(p.getZ());
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos nb = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 40; i++) {
            int x = px + r.nextInt(-REACH, REACH + 1);
            int z = pz + r.nextInt(-REACH, REACH + 1);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
            m.set(x, y, z);
            FluidState f = level.getFluidState(m);
            if (!f.is(FluidTags.WATER) || !f.isSource()) continue;
            double nx = 0, nz = 0;
            int n = 0;
            for (int[] d : DIRS) {
                nb.set(x + d[0], y, z + d[1]);
                if (Fx.isLand(level, nb)) {
                    nx += d[0];
                    nz += d[1];
                    n++;
                }
            }
            double len = Math.hypot(nx, nz);
            if (n == 0 || len < 0.01) continue;
            Cell c = new Cell(x, y, z, nx / len, nz / len);
            c.seen = t;
            cells.put(key(x, z), c);
        }
        Iterator<Cell> it = cells.values().iterator();
        while (it.hasNext()) {
            Cell c = it.next();
            if (t - c.seen > 600L || Math.abs(c.x - px) > REACH + 10 || Math.abs(c.z - pz) > REACH + 10) it.remove();
        }
    }

    // ---------- peluncuran gelombang ----------
    private static void launch(ClientLevel level, LocalPlayer p, long t) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        List<Cell> near = new ArrayList<>();
        for (Cell c : cells.values()) {
            double dx = c.x + 0.5 - p.getX(), dz = c.z + 0.5 - p.getZ();
            if (dx * dx + dz * dz < 28.0 * 28.0) near.add(c);
        }
        if (near.isEmpty() || waves.size() >= MAX_WAVES) return;
        Cell c = near.get(r.nextInt(near.size()));
        double tx = -c.nz, tz = c.nx;
        double smin = 0, smax = 0;
        for (Cell o : near) {
            if (o.nx * c.nx + o.nz * c.nz < 0.75) continue;
            double ox = o.x - c.x, oz = o.z - c.z;
            if (ox * ox + oz * oz > 100.0) continue;
            double s = ox * tx + oz * tz;
            smin = Math.min(smin, s);
            smax = Math.max(smax, s);
        }
        smin -= 2;
        smax += 2;
        if (smax - smin > 16) {
            double mid = (smin + smax) / 2;
            smin = mid - 8;
            smax = mid + 8;
        }
        boolean sea = Env.ocean || Env.beach;
        boolean big = sea && (++setCount % 4 == 0);
        double storm = Env.thundering ? 1.0 : (Env.raining ? 0.5 : 0.0);
        double amp = (sea ? (big ? 0.5 : 0.3) : 0.12) * (1 + 0.6 * storm);
        double dist = (sea ? (big ? 9 : 7) : 5) + 2 * storm;
        int count = storm >= 0.5 ? 3 : 2;
        for (int k = 0; k < count; k++) {
            Wave w = build(level, c, tx, tz, smin, smax, dist, amp * (k == 0 ? 1.0 : (k == 1 ? 0.8 : 0.65)));
            if (w == null) continue;
            w.big = big && k == 0;
            w.startAt = t + 1 + (long) k * r.nextInt(40, 61);
            waves.add(w);
        }
    }

    private static Wave build(ClientLevel level, Cell c, double tx, double tz, double smin, double smax, double dist, double amp) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        Wave w = new Wave();
        w.nx = c.nx;
        w.nz = c.nz;
        w.y = c.y;
        w.amp = amp;
        w.speed = 2.6 + amp * 3.0;
        w.maxRun = 1.2 + amp * 5.0;
        for (double s = smin; s <= smax; s += SPACING) {
            double sx = c.x + 0.5 + tx * s - c.nx * dist;
            double sz = c.z + 0.5 + tz * s - c.nz * dist;
            if (!water(level, m, (int) Math.floor(sx), c.y, (int) Math.floor(sz))) continue;
            double d = 0;
            boolean hit = false;
            while (d < dist + 3) {
                d += 0.5;
                if (!water(level, m, (int) Math.floor(sx + c.nx * d), c.y, (int) Math.floor(sz + c.nz * d))) {
                    hit = true;
                    break;
                }
            }
            if (!hit) continue;
            Pt pt = new Pt();
            pt.x = sx;
            pt.z = sz;
            pt.land = d;
            w.pts.add(pt);
        }
        return w.pts.size() >= 3 ? w : null;
    }

    // ---------- simulasi ----------
    /** Tinggi permukaan tanah (bidang atas) di kolom x,z, relatif terhadap permukaan air gelombang. */
    private static double groundLevel(ClientLevel level, Wave w, int cx, int cz) {
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, cx, cz);
        return top - (w.y + 0.9);
    }

    private static void markWet(ClientLevel level, Wave w, int cx, int cz) {
        long k = key(cx, cz);
        if (!w.wet.add(k)) return;
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, cx, cz);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(cx, top - 1, cz);
        BlockState g = level.getBlockState(m);
        if (!g.is(BlockTags.SAND)) return;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        BreatheParticle.Extra e = new BreatheParticle.Extra();
        e.life = r.nextInt(70, 100);
        e.size = 0.5f;
        e.r = 0.27f;
        e.g = 0.21f;
        e.b = 0.14f;
        e.alpha = 0.5f;
        e.fade = 5;
        Fx.spawn(level, "waves_wet", cx + 0.5, top + 0.012, cz + 0.5, 0.0, 0.0, 0.0, e);
    }

    private static void step(ClientLevel level, Wave w, long t) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (Pt p : w.pts) {
            if (p.phase == DEAD) continue;
            p.age++;
            p.inPhase++;
            double app = Math.min(1.0, p.age * DT / APPEAR);
            switch (p.phase) {
                case SWELL: {
                    double v = w.speed;
                    p.x += w.nx * v * DT;
                    p.z += w.nz * v * DT;
                    p.along += v * DT;
                    double rem = p.land - p.along;
                    p.h = w.amp * app * (1 + 0.35 * clamp(1 - rem / 4.0, 0, 1));
                    if (rem <= 0.7) {
                        p.phase = BREAK;
                        p.inPhase = 0;
                        p.justBroke = true;
                        p.u = w.speed;
                    }
                    break;
                }
                case BREAK: {
                    p.x += w.nx * w.speed * 0.85 * DT;
                    p.z += w.nz * w.speed * 0.85 * DT;
                    p.h = w.amp * 1.1;
                    if (p.inPhase >= 5) {
                        p.phase = BORE;
                        p.inPhase = 0;
                        p.u = w.speed * 0.7;
                    }
                    break;
                }
                case BORE: {
                    p.u -= 1.6 * DT + 0.9 * DT;
                    if (p.u <= 0.1 || p.run > w.maxRun) {
                        p.phase = BACK;
                        p.inPhase = 0;
                        p.back = 0;
                        break;
                    }
                    double nxp = p.x + w.nx * p.u * DT;
                    double nzp = p.z + w.nz * p.u * DT;
                    int cx = (int) Math.floor(nxp), cz = (int) Math.floor(nzp);
                    double lvl = groundLevel(level, w, cx, cz);
                    if (lvl > 1.15) {
                        p.hitWall = true;
                        p.phase = DEAD;
                        break;
                    }
                    p.x = nxp;
                    p.z = nzp;
                    p.run += p.u * DT;
                    p.level = Math.max(0.0, lvl);
                    p.h = Math.max(0.03, w.amp * 0.6 * (1 - p.run / (w.maxRun + 0.5)));
                    markWet(level, w, cx, cz);
                    break;
                }
                case BACK: {
                    p.back = Math.min(3.2, p.back + 2.4 * DT);
                    double nxp = p.x - w.nx * p.back * DT;
                    double nzp = p.z - w.nz * p.back * DT;
                    int cx = (int) Math.floor(nxp), cz = (int) Math.floor(nzp);
                    p.x = nxp;
                    p.z = nzp;
                    p.h *= 0.95;
                    if (water(level, m, cx, w.y, cz) || p.inPhase > 30) {
                        p.phase = DEAD;
                        break;
                    }
                    p.level = Math.max(0.0, groundLevel(level, w, cx, cz));
                    markWet(level, w, cx, cz);
                    break;
                }
                default:
                    break;
            }
        }
    }

    // ---------- gambar ----------
    private static int amount(double rate, ThreadLocalRandom r) {
        int whole = (int) Math.floor(rate);
        return whole + (r.nextDouble() < rate - whole ? 1 : 0);
    }

    private static void spray(ClientLevel level, String name, double x, double y, double z, double nx, double nz,
                              double width, int count, double power, double vMin, double vMax, float grav, int lifeMin, int lifeMax) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double tx = -nz, tz = nx;
        double pw = 0.55 + 0.45 * clamp(power, 0.4, 2.2);
        for (int i = 0; i < count; i++) {
            double off = (r.nextDouble() - 0.5) * width;
            double dx = -nx * r.nextDouble(0.1, 0.55) + r.nextDouble(-0.3, 0.3);
            double dz = -nz * r.nextDouble(0.1, 0.55) + r.nextDouble(-0.3, 0.3);
            double len = Math.sqrt(dx * dx + 1.0 + dz * dz);
            double sp = r.nextDouble(vMin, vMax) * pw / 20.0;
            BreatheParticle.Extra e = new BreatheParticle.Extra();
            e.life = r.nextInt(lifeMin, lifeMax + 1);
            e.gravity = grav;
            Fx.spawn(level, name, x + tx * off, y, z + tz * off, dx / len * sp, sp / len, dz / len * sp, e);
        }
    }

    private static void draw(ClientLevel level, LocalPlayer p, Wave w, long t) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double surface = w.y + 0.9;
        double tx = -w.nz, tz = w.nx;
        double vx = w.nx * w.speed * DT, vz = w.nz * w.speed * DT;
        boolean carpetTick = t % 4 == 0;
        for (Pt pt : w.pts) {
            if (pt.phase == DEAD) {
                if (pt.hitWall) {
                    pt.hitWall = false;
                    double power = clamp(Math.max(0.1, pt.h) * 2.0, 0.4, 2.2);
                    double y = surface + pt.level + 0.15;
                    spray(level, "waves_splash", pt.x, y, pt.z, w.nx, w.nz, 0.8, (int) clamp(8 + power * 14, 8, 30), power, 3.6, 6.4, 0.69f, 16, 26);
                    spray(level, "waves_wall_plume", pt.x, y, pt.z, w.nx, w.nz, 0.8, (int) clamp(4 + power * 7, 4, 14), power, 4.5, 7.5, 0.44f, 20, 34);
                    crashSound(level, p, pt.x, y, pt.z, true, t);
                }
                continue;
            }
            double dx = pt.x - p.getX(), dz = pt.z - p.getZ();
            if (dx * dx + dz * dz > DRAW_RANGE * DRAW_RANGE) continue;
            double h = pt.h;
            double steep = clamp(h / 0.6, 0, 1);
            double fade = clamp(pt.age * DT / APPEAR, 0.0, 1.0);

            if (pt.phase <= BREAK) {
                int n = amount(SPACING * (6 + 16 * h) * (0.15 + 0.85 * fade), r);
                for (int i = 0; i < n; i++) {
                    double r1 = r.nextDouble(), r2 = r.nextDouble(), r3 = r.nextDouble(), r4 = r.nextDouble();
                    boolean crest = r3 < 0.22;
                    double back, height;
                    if (crest) {
                        back = (0.1 + h * 0.8 * (1 - steep * 0.8)) * r4;
                        height = h * Math.pow(1 - r4, 0.6 + steep);
                    } else {
                        back = -Math.pow(r2, 1.3) * (0.5 + h * 2.6);
                        height = h * Math.pow(1 - r2, 1.6);
                    }
                    double white;
                    if (!crest && r2 < 0.16) white = clamp(0.6 + steep * 0.4, 0, 1);
                    else if (crest && r2 > 0.9) white = 0.92;
                    else if (crest) white = steep * steep * 0.6 * (1 - r4);
                    else white = 0;
                    double cr = crest ? lerp(0.2, 0.42, 1 - r4) : lerp(0.07, 0.16, 1 - r2);
                    double cg = crest ? lerp(0.62, 0.84, 1 - r4) : lerp(0.3, 0.5, 1 - r2);
                    double cb = crest ? lerp(0.7, 0.88, 1 - r4) : lerp(0.44, 0.64, 1 - r2);
                    BreatheParticle.Extra e = new BreatheParticle.Extra();
                    e.life = 9;
                    e.size = (float) ((0.065 + r4 * 0.045) * 1.35);
                    e.r = (float) lerp(cr, 0.97, white);
                    e.g = (float) lerp(cg, 0.97, white);
                    e.b = (float) lerp(cb, 0.97, white);
                    e.alpha = (float) (0.85 * (1 - r2 * 0.6) * fade);
                    e.fade = 3;
                    e.friction = 1.0f;
                    e.gravity = 0.0f;
                    double along = (r1 - 0.5) * SPACING;
                    Fx.spawn(level, "waves_swell_seg", pt.x + tx * along + w.nx * back, surface + pt.level + height + 0.02,
                        pt.z + tz * along + w.nz * back, vx, 0.0, vz, e);
                }
                if (pt.phase == BREAK) {
                    int ln = amount(SPACING * 6, r);
                    for (int i = 0; i < ln; i++) {
                        double r2 = r.nextDouble();
                        double along = (r.nextDouble() - 0.5) * SPACING;
                        BreatheParticle.Extra e = new BreatheParticle.Extra();
                        e.life = r.nextInt(8, 14);
                        e.size = (float) ((0.03 + r.nextDouble() * 0.035) * 1.5);
                        e.gravity = 0.5f;
                        e.friction = 1.0f;
                        double fwd = (pt.u + 0.6 + r2 * 1.5) / 20.0;
                        double up = (0.6 + r.nextDouble() * 1.5 + h * 1.2) / 20.0;
                        Fx.spawn(level, "waves_lip", pt.x + tx * along, surface + pt.level + h, pt.z + tz * along,
                            w.nx * fwd, up, w.nz * fwd, e);
                    }
                }
                if (pt.justBroke) {
                    pt.justBroke = false;
                    double power = clamp(Math.max(0.08, h) * Math.max(1, pt.u) / 0.9, 0.3, 2.2);
                    double y = surface + pt.level + 0.15;
                    if (r.nextInt(2) == 0) {
                        spray(level, "waves_burst", pt.x, y, pt.z, w.nx, w.nz, 1.2, (int) clamp(6 + power * 12, 6, 24), power, 2.5, 4.5, 0.56f, 10, 18);
                        spray(level, "waves_bloom", pt.x, surface + pt.level + 0.03, pt.z, w.nx, w.nz, 1.2, (int) clamp(10 + power * 16, 10, 30), power, 0.5, 2.0, 0.0f, 16, 30);
                        spray(level, "waves_mist", pt.x, y + 0.2, pt.z, w.nx, w.nz, 1.0, (int) clamp(2 + power * 4, 2, 8), power, 0.4, 1.2, 0.03f, 16, 26);
                    }
                    if (t - lastCrash > 10) crashSound(level, p, pt.x, y, pt.z, false, t);
                }
            } else {
                boolean bore = pt.phase == BORE;
                double fading = pt.phase == BACK ? clamp(1 - pt.inPhase * DT / 0.45, 0.2, 1) : 1;
                int n = amount(SPACING * (bore ? 13 : 7) * fading * 0.5, r);
                double mx = bore ? w.nx * pt.u * DT : -w.nx * pt.back * DT;
                double mz = bore ? w.nz * pt.u * DT : -w.nz * pt.back * DT;
                for (int i = 0; i < n; i++) {
                    double r1 = r.nextDouble(), r2 = r.nextDouble(), r3 = r.nextDouble(), r4 = r.nextDouble();
                    double back = -r2 * r2 * (0.2 + h * 2.2) + 0.05 * Math.sin(r1 * 900 + r4 * 200);
                    double height = h * (1 - r2) * (0.5 + 0.5 * r3) + 0.03;
                    BreatheParticle.Extra e = new BreatheParticle.Extra();
                    e.life = 10;
                    e.size = (float) ((0.045 + r4 * 0.05) * 1.4);
                    e.r = 1.0f;
                    e.g = (float) lerp(1, 0.95, r2);
                    e.b = (float) lerp(1, 0.97, r2);
                    e.alpha = 0.95f;
                    e.fade = 3;
                    e.friction = 1.0f;
                    e.gravity = 0.0f;
                    double along = (r1 - 0.5) * SPACING;
                    Fx.spawn(level, "waves_foam_seg", pt.x + tx * along + w.nx * back, surface + pt.level + height,
                        pt.z + tz * along + w.nz * back, mx, 0.0, mz, e);
                }
                if (carpetTick) {
                    int cn = amount(SPACING * (bore ? 6 : 3), r);
                    for (int i = 0; i < cn; i++) {
                        double r2 = r.nextDouble();
                        double along = (r.nextDouble() - 0.5) * SPACING;
                        BreatheParticle.Extra e = new BreatheParticle.Extra();
                        e.life = r.nextInt(24, 60);
                        e.size = (float) ((0.05 + r.nextDouble() * 0.045) * 1.6);
                        e.alpha = 0.9f;
                        e.fade = 3;
                        Fx.spawn(level, "waves_carpet", pt.x + tx * along - w.nx * r2 * 0.35, surface + pt.level + 0.02,
                            pt.z + tz * along - w.nz * r2 * 0.35, r.nextDouble(0, Math.PI * 2), 0.0, 0.0, e);
                    }
                }
            }
        }
    }

    private static void crashSound(ClientLevel level, LocalPlayer p, double x, double y, double z, boolean slam, long t) {
        double dx = x - p.getX(), dz = z - p.getZ();
        if (dx * dx + dz * dz > 44.0 * 44.0) return;
        lastCrash = t;
        Ambience.crash(level, x, y, z, slam ? 0.8f : 0.55f, slam);
    }

    public static void tick(ClientLevel level, LocalPlayer p, long t) {
        if (t % 2 == 0) scanShore(level, p, t);
        if (t >= nextSet) {
            nextSet = t + ThreadLocalRandom.current().nextInt(110, 171);
            if (Env.outdoors || Env.beach || Env.ocean || !cells.isEmpty()) launch(level, p, t);
        }
        Iterator<Wave> it = waves.iterator();
        while (it.hasNext()) {
            Wave w = it.next();
            if (t < w.startAt) continue;
            step(level, w, t);
            if (t % 2 == 0) draw(level, p, w, t);
            boolean alive = false;
            for (Pt pt : w.pts) {
                if (pt.phase != DEAD || pt.hitWall) {
                    alive = true;
                    break;
                }
            }
            if (!alive) it.remove();
        }
    }
}
