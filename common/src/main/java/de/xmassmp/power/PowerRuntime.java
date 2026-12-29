package de.xmassmp.power;

import de.xmassmp.ability.AbilityContext;
import de.xmassmp.config.XmasConfig;
import de.xmassmp.crystal.Crystal;
import de.xmassmp.effect.EffectEngine;
import de.xmassmp.hud.HudService;
import de.xmassmp.platform.CombatHost;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.platform.Platform;
import de.xmassmp.platform.PlayerHandle;
import de.xmassmp.platform.WorldRef;
import de.xmassmp.player.PlayerData;
import de.xmassmp.player.PlayerDataStore;
import de.xmassmp.player.PlayerListener;
import de.xmassmp.util.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Laufzeit aller Kristall-Kräfte: laufende {@link Cast Anwendungen}, Zweit-Auslösung („Nachsetzen“),
 * Fesseln, Schutz gegen Dauer-Kontrolle, Schilde, Elementar-Zonen und das Unterbrechen von Ultimates.
 */
public final class PowerRuntime implements PlayerListener {

    private static final int TICKS_PER_SECOND = 20;
    private static final String ROOT_KEY = "root";

    /** Zweite Auslösung derselben Taste, solange sie offen ist – unabhängig vom Cooldown. */
    private static final class Recast {
        final long until;
        final BooleanSupplier action;
        int uses;

        Recast(long until, int uses, BooleanSupplier action) {
            this.until = until;
            this.uses = uses;
            this.action = action;
        }
    }

    private record Ambush(long until, double hearts, Consumer<LivingHandle> onHit) {
    }

    private record Rooted(LivingHandle target, long until) {
    }

    private record Control(long tick, int count) {
    }

    /** Gebiet, das mit anderen Kräften reagiert (z. B. facht ein Glutfeld einen Tornado an). */
    public record Zone(String element, WorldRef world, Vec3 center, double radius, long until) {
    }

    final Platform platform;
    final CombatHost host;
    final EffectEngine effects;
    final HudService hud;
    final Supplier<XmasConfig> config;
    private final PlayerDataStore players;
    private final LongSupplier clockMillis;
    /** Ultimate je Kristall-ID, für die Sperre nach dem Respawn. */
    private final Map<String, String> ultimates = new HashMap<>();

    private final List<Cast> casts = new ArrayList<>();
    private final Map<UUID, Map<String, Recast>> recasts = new HashMap<>();
    private final Map<UUID, Ambush> ambushes = new HashMap<>();
    private final Map<UUID, Rooted> rooted = new HashMap<>();
    private final Map<UUID, Control> controls = new HashMap<>();
    private final Map<UUID, Long> noFall = new HashMap<>();
    private final Map<UUID, Predicate<LivingHandle>> shields = new HashMap<>();
    private final Map<UUID, Long> combat = new HashMap<>();
    private final List<Zone> zones = new ArrayList<>();
    private long tick;

    public PowerRuntime(Platform platform, EffectEngine effects, HudService hud, Supplier<XmasConfig> config,
                        PlayerDataStore players, LongSupplier clockMillis) {
        this.platform = platform;
        this.host = platform.combatHost();
        this.effects = effects;
        this.hud = hud;
        this.config = config;
        this.players = players;
        this.clockMillis = clockMillis;
    }

    void registerUltimate(String crystalId, String abilityId) {
        ultimates.put(crystalId, abilityId);
    }

    double common(String key) {
        return config.get().number(XmasConfig.COMMON, key);
    }

    long now() {
        return tick;
    }

    // ------------------------------------------------------------------ Ablauf

    /** Einmal pro Server-Tick, nach der Effekt-Engine. */
    public void tick(long ticks) {
        this.tick = ticks;
        for (Cast cast : List.copyOf(casts)) {
            if (cast.isDone()) {
                casts.remove(cast);
                cast.finish();
            }
        }
        recasts.values().removeIf(map -> {
            map.values().removeIf(r -> r.until <= tick);
            return map.isEmpty();
        });
        Iterator<Rooted> it = rooted.values().iterator();
        while (it.hasNext()) {
            Rooted entry = it.next();
            if (entry.until() <= tick || !entry.target().isAlive()) {
                it.remove();
                unroot(entry.target());
            }
        }
        zones.removeIf(zone -> zone.until() <= tick);
        if (ticks % 200 == 0) {
            noFall.values().removeIf(until -> until <= tick);
            combat.values().removeIf(since -> tick - since > 1200);
            controls.values().removeIf(c -> tick - c.tick() > 1200);
            ambushes.values().removeIf(a -> a.until() <= tick);
        }
    }

    Cast begin(AbilityContext context, String abilityId) {
        Cast cast = new Cast(this, context, abilityId);
        casts.add(cast);
        return cast;
    }

    /** Bricht alle laufenden Kräfte eines Spielers ab. */
    public void cancelAll(UUID player) {
        for (Cast cast : List.copyOf(casts)) {
            if (cast.player.uuid().equals(player)) {
                casts.remove(cast);
                cast.cancel();
            }
        }
        recasts.remove(player);
        ambushes.remove(player);
        shields.remove(player);
    }

    /** Beim Stoppen des Servers. */
    public void shutdown() {
        for (Cast cast : List.copyOf(casts)) {
            cast.cancel();
        }
        casts.clear();
        rooted.values().forEach(r -> unroot(r.target()));
        rooted.clear();
    }

    public int activeCasts() {
        return casts.size();
    }

    // ------------------------------------------------------------------ Nachsetzen

    void openRecast(UUID player, String abilityId, int ticks, int uses, BooleanSupplier action) {
        recasts.computeIfAbsent(player, k -> new HashMap<>()).put(abilityId, new Recast(tick + ticks, uses, action));
    }

    void closeRecast(UUID player, String abilityId) {
        Map<String, Recast> map = recasts.get(player);
        if (map != null) {
            map.remove(abilityId);
        }
    }

    /** Kann der Spieler die Kraft gerade ein zweites Mal auslösen? Für das HUD. */
    public boolean canRecast(UUID player, String abilityId) {
        Recast recast = recasts.getOrDefault(player, Map.of()).get(abilityId);
        return recast != null && recast.until > tick;
    }

    /** @return {@code true}, wenn der Tastendruck verbraucht wurde */
    public boolean tryRecast(UUID player, String abilityId) {
        if (!canRecast(player, abilityId)) {
            return false;
        }
        Map<String, Recast> map = recasts.get(player);
        Recast recast = map.get(abilityId);
        // Erst abmelden: Die Aktion darf selbst ein neues Nachsetzen öffnen.
        if (--recast.uses <= 0) {
            map.remove(abilityId);
        }
        if (!recast.action.getAsBoolean()) {
            recast.uses++;
            map.putIfAbsent(abilityId, recast);
        }
        return true;
    }

    // ------------------------------------------------------------------ Regeln

    /**
     * Kontroll-Effekte (Fesseln, Hochreißen, Verlangsamen) schwächen sich ab, wenn dasselbe Ziel kurz
     * hintereinander getroffen wird: volle Dauer, halbe Dauer, dann gar nicht mehr.
     *
     * @return erlaubte Dauer in Ticks, 0 = Ziel ist gerade immun
     */
    int control(LivingHandle target, int ticks) {
        long window = Math.round(common("controlWindowSeconds") * TICKS_PER_SECOND);
        Control last = controls.get(target.uuid());
        int count = last != null && tick - last.tick() < window ? last.count() : 0;
        if (count >= 2) {
            return 0;
        }
        controls.put(target.uuid(), new Control(tick, count + 1));
        return count == 0 ? ticks : ticks / 2;
    }

    /** Hält ein Ziel am Boden fest; Umsehen und Kämpfen bleiben möglich. Dauer ist schon abgeschwächt. */
    void root(LivingHandle target, int ticks) {
        if (ticks <= 0) {
            return;
        }
        rooted.put(target.uuid(), new Rooted(target, tick + ticks));
        target.modify("minecraft:movement_speed", ROOT_KEY, -1, true);
        target.modify("minecraft:jump_strength", ROOT_KEY, -1, true);
        target.setVelocity(new Vec3(0, -0.2, 0));
    }

    boolean isRooted(LivingHandle target) {
        return rooted.containsKey(target.uuid());
    }

    private static void unroot(LivingHandle target) {
        target.unmodify("minecraft:movement_speed", ROOT_KEY);
        target.unmodify("minecraft:jump_strength", ROOT_KEY);
    }

    void preventFall(UUID player, int ticks) {
        noFall.merge(player, tick + ticks, Math::max);
    }

    /** @param block bekommt den Angreifer und liefert {@code true}, wenn der Schlag geschluckt wird */
    void shield(UUID player, Predicate<LivingHandle> block) {
        shields.put(player, block);
    }

    void unshield(UUID player, Predicate<LivingHandle> block) {
        shields.remove(player, block);
    }

    void ambush(UUID player, int ticks, double hearts, Consumer<LivingHandle> onHit) {
        ambushes.put(player, new Ambush(tick + ticks, hearts, onHit));
    }

    boolean hasAmbush(UUID player) {
        Ambush ambush = ambushes.get(player);
        return ambush != null && ambush.until() > tick;
    }

    void addZone(String element, WorldRef world, Vec3 center, double radius, int ticks) {
        zones.add(new Zone(element, world, center, radius, tick + ticks));
    }

    boolean inZone(String element, WorldRef world, Vec3 position) {
        return zones.stream().anyMatch(z -> z.element().equals(element) && z.world().equals(world)
                && z.center().subtract(position).length() <= z.radius());
    }

    /** Ticks seit dem letzten Schaden durch oder an einem Spieler; sehr groß, wenn lange nichts war. */
    long ticksSinceCombat(UUID player) {
        Long last = combat.get(player);
        return last == null ? Long.MAX_VALUE : tick - last;
    }

    /** Setzt den Cooldown einer Kraft auf einen Bruchteil der Restzeit. */
    void scaleCooldown(PlayerData data, String abilityId, double factor) {
        long now = clockMillis.getAsLong();
        long left = data.remainingCooldownMillis(abilityId, now);
        data.setCooldownUntil(abilityId, now + Math.round(left * factor));
    }

    void warnNearby(Cast cast, String title) {
        double range = common("ultimateWarningRange");
        Crystal crystal = cast.crystal;
        for (PlayerHandle other : platform.onlinePlayers()) {
            if (!other.uuid().equals(cast.player.uuid()) && other.world().equals(cast.world)
                    && other.position().subtract(cast.origin).length() <= range) {
                hud.flash(other, "§" + crystal.chatColor() + "§l⚠ " + cast.player.name() + " entfesselt " + title + "!");
            }
        }
        cast.player.showTitle("§" + crystal.chatColor() + "§l" + title, "", 2, 25, 10);
    }

    // ------------------------------------------------------------------ Meldungen vom Adapter

    /** Nahkampftreffer eines Spielers (nicht durch Kräfte). */
    public void onMeleeHit(PlayerHandle attacker, LivingHandle target) {
        combat.put(attacker.uuid(), tick);
        Ambush ambush = ambushes.remove(attacker.uuid());
        if (ambush != null && ambush.until() > tick && target.isAlive()) {
            target.damage(attacker, ambush.hearts() * 2);
            ambush.onHit().accept(target);
        }
    }

    /**
     * Vor jedem Schaden an einem Spieler.
     *
     * @param attacker verursachendes Lebewesen oder {@code null}
     * @param fall     Fallschaden
     * @return {@code false}, um den Schaden ganz zu verhindern
     */
    public boolean allowDamage(PlayerHandle victim, LivingHandle attacker, boolean fall) {
        if (fall) {
            return noFall.getOrDefault(victim.uuid(), 0L) <= tick;
        }
        Predicate<LivingHandle> shield = shields.get(victim.uuid());
        return attacker == null || shield == null || attacker.uuid().equals(victim.uuid()) || !shield.test(attacker);
    }

    @Override
    public void onDamaged(PlayerHandle victim, PlayerHandle attacker, double points) {
        if (attacker == null) {
            return;
        }
        combat.put(victim.uuid(), tick);
        combat.put(attacker.uuid(), tick);
        for (Cast cast : List.copyOf(casts)) {
            if (cast.player.uuid().equals(victim.uuid())
                    && cast.absorbInterrupt(points, common("ultimateInterruptHearts") * 2)) {
                casts.remove(cast);
                cast.cancel();
                scaleCooldown(cast.context.data(), cast.id, common("ultimateInterruptCooldownFactor"));
                hud.flash(victim, "§c✖ Deine Ultimate wurde unterbrochen!");
                hud.flash(attacker, "§aDu hast die Ultimate von " + victim.name() + " unterbrochen!");
            }
        }
    }

    @Override
    public void onDeath(PlayerHandle victim, PlayerHandle killer) {
        cancelAll(victim.uuid());
        rooted.remove(victim.uuid());
    }

    @Override
    public void onRespawn(PlayerHandle player) {
        lockUltimate(player);
    }

    @Override
    public void onJoin(PlayerHandle player) {
        lockUltimate(player);
    }

    @Override
    public void onQuit(UUID uuid) {
        cancelAll(uuid);
        Rooted entry = rooted.remove(uuid);
        if (entry != null) {
            unroot(entry.target());
        }
        noFall.remove(uuid);
        combat.remove(uuid);
    }

    /** Kein Ultimate-Überfall direkt nach dem Einstieg. */
    private void lockUltimate(PlayerHandle player) {
        PlayerData data = players.get(player.uuid());
        String ultimate = ultimates.get(data.crystalId());
        long lock = Math.round(common("ultimateLockAfterRespawnSeconds") * 1000);
        long now = clockMillis.getAsLong();
        if (ultimate != null && data.tier() >= 2 && data.remainingCooldownMillis(ultimate, now) < lock) {
            data.setCooldownUntil(ultimate, now + lock);
        }
    }
}
