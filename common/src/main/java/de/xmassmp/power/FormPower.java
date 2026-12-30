package de.xmassmp.power;

import de.xmassmp.effect.DisplayHandle;
import de.xmassmp.effect.Easing;
import de.xmassmp.effect.EffectCanvas;
import de.xmassmp.effect.EffectHandle;
import de.xmassmp.effect.ParticleSpec;
import de.xmassmp.effect.Shapes;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.util.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Ultimate als Verwandlung: kurzes, unterbrechbares Aufladen in Bewegung, dann eine Kampfgestalt mit
 * veränderten Werten und verstärkter Waffe. Sie füllt die Primärkraft auf, verkürzt deren Cooldown und
 * verlängert sich mit jedem Sieg.
 */
abstract class FormPower extends Power {

    private static final int CHARGE = 20;
    private static final int LAST_TICKS = 40;

    /** Attribut-Änderung während der Verwandlung. */
    record Boost(String attribute, double amount, boolean multiply) {
    }

    /** Zustand einer laufenden Verwandlung. */
    final class Body implements PowerRuntime.Form {
        final Cast cast;
        final List<DisplayHandle> parts = new ArrayList<>();
        private final int limit;
        private int age;
        private int until;
        private long nextJump;
        /** Freier Speicher der Unterklasse, z. B. „war in der Luft“. */
        boolean flag;
        long timer;

        Body(Cast cast) {
            this.cast = cast;
            this.until = Math.max(60, cast.scaledSeconds("durationSeconds"));
            this.limit = until + cast.seconds("maxExtraSeconds");
        }

        @Override
        public String name() {
            return PowerInfo.byId(id()).name();
        }

        @Override
        public int ticksLeft() {
            return until - age;
        }

        @Override
        public void onKill() {
            until = Math.min(limit, until + cast.seconds("killExtraSeconds"));
            cast.self.heal(cast.number("killHealHearts") * 2);
            runtime.hud.flash(cast.player, "§e§lBLUTRAUSCH! §fVerwandlung verlängert");
            ParticleSpec dust = ParticleSpec.transition(cast.crystal.accentColor(), cast.crystal.color(), 1.6f);
            cast.play(timeline().sound(0, snd("item.totem.use", 0.6, 1.5, "entity.player.levelup", 1, 0.7))
                    .during(0, 10, Easing.EASE_OUT, (c, p, f) ->
                            c.particles(dust, Shapes.offset(Shapes.ring(2.2 - 1.8 * p, 24, f * 0.3), up(0.2 + 1.8 * p)))).build(),
                    cast.player::position);
        }

        @Override
        public boolean canAirJump() {
            return flies();
        }

        @Override
        public boolean airJump() {
            if (!flies() || runtime.now() < nextJump || runtime.isRooted(cast.self)) {
                return false;
            }
            nextJump = runtime.now() + 14;
            Vec3 look = cast.player.lookDirection();
            cast.self.setVelocity(new Vec3(look.x() * 0.9, 0.62 + Math.max(0, look.y()) * 0.4, look.z() * 0.9));
            cast.self.resetFall();
            onFlap(this);
            return true;
        }
    }

    FormPower(PowerRuntime runtime, String id) {
        super(runtime, id, 3);
    }

    /** Aufladen: Bild rund um den laufenden Anwender, {@code p} geht von 0 bis 1. */
    abstract void gather(Cast cast, EffectCanvas c, double p, int f);

    /** Moment der Verwandlung. */
    abstract void transform(Body body);

    abstract List<Boost> boosts();

    /** Jeder Tick der Verwandlung. */
    abstract void live(Body body, EffectCanvas c, int f);

    /** Nahkampftreffer in der Gestalt; der Zusatzschaden ist schon verteilt. */
    abstract void strike(Body body, LivingHandle target, int count);

    /** Abschluss, wenn die Zeit abläuft (nicht bei Tod oder Abbruch). */
    abstract void finale(Body body);

    /** Kann die Gestalt in der Luft springen? */
    boolean flies() {
        return false;
    }

    void onFlap(Body body) {
    }

    @Override
    final void cast(Cast cast) {
        cast.interruptibleFor(CHARGE);
        cast.play(timeline().during(0, CHARGE, Easing.EASE_IN, (c, p, f) -> gather(cast, c, p, f))
                .at(CHARGE, c -> begin(cast)).build(), cast.player::position);
    }

    private void begin(Cast cast) {
        Body body = new Body(cast);
        runtime.enterForm(cast, body);
        runtime.arm(cast, new PowerRuntime.Weapon(cast.number("bonusHearts"), (target, count) -> strike(body, target, count)));
        String key = crystalId() + "_form";
        for (Boost boost : boosts()) {
            cast.self.modify(boost.attribute(), key, boost.amount(), boost.multiply());
            cast.onEnd(() -> cast.self.unmodify(boost.attribute(), key));
        }
        if (flies()) {
            cast.onEnd(() -> runtime.host.setAirJump(cast.player.uuid(), false));
        }
        cast.self.addEffect("minecraft:absorption", body.limit, Math.max(0, (int) cast.number("absorptionLevel") - 1), false);
        cast.onEnd(() -> cast.self.removeEffect("minecraft:absorption"));
        transform(body);

        EffectHandle[] life = new EffectHandle[1];
        life[0] = cast.play(timeline().during(0, body.limit + 1, (c, p, f) -> {
            body.age = f;
            if (f >= body.until) {
                body.parts.forEach(DisplayHandle::remove);
                life[0].cancel();
                finale(body);
                runtime.disarm(cast);
                return;
            }
            if (flies() && f % 4 == 0 && runtime.now() >= body.nextJump) {
                runtime.host.setAirJump(cast.player.uuid(), true);
            }
            runtime.preventFall(cast.player.uuid(), 60);
            live(body, c, f);
            int left = body.until - f;
            if (left <= LAST_TICKS && left % 10 == 0) {
                c.sound(snd("block.note_block.basedrum", 1, 0.8 + 0.1 * (LAST_TICKS - left) / 10));
            }
        }).build(), cast.player::position);
    }

    /** Schulterhoher Punkt neben dem Körper; {@code side} −1 links, 1 rechts. */
    static Vec3 beside(Cast cast, double side, double ahead, double height) {
        Vec3 heading = cast.heading();
        return cast.player.position().add(heading.cross(Vec3.UP).scale(side)).add(heading.scale(ahead)).add(0, height, 0);
    }

    /** Schadet allen Gegnern um {@code center} außer dem schon getroffenen. */
    static void splash(Cast cast, Vec3 center, double radius, double hearts, LivingHandle except, Consumer<LivingHandle> extra) {
        for (LivingHandle foe : cast.foes(center, radius)) {
            if (except == null || !foe.uuid().equals(except.uuid())) {
                cast.hurt(foe, hearts);
                extra.accept(foe);
            }
        }
    }
}
