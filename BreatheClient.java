package com.exterleo.breathe;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.Level;

public class BreatheClient implements ClientModInitializer {
    /** Namespace aset Breathe (sama dengan addon aslinya). */
    public static final String NS = "leo_br";

    @Override
    public void onInitializeClient() {
        for (int i = 0; i < ParticleDefs.NAMES.length; i++) {
            final int idx = i;
            ParticleProviderRegistry.getInstance().register(Breathe.particle(ParticleDefs.NAMES[i]),
                sprites -> new BreatheParticle.Provider(sprites, idx));
        }
        ClientTickEvents.END_CLIENT_TICK.register(BreatheClient::tick);
    }

    private static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level == null || player == null || mc.isPaused()) return;
        if (!level.dimension().equals(Level.OVERWORLD)) return;
        if (level.getGameTime() % 10 == 0) Env.update(level, player);
        Ambience.tick(level, player);
        Fx.tick(level, player);
    }
}
