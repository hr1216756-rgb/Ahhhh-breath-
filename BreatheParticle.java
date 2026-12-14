package com.exterleo.breathe;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.RandomSource;

/**
 * Particle generik Breathe. Ukuran, umur, warna, gravitasi, mode orientasi, dan perilaku
 * diambil dari ParticleDefs (dibuat otomatis dari addon Bedrock).
 *
 * mode 0 = menghadap kamera, 1 = datar di tanah (xd = arah/yaw), 2 = bidang tegak (xd = yaw, yd = skala).
 * behavior 1 = terbang meliuk, 2 = terbang lurus, 3 = berkedip (kunang-kunang), 4 = berputar,
 * 5 = animasi berulang 4 frame/detik yang selaras dengan jam dunia (buih tepi pantai).
 *
 * Nilai per-particle (umur, ukuran, warna, kurva alpha) bisa ditimpa lewat {@link Extra}.
 */
public class BreatheParticle extends SingleQuadParticle {
    /** Parameter satu particle berikutnya. Diisi Fx.spawn tepat sebelum addParticle, dipakai sekali. */
    public static final class Extra {
        public int life = -1;
        public float size = -1f;
        public float r = -1f, g = -1f, b = -1f;
        public float alpha = -1f;
        /**
         * 0 = kurva bawaan, 1 = jejak kaki Bedrock, 2 = strip buih (tumpang tindih halus),
         * 3 = sin(pi*t) (butir ombak), 4 = alpha tetap (pelangi), 5 = naik cepat lalu turun linear (pasir basah).
         */
        public int fade = 0;
        public int phase = 0;
        /** Gesekan per tick (1 = tidak melambat). Negatif = bawaan. */
        public float friction = -1f;
        /** Gravitasi bawaan diganti kalau tidak NaN. */
        public float gravity = Float.NaN;
        /** Terbang meliuk acak seperti serangga (behavior 1) walau definisinya tidak. */
        public boolean wander = false;
    }

    static Extra next;

    private final SpriteSet sprites;
    private final float baseAlpha;
    private final int mode;
    private final int behavior;
    private final int cycle;
    private final int fadeMode;
    private final int phase;
    private float yaw;
    private float spin;

    protected BreatheParticle(ClientLevel level, double x, double y, double z,
                              double vx, double vy, double vz, SpriteSet sprites, int idx) {
        super(level, x, y, z, sprites.first());
        Extra extra = next;
        next = null;
        this.sprites = sprites;
        this.mode = ParticleDefs.MODE[idx];
        this.behavior = (extra != null && extra.wander) ? 1 : ParticleDefs.BEHAVIOR[idx];
        this.cycle = ParticleDefs.CYCLE[idx];
        this.lifetime = ParticleDefs.LIFE[idx];
        this.quadSize = ParticleDefs.SIZE[idx];
        this.gravity = ParticleDefs.GRAVITY[idx];
        this.hasPhysics = false;
        if (this.mode == 0) {
            this.xd = vx;
            this.yd = vy;
            this.zd = vz;
        } else {
            this.yaw = (float) vx;
            this.xd = 0;
            this.zd = 0;
            this.yd = 0;
            this.gravity = 0;
            if (this.mode == 2 && vy > 0) this.quadSize = (float) vy;
        }
        if (this.behavior == 4) this.spin = 0.06f;
        if (this.behavior == 3) this.friction = 0.9f;
        int c = ParticleDefs.COLOR[idx];
        float cr = ((c >> 16) & 255) / 255f;
        float cg = ((c >> 8) & 255) / 255f;
        float cb = (c & 255) / 255f;
        float alpha = ParticleDefs.ALPHA[idx];
        int fade = 0;
        int phase = 0;
        if (extra != null) {
            if (extra.life > 0) this.lifetime = extra.life;
            if (extra.size > 0f) this.quadSize = extra.size;
            if (extra.r >= 0f) {
                cr = extra.r;
                cg = extra.g;
                cb = extra.b;
            }
            if (extra.alpha >= 0f) alpha = extra.alpha;
            if (extra.friction >= 0f) this.friction = extra.friction;
            if (!Float.isNaN(extra.gravity) && this.mode == 0) this.gravity = extra.gravity;
            fade = extra.fade;
            phase = extra.phase;
        }
        this.fadeMode = fade;
        this.phase = phase;
        this.setColor(cr, cg, cb);
        this.baseAlpha = alpha;
        this.setAlpha(this.baseAlpha);
        this.setSpriteFromAge(sprites);
        if (this.behavior == 5 && this.cycle > 0) {
            this.setSprite(this.sprites.get(Math.floorMod(this.phase / 5, this.cycle), this.cycle - 1));
        }
        // alpha awal 0 supaya particle yang baru lahir tidak "berkedip" sebelum tick pertama
        if (this.fadeMode != 0 && this.fadeMode != 4) this.setAlpha(0f);
    }

    @Override
    public void tick() {
        super.tick();
        if (!this.isAlive()) return;
        if (this.behavior == 5 && this.cycle > 0) {
            this.setSprite(this.sprites.get(((this.age + this.phase) / 5) % this.cycle, this.cycle - 1));
        } else if (this.cycle > 0) {
            this.setSprite(this.sprites.get((this.age + this.phase) % this.cycle, this.cycle - 1));
        } else {
            this.setSpriteFromAge(this.sprites);
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        if (this.behavior == 1 || this.behavior == 3) {
            this.xd += r.nextDouble(-0.012, 0.012);
            this.yd += r.nextDouble(-0.008, 0.008);
            this.zd += r.nextDouble(-0.012, 0.012);
        }
        float t = (float) this.age / (float) this.lifetime;
        float a;
        if (this.fadeMode == 1) {
            // sama dengan alpha jejak kaki Bedrock: naik 1/8 detik, turun di separuh umur terakhir (pangkat 1,5)
            float up = Math.min(1f, Math.max(0f, (this.age / 20f) * 8f));
            float k = Math.min(1f, Math.max(0f, (t - 0.5f) / 0.5f));
            float down = 1f - (float) Math.pow(k, 1.5);
            a = this.baseAlpha * up * down;
        } else if (this.fadeMode == 2) {
            // strip buih dibuat ulang tiap 8 detik dengan umur 10 detik: masuk 1 detik, keluar 1,5 detik
            float in = Math.min(1f, this.age / 20f);
            float out = Math.min(1f, (this.lifetime - this.age) / 30f);
            a = this.baseAlpha * Math.max(0f, Math.min(in, out));
        } else if (this.fadeMode == 3) {
            a = this.baseAlpha * (float) Math.sin(Math.PI * Math.min(1f, t));
        } else if (this.fadeMode == 4) {
            a = this.baseAlpha;
        } else if (this.fadeMode == 5) {
            a = this.baseAlpha * Math.min(1f, this.age / 3f) * Math.max(0f, 1f - t);
        } else {
            float fade = t < 0.15f ? t / 0.15f : (t > 0.7f ? (1f - t) / 0.3f : 1f);
            a = this.baseAlpha * Math.max(0f, fade);
            if (this.behavior == 3) a *= 0.45f + 0.55f * (float) Math.sin(this.age * 0.25);
        }
        this.setAlpha(a);
    }

    @Override
    public SingleQuadParticle.FacingCameraMode getFacingCameraMode() {
        if (this.mode == 0) return SingleQuadParticle.FacingCameraMode.LOOKAT_XYZ;
        return (q, camera, partial) -> {
            q.rotationY(this.yaw);
            if (this.mode == 1) q.rotateX(-1.5707964f);
            if (this.spin != 0f) q.rotateZ(this.spin * (this.age + partial));
        };
    }

    @Override
    protected SingleQuadParticle.Layer getLayer() {
        return SingleQuadParticle.Layer.TRANSLUCENT;
    }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;
        private final int idx;

        public Provider(SpriteSet sprites, int idx) {
            this.sprites = sprites;
            this.idx = idx;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                       double xd, double yd, double zd, RandomSource random) {
            return new BreatheParticle(level, x, y, z, xd, yd, zd, this.sprites, this.idx);
        }
    }
}
