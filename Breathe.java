package com.exterleo.breathe;

import java.util.LinkedHashMap;
import java.util.Map;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/** Mendaftarkan semua particle Breathe (dari RP/particles addon asli). */
public class Breathe implements ModInitializer {
    public static final Map<String, SimpleParticleType> PARTICLES = new LinkedHashMap<>();

    @Override
    public void onInitialize() {
        for (String name : ParticleDefs.NAMES) {
            SimpleParticleType type = FabricParticleTypes.simple();
            Registry.register(BuiltInRegistries.PARTICLE_TYPE, Identifier.fromNamespaceAndPath(BreatheClient.NS, name), type);
            PARTICLES.put(name, type);
        }
    }

    public static SimpleParticleType particle(String name) {
        return PARTICLES.get(name);
    }
}
