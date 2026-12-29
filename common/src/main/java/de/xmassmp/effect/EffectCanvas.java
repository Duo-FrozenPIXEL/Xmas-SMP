package de.xmassmp.effect;

import de.xmassmp.platform.WorldRef;
import de.xmassmp.util.Vec3;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.random.RandomGenerator;

/** Zeichenfläche eines laufenden Effekts. Offsets sind relativ zum (ggf. mitwandernden) Ursprung. */
public final class EffectCanvas {

    private final EffectEngine engine;
    private final EffectEngine.Running owner;
    private final WorldRef world;
    private Vec3 origin;
    private int age;

    EffectCanvas(EffectEngine engine, EffectEngine.Running owner, WorldRef world) {
        this.engine = engine;
        this.owner = owner;
        this.world = world;
    }

    void update(Vec3 newOrigin, int newAge) {
        this.origin = newOrigin;
        this.age = newAge;
    }

    public WorldRef world() {
        return world;
    }

    /** Aktueller Ursprung in Weltkoordinaten. */
    public Vec3 origin() {
        return origin;
    }

    /** Ticks seit Effektstart. */
    public int age() {
        return age;
    }

    public RandomGenerator random() {
        return engine.random();
    }

    public void particle(ParticleSpec spec, Vec3 offset) {
        particleAt(spec, origin.add(offset));
    }

    /** Partikel an einer absoluten Weltposition. */
    public void particleAt(ParticleSpec spec, Vec3 position) {
        engine.emit(world, position, spec);
    }

    /** Partikel an allen Offsets einer Form; bei geringerer Qualität wird die Form ausgedünnt. */
    public void particles(ParticleSpec spec, List<Vec3> offsets) {
        int total = offsets.size();
        int keep = engine.thinnedCount(total);
        for (int i = 0; i < keep; i++) {
            particle(spec, offsets.get((int) ((long) i * total / keep)));
        }
    }

    /** Wie {@link #particles}, aber mit absoluten Weltpositionen. */
    public void particlesAt(ParticleSpec spec, List<Vec3> positions) {
        int total = positions.size();
        int keep = engine.thinnedCount(total);
        for (int i = 0; i < keep; i++) {
            particleAt(spec, positions.get((int) ((long) i * total / keep)));
        }
    }

    public void soundAt(SoundStack sounds, Vec3 position) {
        engine.playSounds(world, position, sounds);
    }

    public void sound(SoundStack sounds) {
        engine.playSounds(world, origin, sounds);
    }

    /**
     * Spawnt ein Display relativ zum Ursprung. Es lebt, bis {@link DisplayHandle#remove()} aufgerufen
     * wird oder der Effekt endet. Ist {@code effects.maxDisplays} erreicht, kommt ein wirkungsloses
     * Handle zurück.
     */
    public DisplayHandle display(DisplaySpec spec, Vec3 offset) {
        return displayAt(spec, origin.add(offset));
    }

    /** Display an einer absoluten Weltposition. */
    public DisplayHandle displayAt(DisplaySpec spec, Vec3 position) {
        return engine.spawnDisplay(owner, world, position, spec);
    }

    /** Unsichtbare Hitbox an einer Weltposition; lebt wie ein Display höchstens so lange wie der Effekt. */
    public DisplayHandle hitboxAt(Vec3 position, double width, double height, Consumer<UUID> onHit) {
        return engine.spawnHitbox(owner, world, position, width, height, onHit);
    }
}
