package com.exterleo.breathe;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/** Suara ambient Breathe: bed (loop panjang) dan one-shot acak. */
public final class Ambience {
    private static final Map<String, SoundEvent> EVENTS = new HashMap<>();
    private static final Map<String, Integer> COOLDOWN = new HashMap<>();

    // durasi bed dalam tick (dari file ogg asli)
    private static final Map<String, Integer> BED_TICKS = Map.ofEntries(
        Map.entry("wind.bed", 100),
        Map.entry("ambient.bed.birds_day", 180),
        Map.entry("ambient.bed.birds_dawn", 180),
        Map.entry("ambient.bed.crickets", 180),
        Map.entry("ambient.bed.insects", 180),
        Map.entry("ambient.bed.swamp", 180),
        Map.entry("ambient.bed.sea", 180),
        Map.entry("ambient.waves", 80),
        Map.entry("ambient.river", 60),
        Map.entry("sandstorm.roar", 120),
        Map.entry("sandstorm.muffled", 120),
        Map.entry("ambient.snow_fall", 50));

    private Ambience() {}

    private static SoundEvent event(String name) {
        return EVENTS.computeIfAbsent(name,
            n -> SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(BreatheClient.NS, n)));
    }

    private static void play(ClientLevel level, LocalPlayer p, String name, float vol, float pitch) {
        level.playLocalSound(p.getX(), p.getY(), p.getZ(), event(name), SoundSource.AMBIENT, vol, pitch, false);
    }

    /** Suara ombak pecah di titik tertentu (dipanggil Surf). */
    public static void crash(ClientLevel level, double x, double y, double z, float vol, boolean slam) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        level.playLocalSound(x, y, z, event(slam ? "wave.slam" : "wave.crash"), SoundSource.AMBIENT, vol, 0.9f + r.nextFloat() * 0.2f, false);
    }

    private static boolean ready(String key) {
        return COOLDOWN.getOrDefault(key, 0) <= 0;
    }

    private static void bed(ClientLevel level, LocalPlayer p, String name, float vol) {
        if (!ready(name)) return;
        play(level, p, name, vol, 1.0f);
        COOLDOWN.put(name, (int) (BED_TICKS.get(name) * 0.92));
    }

    private static void oneShot(ClientLevel level, LocalPlayer p, String name, float vol, int minCd, int maxCd, double chance) {
        if (!ready(name)) return;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        COOLDOWN.put(name, r.nextInt(minCd, maxCd + 1));
        if (r.nextDouble() > chance) return;
        play(level, p, name, vol, 0.9f + r.nextFloat() * 0.2f);
    }

    public static void tick(ClientLevel level, LocalPlayer p) {
        COOLDOWN.replaceAll((k, v) -> v - 1);
        if (level.getGameTime() % 10 != 0) return;
        if (Env.underwater) return; // suara bawah air ditangani resource pack (ambient.underwater.loop)

        boolean out = Env.outdoors;
        double y = p.getY();
        float rain = Env.raining ? 1f : 0f;

        if (out) {
            float wind = 0.30f + 0.25f * rain + (y > 100 ? 0.2f : 0f) + (float) (Env.windPower * 3.0);
            bed(level, p, "wind.bed", Math.min(wind, 0.9f));
            oneShot(level, p, "wind.gust", 0.6f, 200, 700, 0.8);
            if (y > 120 || Env.thundering) oneShot(level, p, "wind.whistle", 0.5f, 300, 900, 0.7);
        }

        boolean calmLand = out && !Env.raining && !Env.cold && !Env.desert && !Env.ocean;
        if (calmLand && Env.bright) {
            bed(level, p, "ambient.bed.birds_day", 0.55f);
            oneShot(level, p, "ambient.crow", 0.5f, 300, 1200, 0.6);
            oneShot(level, p, "ambient.rustle", 0.4f, 200, 800, 0.6);
            if (Env.jungle || Env.savanna || Env.swamp) bed(level, p, "ambient.bed.insects", 0.45f);
            if (Env.mountain) oneShot(level, p, "ambient.eagle", 0.5f, 600, 1800, 0.6);
        }
        if (calmLand && !Env.bright) {
            bed(level, p, "ambient.bed.crickets", 0.5f);
        }
        if (Env.swamp && out) bed(level, p, "ambient.bed.swamp", 0.5f);

        boolean nearShore = !Env.shore.isEmpty();
        if (out && (Env.ocean || Env.beach || nearShore)) {
            bed(level, p, "ambient.bed.sea", 0.35f);
            if (Env.bright && !Env.raining) oneShot(level, p, "ambient.gull", 0.5f, 400, 1400, 0.7);
        }
        if (nearShore) {
            bed(level, p, "ambient.waves", 0.55f);
            oneShot(level, p, "wave.crash", 0.5f, 120, 400, 0.7);
        }
        if (Env.river && out) bed(level, p, "ambient.river", 0.5f);

        if (Env.sandstorm) bed(level, p, out ? "sandstorm.roar" : "sandstorm.muffled", out ? 0.8f : 0.45f);
        if (Env.snowstorm && out) bed(level, p, "ambient.snow_fall", 0.6f);
        if (Env.thundering && out) oneShot(level, p, "ambient.thunder_far", 0.7f, 400, 1200, 0.6);
    }
}
