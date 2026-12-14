package com.exterleo.breathe;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;

/**
 * Jejak air di belakang perahu (meniru waves/wakes.js Bedrock): baji buih berbentuk V yang mengikuti perahu,
 * gumpalan buih di buritan, dan percikan di haluan. Dihitung dari perpindahan perahu yang ditunggangi pemain.
 */
public final class Wake {
    private Wake() {}

    private static double lastX = Double.NaN, lastZ = Double.NaN;

    private static boolean boat(Entity v) {
        String path = BuiltInRegistries.ENTITY_TYPE.getKey(v.getType()).getPath();
        return path.endsWith("boat") || path.endsWith("raft");
    }

    private static double surface(ClientLevel level, double x, double y, double z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z), by = (int) Math.floor(y + 0.2);
        for (int dy = 0; dy >= -1; dy--) {
            m.set(bx, by + dy, bz);
            if (level.getFluidState(m).is(FluidTags.WATER)) return by + dy + 0.89;
        }
        return Double.NaN;
    }

    public static void tick(ClientLevel level, LocalPlayer p) {
        Entity v = p.getVehicle();
        if (v == null || !boat(v)) {
            lastX = Double.NaN;
            return;
        }
        double x = v.getX(), y = v.getY(), z = v.getZ();
        if (Double.isNaN(lastX)) {
            lastX = x;
            lastZ = z;
            return;
        }
        double dx = x - lastX, dz = z - lastZ;
        lastX = x;
        lastZ = z;
        double sp = Math.sqrt(dx * dx + dz * dz);
        if (sp < 0.02 || sp > 2.0) return;
        double wy = surface(level, x, y, z);
        if (Double.isNaN(wy)) return;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double hx = dx / sp, hz = dz / sp;
        double px = -hz, pz = hx;
        double power = Math.min(1.5, Math.max(0.35, sp / 0.22));

        // baji V: sebagian besar butir di tepi baji, sisanya mengisi bagian dalam
        int n = (int) Math.round(10 * power);
        for (int i = 0; i < n; i++) {
            double d = r.nextDouble(0.5, 3.8);
            double half = 0.45 + 0.42 * d;
            double lat = r.nextDouble() < 0.7 ? half + r.nextDouble(-0.15, 0.15) : r.nextDouble(-half, half);
            if (r.nextBoolean()) lat = -lat;
            BreatheParticle.Extra e = new BreatheParticle.Extra();
            e.life = r.nextInt(8, 17);
            e.size = (float) r.nextDouble(0.08, 0.17);
            e.r = 1.0f;
            e.g = 1.0f;
            e.b = 1.0f;
            e.alpha = 0.95f;
            e.fade = 3;
            Fx.spawn(level, "waves_foam_line", x - hx * d + px * lat, wy + 0.025, z - hz * d + pz * lat,
                r.nextDouble(0, Math.PI * 2), 0.0, 0.0, e);
        }
        // gumpalan buih di buritan
        for (int i = 0; i < 3; i++) {
            double d = r.nextDouble(0.3, 1.8);
            BreatheParticle.Extra e = new BreatheParticle.Extra();
            e.life = r.nextInt(12, 22);
            e.size = (float) r.nextDouble(0.28, 0.5);
            e.alpha = 0.75f;
            e.fade = 3;
            Fx.spawn(level, "waves_wake_lap", x - hx * d + px * r.nextDouble(-0.5, 0.5), wy + 0.03,
                z - hz * d + pz * r.nextDouble(-0.5, 0.5), r.nextDouble(0, Math.PI * 2), 0.0, 0.0, e);
        }
        // percikan di haluan
        if (sp > 0.1) {
            for (int i = 0; i < 2; i++) {
                double side = r.nextBoolean() ? 1 : -1;
                BreatheParticle.Extra e = new BreatheParticle.Extra();
                e.life = r.nextInt(10, 16);
                e.size = (float) r.nextDouble(0.05, 0.1);
                e.gravity = 0.69f;
                Fx.spawn(level, "waves_splash", x + hx * 0.9 + px * 0.5 * side, wy + 0.1, z + hz * 0.9 + pz * 0.5 * side,
                    hx * 0.03 + px * side * r.nextDouble(0.02, 0.07), r.nextDouble(0.1, 0.2), hz * 0.03 + pz * side * r.nextDouble(0.02, 0.07), e);
            }
        }
    }
}
