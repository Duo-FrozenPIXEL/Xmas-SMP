package de.xmassmp.effect;

import de.xmassmp.platform.WorldRef;
import de.xmassmp.platform.XmasLogger;
import de.xmassmp.util.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.random.RandomGenerator;

/**
 * Spielt {@link EffectTimeline}s ab. Der Plattform-Adapter ruft {@link #tick()} einmal pro
 * Server-Tick auf.
 *
 * <p>Performance: Alle Effekte teilen sich ein Partikel-Budget pro Tick
 * ({@code effects.maxParticlesPerTick}); was darüber hinausgeht, wird verworfen. Die
 * {@link EffectQuality} dünnt Formen und Partikelzahlen zusätzlich aus. Display-Entities zählen
 * gegen {@code effects.maxDisplays} und werden mit dem Effekt entfernt, der sie erzeugt hat.
 */
public final class EffectEngine {

    private final EffectSink sink;
    private final Supplier<EffectQuality> quality;
    private final IntSupplier particleBudget;
    private final IntSupplier displayLimit;
    private final RandomGenerator random;
    private final XmasLogger logger;

    private final List<Running> running = new ArrayList<>();
    private final List<Running> starting = new ArrayList<>();
    private final List<ScheduledSound> sounds = new ArrayList<>();
    private final List<TrackedDisplay> displays = new ArrayList<>();
    private long currentTick;
    private int budgetLeft;
    private int droppedThisTick;
    private int droppedLastTick;

    public EffectEngine(EffectSink sink, Supplier<EffectQuality> quality, IntSupplier particleBudget,
                        RandomGenerator random, XmasLogger logger) {
        this(sink, quality, particleBudget, () -> Integer.MAX_VALUE, random, logger);
    }

    public EffectEngine(EffectSink sink, Supplier<EffectQuality> quality, IntSupplier particleBudget,
                        IntSupplier displayLimit, RandomGenerator random, XmasLogger logger) {
        this.sink = sink;
        this.quality = quality;
        this.particleBudget = particleBudget;
        this.displayLimit = displayLimit;
        this.random = random;
        this.logger = logger;
        this.budgetLeft = particleBudget.getAsInt();
    }

    /** Effekt an fester Position. */
    public EffectHandle play(EffectTimeline timeline, WorldRef world, Vec3 origin) {
        return play(timeline, world, () -> origin);
    }

    /** Effekt, der einem beweglichen Anker folgt (z. B. der Spielerposition). */
    public EffectHandle play(EffectTimeline timeline, WorldRef world, Supplier<Vec3> anchor) {
        Running effect = new Running(timeline, anchor, world);
        starting.add(effect);
        return effect;
    }

    public void tick() {
        currentTick++;
        droppedLastTick = droppedThisTick;
        droppedThisTick = 0;
        budgetLeft = particleBudget.getAsInt();

        playDueSounds();

        running.addAll(starting);
        starting.clear();
        Iterator<Running> it = running.iterator();
        while (it.hasNext()) {
            Running effect = it.next();
            if (effect.cancelled || effect.age >= effect.timeline.length()) {
                effect.finish();
                it.remove();
                continue;
            }
            try {
                effect.canvas.update(effect.anchor.get(), effect.age);
                effect.timeline.runTick(effect.age, effect.canvas);
                effect.age++;
            } catch (RuntimeException e) {
                logger.error("Effekt abgebrochen (Fehler in Tick " + effect.age + ")", e);
                effect.finish();
                it.remove();
            }
        }
    }

    public int activeCount() {
        return running.size() + starting.size();
    }

    /** Wegen des Budgets verworfene Partikel im letzten vollständigen Tick. */
    public int droppedParticlesLastTick() {
        return droppedLastTick;
    }

    /** Anzahl aktiver Display-Entities aller Effekte. */
    public int activeDisplays() {
        return displays.size();
    }

    /** Bricht alle Effekte ab und entfernt ihre Displays sofort (z. B. beim Stoppen des Servers). */
    public void cancelAll() {
        running.forEach(Running::cancel);
        starting.forEach(Running::cancel);
        sounds.clear();
        List.copyOf(displays).forEach(TrackedDisplay::remove);
    }

    RandomGenerator random() {
        return random;
    }

    int thinnedCount(int total) {
        if (total == 0) {
            return 0;
        }
        return Math.max(1, (int) Math.ceil(total * quality.get().factor()));
    }

    void emit(WorldRef world, Vec3 position, ParticleSpec spec) {
        int count = spec.count() == 1 ? 1 : Math.max(1, (int) Math.round(spec.count() * quality.get().factor()));
        if (count > budgetLeft) {
            droppedThisTick += count;
            return;
        }
        budgetLeft -= count;
        sink.particle(world, position, spec, count);
    }

    void playSounds(WorldRef world, Vec3 position, SoundStack stack) {
        for (SoundStack.Layer layer : stack.layers()) {
            if (layer.delayTicks() == 0) {
                playLayer(world, position, layer);
            } else {
                sounds.add(new ScheduledSound(currentTick + layer.delayTicks(), world, position, layer));
            }
        }
    }

    DisplayHandle spawnDisplay(Running owner, WorldRef world, Vec3 position, DisplaySpec spec) {
        return track(owner, spec.id(), () -> sink.spawnDisplay(world, position, spec));
    }

    DisplayHandle spawnHitbox(Running owner, WorldRef world, Vec3 position, double width, double height,
                              Consumer<UUID> onHit) {
        return track(owner, "Hitbox", () -> sink.spawnHitbox(world, position, width, height, onHit));
    }

    private DisplayHandle track(Running owner, String what, Supplier<DisplayHandle> spawn) {
        if (displays.size() >= displayLimit.getAsInt()) {
            return DisplayHandle.none();
        }
        DisplayHandle handle;
        try {
            handle = spawn.get();
        } catch (RuntimeException e) {
            logger.error("Display " + what + " konnte nicht gespawnt werden", e);
            return DisplayHandle.none();
        }
        TrackedDisplay tracked = new TrackedDisplay(handle);
        displays.add(tracked);
        owner.ownDisplays.add(tracked);
        return tracked;
    }

    private void playDueSounds() {
        Iterator<ScheduledSound> it = sounds.iterator();
        while (it.hasNext()) {
            ScheduledSound s = it.next();
            if (s.dueTick() <= currentTick) {
                // Erst entfernen: Ein fehlerhafter Sound darf nicht in jedem Tick erneut werfen.
                it.remove();
                try {
                    playLayer(s.world(), s.position(), s.layer());
                } catch (RuntimeException e) {
                    logger.error("Sound " + s.layer().sound() + " konnte nicht abgespielt werden", e);
                }
            }
        }
    }

    private void playLayer(WorldRef world, Vec3 position, SoundStack.Layer layer) {
        float variation = layer.pitchVariation() == 0 ? 0
                : (float) ((random.nextDouble() * 2 - 1) * layer.pitchVariation());
        float pitch = Math.max(0.5f, Math.min(2f, layer.pitch() + variation));
        sink.sound(world, position, layer.sound(), layer.volume(), pitch);
    }

    private record ScheduledSound(long dueTick, WorldRef world, Vec3 position, SoundStack.Layer layer) {
    }

    /** Zählt das Display gegen das Budget und entfernt es höchstens einmal. */
    private final class TrackedDisplay implements DisplayHandle {
        private final DisplayHandle delegate;
        private boolean removed;

        TrackedDisplay(DisplayHandle delegate) {
            this.delegate = delegate;
        }

        @Override
        public void moveTo(Vec3 position, int ticks) {
            if (!removed) {
                delegate.moveTo(position, Math.max(0, ticks));
            }
        }

        @Override
        public void transform(DisplayTransform transform, int ticks) {
            if (!removed) {
                delegate.transform(transform, Math.max(0, ticks));
            }
        }

        @Override
        public void text(String legacyText) {
            if (!removed) {
                delegate.text(legacyText);
            }
        }

        @Override
        public void remove() {
            if (removed) {
                return;
            }
            removed = true;
            displays.remove(this);
            try {
                delegate.remove();
            } catch (RuntimeException e) {
                logger.error("Display konnte nicht entfernt werden", e);
            }
        }

        @Override
        public boolean isRemoved() {
            return removed;
        }
    }

    final class Running implements EffectHandle {
        final EffectTimeline timeline;
        final EffectCanvas canvas;
        final Supplier<Vec3> anchor;
        final List<TrackedDisplay> ownDisplays = new ArrayList<>();
        int age;
        volatile boolean cancelled;
        volatile boolean done;

        Running(EffectTimeline timeline, Supplier<Vec3> anchor, WorldRef world) {
            this.timeline = timeline;
            this.canvas = new EffectCanvas(EffectEngine.this, this, world);
            this.anchor = anchor;
        }

        void finish() {
            done = true;
            List.copyOf(ownDisplays).forEach(TrackedDisplay::remove);
            ownDisplays.clear();
        }

        @Override
        public void cancel() {
            cancelled = true;
        }

        @Override
        public boolean isDone() {
            return done;
        }
    }
}
