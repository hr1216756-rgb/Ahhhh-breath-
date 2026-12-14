package com.exterleo.breathe;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.core.Direction;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;

/** Efek Breathe memakai particle asli addon (leo_br:*). */
public final class Fx {
    private Fx() {}

    static void spawn(ClientLevel level, String name, double x, double y, double z, double vx, double vy, double vz) {
        SimpleParticleType t = Breathe.particle(name);
        if (t != null) level.addParticle(t, x, y, z, vx, vy, vz);
    }

    /** Seperti spawn biasa, tapi dengan umur/ukuran/warna/kurva alpha khusus untuk satu particle ini. */
    static void spawn(ClientLevel level, String name, double x, double y, double z,
                      double vx, double vy, double vz, BreatheParticle.Extra extra) {
        SimpleParticleType t = Breathe.particle(name);
        if (t == null) return;
        BreatheParticle.next = extra;
        try {
            level.addParticle(t, x, y, z, vx, vy, vz);
        } finally {
            // particle yang dibuang (terlalu jauh / pengaturan particle minimal) tidak boleh mewariskan Extra
            BreatheParticle.next = null;
        }
    }

    public static void tick(ClientLevel level, LocalPlayer p) {
        long t = level.getGameTime();
        if (Env.underwater) {
            Extras.tickUnderwater(level, p, t);
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        BlockPos o = p.blockPosition();
        leaves(level, r, o);
        if (Env.snowstorm && Env.outdoors) snow(level, r, p);
        if (Env.sandstorm && Env.outdoors) sand(level, r, p, t);
        foamTick(level, p, t);
        Surf.tick(level, p, t);
        Wake.tick(level, p);
        Extras.tick(level, p, t);
        if (Env.raining && Env.outdoors && !Env.cold) rain(level, r, p);
        if (Env.outdoors && Env.bright && !Env.raining) sun(level, r, p, t);
        if (Env.outdoors && !Env.bright && !Env.raining) {
            aurora(level, r, p, t);
            meteor(level, r, p);
            fireflies(level, r, p);
        }
        if (Env.outdoors && Env.bright && !Env.raining) {
            butterflies(level, r, p);
            birds(level, r, p);
            if (!Env.shore.isEmpty()) dragonflies(level, r);
        }
        footprints(level, p);
        portalTick(level, p, t);
        if (Env.raining && t % 5 == 0) glass(level, r, p);
    }

    private static void leaves(ClientLevel level, ThreadLocalRandom r, BlockPos o) {
        int tries = Env.raining ? 6 : 3;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < tries; i++) {
            if (r.nextDouble() > Env.windPower * 6.0) continue;
            m.set(o.getX() + r.nextInt(-14, 15), o.getY() + r.nextInt(-4, 10), o.getZ() + r.nextInt(-14, 15));
            BlockState s = level.getBlockState(m);
            if (!s.is(BlockTags.LEAVES)) continue;
            if (!level.getBlockState(m.below()).isAir()) continue;
            spawn(level, "wind_leaf", m.getX() + r.nextDouble(), m.getY() - 0.05, m.getZ() + r.nextDouble(),
                Env.windX * Env.windPower * 2.0, -0.01, Env.windZ * Env.windPower * 2.0);
        }
    }

    private static void snow(ClientLevel level, ThreadLocalRandom r, LocalPlayer p) {
        int n = Env.thundering ? 18 : 10;
        for (int i = 0; i < n; i++) {
            double x = p.getX() + r.nextDouble(-16, 16);
            double y = p.getY() + r.nextDouble(0, 9);
            double z = p.getZ() + r.nextDouble(-16, 16);
            String name = r.nextInt(4) == 0 ? "wind_storm_streak" : "wind_storm_flake";
            spawn(level, name, x, y, z, Env.windX * 0.35, -0.08, Env.windZ * 0.35);
        }
    }

    private static void sand(ClientLevel level, ThreadLocalRandom r, LocalPlayer p, long t) {
        double ramp = 0.6 + 0.4 * Math.sin(t * 0.01);
        int n = (int) (16 * ramp);
        for (int i = 0; i < n; i++) {
            double x = p.getX() - Env.windX * 14 + r.nextDouble(-10, 10);
            double y = p.getY() + r.nextDouble(-1, 5);
            double z = p.getZ() - Env.windZ * 14 + r.nextDouble(-10, 10);
            spawn(level, "wind_sand_grains", x, y, z, Env.windX * 0.5, 0.0, Env.windZ * 0.5);
            if (i % 4 == 0) spawn(level, "wind_dust_haze", x, y, z, Env.windX * 0.3, 0.0, Env.windZ * 0.3);
        }
    }

    // ---------- buih tepi pantai (meniru waves/edgefoam.js Bedrock) ----------
    // Strip buih datar menempel di permukaan air pada sisi yang bertemu daratan, beranimasi 16 frame
    // (4 frame/detik, selaras jam dunia). Dibuat ulang tiap 8 detik dengan umur 10 detik.
    private static final int FOAM_REACH = 22;
    private static final int FOAM_COLUMNS_PER_TICK = 48;
    private static final int FOAM_REPEAT = 160;
    private static final int FOAM_MAX_PIECES_PER_TICK = 24;
    // permukaan air sumber di Java = 8/9 = 0.889 dari dasar blok
    private static final double FOAM_LIFT = 0.905;
    private static final double STRIP_OUT = 0.25;
    private static final int[][] SIDES = { {0, -1}, {1, 0}, {0, 1}, {-1, 0} };
    private static final int[][] CORNERS = { {1, -1}, {1, 1}, {-1, 1}, {-1, -1} };

    private static final class FoamPiece {
        final boolean corner;
        final double x, y, z;
        final float yaw;
        final int variant;

        FoamPiece(boolean corner, double x, double y, double z, float yaw, int variant) {
            this.corner = corner;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.variant = variant;
        }
    }

    private static final class FoamCell {
        final List<FoamPiece> pieces;
        final String signature;
        long due;
        long seen;

        FoamCell(List<FoamPiece> pieces, String signature) {
            this.pieces = pieces;
            this.signature = signature;
        }
    }

    private static final Map<Long, FoamCell> foamCells = new HashMap<>();
    private static int foamCursor = 0;

    private static long columnKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    static boolean isLand(ClientLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (s.isAir()) return false;
        if (!s.getFluidState().isEmpty()) return false;
        return !s.getCollisionShape(level, pos).isEmpty();
    }

    /** Sel air diam di (x, z) beserta potongan buihnya, atau null kalau bukan tepi pantai. */
    private static FoamCell foamCellAt(ClientLevel level, int x, int z, BlockPos.MutableBlockPos m, BlockPos.MutableBlockPos n) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
        m.set(x, y, z);
        FluidState fluid = level.getFluidState(m);
        if (fluid.isEmpty() || !fluid.is(FluidTags.WATER) || !fluid.isSource()) return null;
        boolean[] land = new boolean[4];
        boolean any = false;
        for (int i = 0; i < 4; i++) {
            n.set(x + SIDES[i][0], y, z + SIDES[i][1]);
            land[i] = isLand(level, n);
            any |= land[i];
        }
        // sungai selebar satu blok (daratan di dua sisi berhadapan) tidak diberi buih
        if ((land[0] && land[2]) || (land[1] && land[3])) return null;
        int variant = Math.floorMod(x * 7 + z * 13, 4);
        List<FoamPiece> pieces = new ArrayList<>(4);
        StringBuilder sig = new StringBuilder();
        double cx = x + 0.5, cz = z + 0.5, cy = y + FOAM_LIFT;
        for (int i = 0; i < 4; i++) {
            if (!land[i]) continue;
            int dx = SIDES[i][0], dz = SIDES[i][1];
            // sisi gelap/padat tekstur ada di atas frame; atas diputar menghadap daratan
            float yaw = (float) Math.atan2(-dx, -dz);
            pieces.add(new FoamPiece(false, cx + dx * STRIP_OUT, cy, cz + dz * STRIP_OUT, yaw, (variant + i) & 3));
            sig.append(i);
        }
        for (int i = 0; i < 4; i++) {
            int dx = CORNERS[i][0], dz = CORNERS[i][1];
            boolean sideX = land[dx > 0 ? 1 : 3];
            boolean sideZ = land[dz > 0 ? 2 : 0];
            if (sideX || sideZ) continue;
            n.set(x + dx, y, z + dz);
            if (!isLand(level, n)) continue;
            pieces.add(new FoamPiece(true, x + (dx > 0 ? 1 : 0), cy, z + (dz > 0 ? 1 : 0), 0f, (variant + i) & 3));
            sig.append('c').append(i);
            any = true;
        }
        if (!any || pieces.isEmpty()) return null;
        return new FoamCell(pieces, sig.toString());
    }

    private static void foamTick(ClientLevel level, LocalPlayer p, long t) {
        // 1) pindai kolom sekitar pemain secara bergilir, simpan sel tepi pantai
        int px = (int) Math.floor(p.getX()), pz = (int) Math.floor(p.getZ());
        int side = FOAM_REACH * 2 + 1;
        int total = side * side;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        for (int i = 0; i < FOAM_COLUMNS_PER_TICK; i++) {
            int idx = foamCursor;
            foamCursor = (foamCursor + 1) % total;
            int x = px - FOAM_REACH + idx % side;
            int z = pz - FOAM_REACH + idx / side;
            long key = columnKey(x, z);
            FoamCell fresh = foamCellAt(level, x, z, m, n);
            FoamCell old = foamCells.get(key);
            if (fresh == null) {
                if (old != null) foamCells.remove(key);
            } else if (old != null && old.signature.equals(fresh.signature)) {
                old.seen = t;
            } else {
                fresh.seen = t;
                fresh.due = old != null ? old.due : 0L;
                foamCells.put(key, fresh);
            }
        }
        // 2) letakkan buih untuk sel yang sudah waktunya; buang sel yang sudah lama tidak terlihat
        double reach2 = (FOAM_REACH + 2.0) * (FOAM_REACH + 2.0);
        int budget = FOAM_MAX_PIECES_PER_TICK;
        int phase = (int) (t % 80L);
        Iterator<Map.Entry<Long, FoamCell>> it = foamCells.entrySet().iterator();
        while (it.hasNext()) {
            FoamCell c = it.next().getValue();
            if (t - c.seen > 200L) { it.remove(); continue; }
            if (t < c.due || budget <= 0) continue;
            FoamPiece first = c.pieces.get(0);
            double ddx = first.x - p.getX(), ddz = first.z - p.getZ();
            if (ddx * ddx + ddz * ddz > reach2) continue;
            for (FoamPiece piece : c.pieces) {
                BreatheParticle.Extra e = new BreatheParticle.Extra();
                e.fade = 2;
                e.phase = phase;
                spawn(level, (piece.corner ? "waves_edge_corner_v" : "waves_edge_foam_v") + piece.variant,
                    piece.x, piece.y, piece.z, piece.yaw, 0.0, 0.0, e);
                budget--;
            }
            c.due = t + FOAM_REPEAT;
        }
    }

    private static void rain(ClientLevel level, ThreadLocalRandom r, LocalPlayer p) {
        for (int i = 0; i < 8; i++) {
            int x = (int) Math.floor(p.getX()) + r.nextInt(-14, 15);
            int z = (int) Math.floor(p.getZ()) + r.nextInt(-14, 15);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            if (Math.abs(y - p.getY()) > 12) continue;
            spawn(level, "rain_splash", x + r.nextDouble(), y + 0.05, z + r.nextDouble(), 0.0, 0.0, 0.0);
        }
    }

    /** Arah matahari diperkirakan dari waktu dunia (asumsi jam standar). */
    private static void sun(ClientLevel level, ThreadLocalRandom r, LocalPlayer p, long t) {
        double th = 2 * Math.PI * ((t % 24000L) / 24000.0);
        double dx = Math.cos(th), dy = Math.sin(th);
        if (dy < 0.08) return;
        if (t % 8 == 0) spawn(level, "sounds_sun_glare", p.getX() + dx * 26, p.getY() + dy * 26, p.getZ(), 0.0, 0.0, 0.0);
        if (t % 6 == 0) {
            for (int i = 0; i < 2; i++) {
                spawn(level, "sounds_sun_ray", p.getX() + r.nextDouble(-12, 12), p.getY() + r.nextDouble(2, 10),
                    p.getZ() + r.nextDouble(-12, 12), -dx * 0.01, -dy * 0.01, 0.0);
            }
        }
    }

    /** Tirai aurora: malam hari, kira-kira separuh malam (acak per hari), mengikuti jadwal addon asli. */
    private static void aurora(ClientLevel level, ThreadLocalRandom r, LocalPlayer p, long t) {
        long day = t / 24000L;
        if (Math.floorMod(Long.hashCode(day * 2654435761L), 2) != 0) return;
        if (t % 25 != 0) return;
        for (int i = 0; i < 3; i++) {
            double a = r.nextDouble(0, Math.PI * 2);
            spawn(level, "sky_aurora", p.getX() + Math.cos(a) * 20, p.getY() + 18 + r.nextDouble(0, 8),
                p.getZ() + Math.sin(a) * 20, Math.cos(a + 1.57) * 0.01, 0.0, Math.sin(a + 1.57) * 0.01);
        }
    }

    // ---------- jejak kaki (meniru waves/footprints.js Bedrock) ----------
    private static final double STRIDE = 0.85;
    private static final double FOOT_SPREAD = 0.13;
    private static final double PRINT_LIFT = 0.035;
    private static final double TOE_OUT = Math.toRadians(8.0);
    private static double lastX = Double.NaN, lastZ = Double.NaN;
    private static boolean leftFoot = true;

    /** Tanah lunak non-pasir: {r, g, b, alpha, pengali umur, turun (blok)}. */
    private static float[] softPrint(BlockState s) {
        if (s.is(Blocks.DIRT) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.ROOTED_DIRT)) return new float[] { 0.20f, 0.14f, 0.09f, 0.30f, 0.55f, 0f };
        if (s.is(Blocks.DIRT_PATH)) return new float[] { 0.30f, 0.23f, 0.14f, 0.30f, 0.55f, 0.0625f };
        if (s.is(Blocks.FARMLAND)) return new float[] { 0.12f, 0.08f, 0.05f, 0.40f, 0.60f, 0.0625f };
        if (s.is(Blocks.GRAVEL)) return new float[] { 0.35f, 0.34f, 0.33f, 0.22f, 0.45f, 0f };
        if (s.is(Blocks.CLAY)) return new float[] { 0.38f, 0.40f, 0.46f, 0.25f, 0.55f, 0f };
        if (s.is(Blocks.MUD)) return new float[] { 0.12f, 0.10f, 0.09f, 0.45f, 0.80f, 0f };
        if (s.is(Blocks.SOUL_SAND) || s.is(Blocks.SOUL_SOIL)) return new float[] { 0.17f, 0.12f, 0.10f, 0.35f, 0.60f, 0f };
        return null;
    }

    /** 0 = pasir kering; 1..4 = basah (makin besar makin dekat air). */
    private static int sandWetness(ClientLevel level, BlockPos ground) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int r = 1; r <= 4; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    for (int dy = 0; dy <= 1; dy++) {
                        m.set(ground.getX() + dx, ground.getY() + dy, ground.getZ() + dz);
                        if (level.getFluidState(m).is(FluidTags.WATER)) return 5 - r;
                    }
                }
            }
        }
        return 0;
    }

    private static void footprints(ClientLevel level, LocalPlayer p) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double x = p.getX(), z = p.getZ();
        if (Double.isNaN(lastX)) { lastX = x; lastZ = z; return; }
        double dx = x - lastX, dz = z - lastZ;
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d < STRIDE) return;
        // lompat jauh (teleport), melayang, atau berenang: mulai hitung dari awal, jangan cetak
        if (d > STRIDE * 4 || !p.onGround() || p.isInWater() || Env.underwater) { lastX = x; lastZ = z; return; }
        lastX = x;
        lastZ = z;
        double fx = dx / d, fz = dz / d;
        int sideSign = leftFoot ? 1 : -1;
        leftFoot = !leftFoot;
        double px = x - fz * FOOT_SPREAD * sideSign;
        double pz = z + fx * FOOT_SPREAD * sideSign;
        int groundY = (int) Math.round(p.getY());
        BlockPos ground = new BlockPos((int) Math.floor(px), groundY - 1, (int) Math.floor(pz));
        BlockState s = level.getBlockState(ground);
        float cr, cg, cb, alpha;
        double seconds;
        double sink = 0.0;
        double want = 14.0 + r.nextDouble() * 8.0;
        if (s.is(BlockTags.SAND)) {
            int wet = sandWetness(level, ground);
            if (wet > 0) {
                cr = 0.11f; cg = 0.08f; cb = 0.05f; alpha = 0.5f;
                seconds = (10.0 + r.nextDouble() * 6.0) * (0.5 + wet / 6.0);
            } else {
                cr = 0.42f; cg = 0.35f; cb = 0.24f; alpha = 0.3f;
                seconds = want;
            }
        } else {
            float[] soft = softPrint(s);
            if (soft == null) return;
            cr = soft[0]; cg = soft[1]; cb = soft[2]; alpha = soft[3];
            seconds = want * soft[4];
            sink = soft[5];
        }
        BreatheParticle.Extra e = new BreatheParticle.Extra();
        e.life = Math.max(20, (int) (seconds * 20.0));
        e.size = 0.25f;
        e.r = cr; e.g = cg; e.b = cb;
        e.alpha = alpha;
        e.fade = 1;
        // atas telapak menghadap arah jalan; ujung kaki sedikit membuka ke luar
        float yaw = (float) -(Math.atan2(fx, -fz) + sideSign * TOE_OUT);
        spawn(level, r.nextBoolean() ? "waves_footprint" : "waves_footprint_r", px, groundY - sink + PRINT_LIFT, pz, yaw, 0.0, 0.0, e);
    }

    // ---------- makhluk ----------
    private static void butterflies(ClientLevel level, ThreadLocalRandom r, LocalPlayer p) {
        if (r.nextInt(40) != 0) return;
        int x = (int) Math.floor(p.getX()) + r.nextInt(-12, 13);
        int z = (int) Math.floor(p.getZ()) + r.nextInt(-12, 13);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        if (Math.abs(y - p.getY()) > 8) return;
        if (!level.getBlockState(new BlockPos(x, y - 1, z)).is(Blocks.GRASS_BLOCK)) return;
        String[] kinds = { "sounds_butterfly", "sounds_butterfly_1", "sounds_butterfly_2" };
        spawn(level, kinds[r.nextInt(3)], x + 0.5, y + 1.0 + r.nextDouble(0, 1), z + 0.5,
            r.nextDouble(-0.02, 0.02), 0.0, r.nextDouble(-0.02, 0.02));
    }

    private static void birds(ClientLevel level, ThreadLocalRandom r, LocalPlayer p) {
        if (r.nextInt(120) != 0) return;
        double a = r.nextDouble(0, Math.PI * 2);
        double h = r.nextDouble(0, Math.PI * 2);
        spawn(level, r.nextBoolean() ? "sounds_far_bird" : "sounds_bird",
            p.getX() + Math.cos(a) * 22, p.getY() + 14 + r.nextDouble(0, 8), p.getZ() + Math.sin(a) * 22,
            Math.cos(h) * 0.18, 0.0, Math.sin(h) * 0.18);
    }

    private static void fireflies(ClientLevel level, ThreadLocalRandom r, LocalPlayer p) {
        if (!(Env.forest || Env.swamp || Env.jungle) || r.nextInt(6) != 0) return;
        spawn(level, "sounds_firefly", p.getX() + r.nextDouble(-10, 10), p.getY() + r.nextDouble(0, 3),
            p.getZ() + r.nextDouble(-10, 10), 0.0, 0.0, 0.0);
    }

    private static void dragonflies(ClientLevel level, ThreadLocalRandom r) {
        if (r.nextInt(50) != 0) return;
        int[] s = Env.shore.get(r.nextInt(Env.shore.size()));
        spawn(level, "water_dragonfly", s[0] + 0.5, s[1] + 1.2 + r.nextDouble(0, 0.8), s[2] + 0.5,
            r.nextDouble(-0.03, 0.03), 0.0, r.nextDouble(-0.03, 0.03));
    }

    private static void meteor(ClientLevel level, ThreadLocalRandom r, LocalPlayer p) {
        if (r.nextInt(450) != 0) return;
        double a = r.nextDouble(0, Math.PI * 2);
        spawn(level, "sky_meteor", p.getX() + Math.cos(a) * 20, p.getY() + 20, p.getZ() + Math.sin(a) * 20,
            Math.cos(a + 1.2) * 0.6, -0.3, Math.sin(a + 1.2) * 0.6);
    }

    // ---------- portal nether: pusaran animasi 72 frame (dari portal_l Bedrock) ----------
    private static final class PortalSpot {
        final boolean axisX;
        final double cx, cy, cz;
        final int w, h;

        PortalSpot(boolean axisX, double cx, double cy, double cz, int w, int h) {
            this.axisX = axisX;
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.w = w;
            this.h = h;
        }
    }

    private static final List<PortalSpot> portalSpots = new ArrayList<>();
    private static long nextPortalSpawn = 0L;
    private static final int PORTAL_LIFE = 70;
    private static final int PORTAL_REPEAT = 50;

    private static long cellKey(int x, int y, int z) {
        return (((long) x & 0x3FFFFFFL) << 38) | (((long) z & 0x3FFFFFFL) << 12) | ((long) y & 0xFFFL);
    }

    /** Cari semua bidang portal di sekitar pemain dengan flood fill pada bidangnya (maks 21x21 per portal). */
    private static void portalScan(ClientLevel level, LocalPlayer p) {
        portalSpots.clear();
        Extras.endCellsClear();
        BlockPos o = p.blockPosition();
        Set<Long> visited = new HashSet<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = o.getX() - 16; x <= o.getX() + 16; x++) {
            for (int z = o.getZ() - 16; z <= o.getZ() + 16; z++) {
                for (int y = o.getY() - 8; y <= o.getY() + 10; y++) {
                    m.set(x, y, z);
                    BlockState s = level.getBlockState(m);
                    if (Extras.isEndPortal(s)) {
                        Extras.endCellAdd(x, y, z);
                        continue;
                    }
                    if (!s.is(Blocks.NETHER_PORTAL)) continue;
                    if (visited.contains(cellKey(x, y, z))) continue;
                    boolean axisX = s.getValue(BlockStateProperties.HORIZONTAL_AXIS) == Direction.Axis.X;
                    int minA = Integer.MAX_VALUE, maxA = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
                    ArrayDeque<int[]> queue = new ArrayDeque<>();
                    queue.add(new int[] { x, y, z });
                    visited.add(cellKey(x, y, z));
                    int guard = 0;
                    BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
                    while (!queue.isEmpty() && guard++ < 600) {
                        int[] c = queue.poll();
                        int a = axisX ? c[0] : c[2];
                        minA = Math.min(minA, a); maxA = Math.max(maxA, a);
                        minY = Math.min(minY, c[1]); maxY = Math.max(maxY, c[1]);
                        int[][] steps = axisX
                            ? new int[][] { {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0} }
                            : new int[][] { {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0} };
                        for (int[] st : steps) {
                            int nx = c[0] + st[0], ny = c[1] + st[1], nz = c[2] + st[2];
                            long k = cellKey(nx, ny, nz);
                            if (visited.contains(k)) continue;
                            BlockState ns = level.getBlockState(q.set(nx, ny, nz));
                            if (!ns.is(Blocks.NETHER_PORTAL)) continue;
                            if ((ns.getValue(BlockStateProperties.HORIZONTAL_AXIS) == Direction.Axis.X) != axisX) continue;
                            visited.add(k);
                            queue.add(new int[] { nx, ny, nz });
                        }
                    }
                    int w = maxA - minA + 1, h = maxY - minY + 1;
                    double mid = (minA + maxA) / 2.0 + 0.5;
                    portalSpots.add(new PortalSpot(axisX, axisX ? mid : x + 0.5, (minY + maxY) / 2.0 + 0.5, axisX ? z + 0.5 : mid, w, h));
                }
            }
        }
    }

    /**
     * Portal nether: pusaran ungu dirender oleh tekstur blok nether_portal (72 frame, dari aset),
     * di sini hanya serpihan ungu yang melayang di sekitar bidang portal (portal_detail Bedrock).
     */
    private static void portalTick(ClientLevel level, LocalPlayer p, long t) {
        if (t % 20 == 0) portalScan(level, p);
        if (portalSpots.isEmpty() || t % 3 != 0) return;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (PortalSpot s : portalSpots) {
            int n = Math.max(1, (int) Math.round(s.w * s.h / 4.0));
            for (int i = 0; i < n; i++) {
                double off = r.nextDouble(-s.w / 2.0, s.w / 2.0);
                double x = s.cx + (s.axisX ? off : r.nextDouble(-0.3, 0.3));
                double y = s.cy + r.nextDouble(-s.h / 2.0, s.h / 2.0);
                double z = s.cz + (s.axisX ? r.nextDouble(-0.3, 0.3) : off);
                BreatheParticle.Extra e = new BreatheParticle.Extra();
                e.life = r.nextInt(20, 40);
                e.size = (float) r.nextDouble(0.05, 0.1);
                e.r = 0.72f;
                e.g = 0.35f;
                e.b = 1.0f;
                e.alpha = 0.9f;
                e.fade = 3;
                e.gravity = -0.03f;
                e.friction = 0.96f;
                spawn(level, "portals_impact_sparks", x, y, z, r.nextDouble(-0.012, 0.012), r.nextDouble(-0.004, 0.012), r.nextDouble(-0.012, 0.012), e);
            }
        }
    }

    // ---------- hujan di kaca ----------
    private static void glass(ClientLevel level, ThreadLocalRandom r, LocalPlayer p) {
        BlockPos o = p.blockPosition();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos a = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos b = new BlockPos.MutableBlockPos();
        int[][] dirs = { {1, 0}, {0, 1} };
        for (int i = 0; i < 24; i++) {
            m.set(o.getX() + r.nextInt(-8, 9), o.getY() + r.nextInt(-2, 5), o.getZ() + r.nextInt(-8, 9));
            BlockState s = level.getBlockState(m);
            String path = BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
            boolean pane = path.endsWith("glass_pane");
            if (!pane && !path.endsWith("glass")) continue;
            for (int[] d : dirs) {
                for (int sg = -1; sg <= 1; sg += 2) {
                    a.set(m.getX() + d[0] * sg, m.getY(), m.getZ() + d[1] * sg);
                    b.set(m.getX() - d[0] * sg, m.getY(), m.getZ() - d[1] * sg);
                    if (!level.getBlockState(a).isAir() || !level.getBlockState(b).isAir()) continue;
                    if (!level.canSeeSky(a) || level.canSeeSky(b)) continue;
                    double off = pane ? 0.07 : 0.52;
                    float yaw = d[0] != 0 ? 1.5707964f : 0f;
                    spawn(level, "rain_glass_streak", m.getX() + 0.5 + d[0] * sg * off, m.getY() + r.nextDouble(0.2, 0.9),
                        m.getZ() + 0.5 + d[1] * sg * off, yaw, 0.0, 0.0);
                    return;
                }
            }
        }
    }
}
