package com.exterleo.breathe;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.resources.ResourceKey;

/** Snapshot lingkungan pemain, diperbarui tiap 10 tick. */
public final class Env {
    public static boolean outdoors, underwater, bright, raining, thundering;
    public static boolean cold, desert, badlands, ocean, beach, river, forest, jungle, swamp, mountain, savanna, taiga;
    public static boolean sandstorm, snowstorm;
    public static double windX = 1, windZ = 0, windPower = 0.03;
    public static final List<int[]> shore = new ArrayList<>(); // {x,y,z,dirX,dirZ}

    private static final List<ResourceKey<Biome>> COLD = List.of(
        Biomes.SNOWY_PLAINS, Biomes.SNOWY_TAIGA, Biomes.SNOWY_SLOPES, Biomes.FROZEN_PEAKS, Biomes.JAGGED_PEAKS,
        Biomes.GROVE, Biomes.ICE_SPIKES, Biomes.FROZEN_RIVER, Biomes.FROZEN_OCEAN, Biomes.DEEP_FROZEN_OCEAN, Biomes.SNOWY_BEACH);

    private Env() {}

    private static boolean isAny(Holder<Biome> b, List<ResourceKey<Biome>> keys) {
        for (ResourceKey<Biome> k : keys) if (b.is(k)) return true;
        return false;
    }

    public static void update(ClientLevel level, LocalPlayer player) {
        BlockPos pos = player.blockPosition();
        Holder<Biome> b = level.getBiome(pos);
        outdoors = level.canSeeSky(pos);
        underwater = player.isUnderWater();
        bright = level.isBrightOutside();
        raining = level.isRaining();
        thundering = level.isThundering();
        cold = isAny(b, COLD);
        desert = b.is(Biomes.DESERT);
        badlands = b.is(BiomeTags.IS_BADLANDS);
        ocean = b.is(BiomeTags.IS_OCEAN);
        beach = b.is(BiomeTags.IS_BEACH);
        river = b.is(BiomeTags.IS_RIVER);
        forest = b.is(BiomeTags.IS_FOREST);
        jungle = b.is(BiomeTags.IS_JUNGLE);
        swamp = b.is(Biomes.SWAMP) || b.is(Biomes.MANGROVE_SWAMP);
        mountain = b.is(BiomeTags.IS_MOUNTAIN);
        savanna = b.is(BiomeTags.IS_SAVANNA);
        taiga = b.is(BiomeTags.IS_TAIGA);

        long t = level.getGameTime();
        double angle = 0.35 * Math.sin(t * 0.0011) + 1.2 * Math.sin(t * 0.00031);
        windX = Math.cos(angle);
        windZ = Math.sin(angle);
        windPower = 0.03 + 0.03 * (0.5 + 0.5 * Math.sin(t * 0.004))
            + (raining ? 0.04 : 0) + (thundering ? 0.05 : 0);

        // badai pasir: deterministik per periode 5 menit, kira-kira tiap 3 periode, 2,5 menit pertama
        long period = t / 6000L;
        boolean sandWindow = (t % 6000L) < 3000L && Math.floorMod(period * 2654435761L, 3L) == 0;
        sandstorm = sandWindow && (desert || badlands);
        snowstorm = raining && cold;

        scanShore(level, pos);
    }

    private static final int[][] DIRS = { {1, 0}, {-1, 0}, {0, 1}, {0, -1} };

    private static void scanShore(ClientLevel level, BlockPos origin) {
        shore.clear();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 40 && shore.size() < 12; i++) {
            int x = origin.getX() + r.nextInt(-14, 15);
            int z = origin.getZ() + r.nextInt(-14, 15);
            for (int y = origin.getY() + 3; y >= origin.getY() - 8; y--) {
                m.set(x, y, z);
                if (level.getFluidState(m).is(FluidTags.WATER)) {
                    m.set(x, y + 1, z);
                    if (!level.getBlockState(m).isAir()) break;
                    for (int[] d : DIRS) {
                        n.set(x + d[0], y, z + d[1]);
                        BlockState s = level.getBlockState(n);
                        if (s.getFluidState().isEmpty() && !s.isAir()
                            && !s.getCollisionShape(level, n).isEmpty()) {
                            shore.add(new int[] { x, y, z, d[0], d[1] });
                            break;
                        }
                    }
                    break;
                } else if (!level.getBlockState(m).isAir()) {
                    break;
                }
            }
        }
    }
}
