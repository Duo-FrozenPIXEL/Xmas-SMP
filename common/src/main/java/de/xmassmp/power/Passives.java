package de.xmassmp.power;

import de.xmassmp.ability.AbilityContext;
import de.xmassmp.ability.PassiveAbility;
import de.xmassmp.ability.PassiveService;
import de.xmassmp.effect.Easing;
import de.xmassmp.effect.ParticleSpec;
import de.xmassmp.effect.Shapes;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.platform.PlayerHandle;
import de.xmassmp.util.Rgb;
import de.xmassmp.util.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.random.RandomGenerator;

/** Alle zehn Passiven: dauerhafte Effekte und Reaktionen auf Treffer, Abbau und Doppelsprung. */
public final class Passives {

    private static final String KNOCKBACK = "minecraft:knockback_resistance";
    private static final Set<String> LIVING_GROUND = Set.of("minecraft:grass_block", "minecraft:moss_block",
            "minecraft:pale_moss_block", "minecraft:moss_carpet", "minecraft:podzol", "minecraft:mycelium",
            "minecraft:rooted_dirt", "minecraft:mud", "minecraft:muddy_mangrove_roots", "minecraft:mangrove_roots");
    private static final Set<String> MINING_MARKERS = Set.of("stone", "ore", "deepslate", "andesite", "diorite", "granite",
            "tuff", "basalt", "netherrack", "calcite", "ancient_debris", "obsidian", "terracotta", "raw_");

    private final PowerRuntime runtime;
    private final PassiveService service;
    private final RandomGenerator random;
    private final Map<String, Long> burned = new HashMap<>();
    private final Map<UUID, Long> jumpReady = new HashMap<>();
    private final Map<UUID, Long> sneakingSince = new HashMap<>();

    public Passives(PowerRuntime runtime, PassiveService service, RandomGenerator random) {
        this.runtime = runtime;
        this.service = service;
        this.random = random;
    }

    @FunctionalInterface
    private interface Tick {
        void run(PlayerHandle player, LivingHandle self);
    }

    private record Simple(String id, int requiredTier, int tickInterval, Tick onTick, Tick onStop, PowerRuntime runtime)
            implements PassiveAbility {
        @Override
        public String crystalId() {
            return id.substring(0, id.indexOf('.'));
        }

        @Override
        public void tick(AbilityContext context) {
            onTick.run(context.player(), runtime.host.living(context.player()));
        }

        @Override
        public void stop(PlayerHandle player) {
            onStop.run(player, runtime.host.living(player));
        }
    }

    List<PassiveAbility> create() {
        return List.of(
                effect("fire.ember_heart", 1, "minecraft:fire_resistance"),
                passive("fire.ember_blade", 2, 200, (p, s) -> burned.values().removeIf(t -> t <= runtime.now()), (p, s) -> { }),
                passive("earth.steadfast", 1, 100,
                        (p, s) -> s.modify(KNOCKBACK, "steadfast", number("earth.steadfast", "knockbackResistance"), false),
                        (p, s) -> s.unmodify(KNOCKBACK, "steadfast")),
                passive("earth.miners_blood", 2, 200, (p, s) -> { }, (p, s) -> { }),
                passive("wind.featherfall", 1, 200, (p, s) -> { }, (p, s) -> { }),
                passive("wind.double_jump", 2, 2, this::armDoubleJump, (p, s) -> {
                    runtime.host.setAirJump(p.uuid(), false);
                    jumpReady.remove(p.uuid());
                }),
                effect("shadow.night_eye", 1, "minecraft:night_vision"),
                passive("shadow.cloak", 2, 10, this::cloak, (p, s) -> sneakingSince.remove(p.uuid())),
                passive("nature.root_strength", 1, 50, this::rootStrength, (p, s) -> { }),
                effect("nature.rich_harvest", 2, "minecraft:luck"));
    }

    private PassiveAbility passive(String id, int tier, int interval, Tick tick, Tick stop) {
        return new Simple(id, tier, interval, tick, stop, runtime);
    }

    /** Dauerhafter Statuseffekt; lang genug, dass die Nachtsicht beim Auffrischen nie flackert. */
    private PassiveAbility effect(String id, int tier, String effect) {
        return passive(id, tier, 60, (p, s) -> s.addEffect(effect, 400, 0, false), (p, s) -> s.removeEffect(effect));
    }

    private double number(String id, String key) {
        return runtime.config.get().number(id, key);
    }

    // ------------------------------------------------------------------ Reaktionen

    /** Glutklinge. */
    public void onMeleeHit(PlayerHandle attacker, LivingHandle target) {
        String id = "fire.ember_blade";
        if (!service.isActive(attacker.uuid(), id)) {
            return;
        }
        String pair = attacker.uuid() + "/" + target.uuid();
        if (burned.getOrDefault(pair, 0L) > runtime.now()) {
            return;
        }
        burned.put(pair, runtime.now() + Math.round(number(id, "perTargetCooldownSeconds") * 20));
        target.ignite((int) Math.round(number(id, "burnSeconds") * 20));
        runtime.effects.play(Power.timeline().sound(0, Power.snd("item.flintandsteel.use", 0.8, 0.8))
                .at(0, c -> {
                    c.particle(Power.p("flame", 14, 0.25, 0.06), Vec3.ZERO);
                    c.particle(Power.p("lava", 2, 0.2, 0), Vec3.ZERO);
                }).build(), target.world(), target.center());
    }

    /** Federleicht. */
    public boolean ignoresFall(PlayerHandle player) {
        return service.isActive(player.uuid(), "wind.featherfall");
    }

    /**
     * Bergmannsblut und Reiche Ernte.
     *
     * @param matureCrop der Block war eine ausgewachsene Feldfrucht
     * @return {@code true}, wenn die Ernte doppelt fallen soll
     */
    public boolean onBlockBroken(PlayerHandle player, String blockId, Vec3 position, boolean matureCrop) {
        String blood = "earth.miners_blood";
        if (service.isActive(player.uuid(), blood) && MINING_MARKERS.stream().anyMatch(blockId::contains)) {
            runtime.host.living(player).addEffect("minecraft:haste", (int) Math.round(number(blood, "durationSeconds") * 20),
                    Math.max(0, (int) number(blood, "hasteLevel") - 1), false);
        }
        String harvest = "nature.rich_harvest";
        if (!matureCrop || !service.isActive(player.uuid(), harvest)
                || random.nextDouble() >= number(harvest, "doubleHarvestChance")) {
            return false;
        }
        runtime.effects.play(Power.timeline().sound(0, Power.snd("block.amethyst_block.chime", 1, 1.4, "block.crop.break", 1, 1.2))
                .during(0, 10, Easing.EASE_OUT, (c, p, f) -> c.particles(ParticleSpec.dust(Rgb.hex("#FFF2A8"), 0.8f),
                        Shapes.offset(Shapes.ring(0.2 + 0.5 * p, 8, f * 0.3), Power.up(0.2 + p)))).build(), player.world(), position);
        return true;
    }

    /** @return {@code true}, wenn der Doppelsprung ausgeführt wurde */
    public boolean onAirJump(PlayerHandle player) {
        String id = "wind.double_jump";
        LivingHandle self = runtime.host.living(player);
        if (!service.isActive(player.uuid(), id) || jumpReady.getOrDefault(player.uuid(), 0L) > runtime.now()
                || runtime.isRooted(self)) {
            return false;
        }
        jumpReady.put(player.uuid(), runtime.now() + Math.round(number(id, "cooldownSeconds") * 20));
        runtime.host.setAirJump(player.uuid(), false);
        Vec3 look = player.lookDirection();
        self.setVelocity(new Vec3(look.x() * 0.35, number(id, "power"), look.z() * 0.35));
        self.resetFall();
        runtime.effects.play(Power.timeline().sound(0, Power.snd("entity.breeze.jump", 0.9, 1.4, "entity.phantom.flap", 0.6, 1.5))
                .during(0, 7, Easing.EASE_OUT, (c, p, f) -> {
                    if (f == 0) {
                        c.particle(Power.p("gust"), Vec3.ZERO);
                    }
                    c.particles(Power.p("cloud").speed(0.01), Shapes.ring(0.3 + 1.1 * p, 14, 0));
                    c.particles(ParticleSpec.dust(Rgb.hex("#9FD8FF"), 1f), Shapes.ring(0.2 + 0.8 * p, 12, 0.3));
                }).build(), player.world(), player.position());
        return true;
    }

    // ------------------------------------------------------------------ Laufende Passive

    private void armDoubleJump(PlayerHandle player, LivingHandle self) {
        if (jumpReady.getOrDefault(player.uuid(), 0L) <= runtime.now()) {
            runtime.host.setAirJump(player.uuid(), true);
        }
    }

    private void cloak(PlayerHandle player, LivingHandle self) {
        String id = "shadow.cloak";
        boolean dark = runtime.host.light(player.world(), player.position()) <= number(id, "maxLightLevel")
                || runtime.inZone(ShadowPowers.DARK_ZONE, player.world(), player.position());
        if (!player.isSneaking() || !dark || runtime.ticksSinceCombat(player.uuid()) < number(id, "lockoutSeconds") * 20) {
            sneakingSince.remove(player.uuid());
            return;
        }
        long since = sneakingSince.computeIfAbsent(player.uuid(), k -> runtime.now());
        long needed = Math.round(number(id, "sneakSeconds") * 20);
        long waited = runtime.now() - since;
        if (waited >= needed) {
            self.addEffect("minecraft:invisibility", 30, 0, false);
            if (waited < needed + 10) {
                runtime.effects.play(Power.timeline().sound(0, Power.snd("block.sculk.spread", 0.7, 0.7))
                        .at(0, c -> c.particle(Power.p("smoke", 18, 0.3, 0.02), Power.up(0.9))).build(), player.world(), player.position());
            }
        }
    }

    private void rootStrength(PlayerHandle player, LivingHandle self) {
        String below = runtime.host.blockAt(player.world(), player.position().add(0, -0.3, 0));
        if (!self.isOnGround() || !(LIVING_GROUND.contains(below) || below.endsWith("_leaves"))
                || runtime.ticksSinceCombat(player.uuid()) < number("nature.root_strength", "combatLockSeconds") * 20
                || !self.canHeal()) {
            return;
        }
        self.heal(1);
        runtime.effects.play(Power.timeline().during(0, 10, Easing.EASE_OUT, (c, p, f) ->
                        c.particles(ParticleSpec.dust(Rgb.hex("#3FD45A"), 0.8f), Shapes.offset(Shapes.ring(0.6 - 0.3 * p, 5, f * 0.5), Power.up(0.1 + 1.2 * p))))
                .build(), player.world(), player::position);
    }
}
