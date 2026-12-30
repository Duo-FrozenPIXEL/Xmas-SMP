package de.xmassmp.power;

import de.xmassmp.TestPlatform.FakePlayer;
import de.xmassmp.platform.CombatHost;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.platform.PlayerHandle;
import de.xmassmp.platform.WorldRef;
import de.xmassmp.util.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/** Flacher Kampfplatz (Boden y = 64) mit Attrappen und einfacher Physik. */
final class Arena implements CombatHost {

    static final double FLOOR = 64;

    final Map<UUID, Dummy> bodies = new HashMap<>();
    final Set<UUID> airJump = new HashSet<>();
    boolean spawnProtected;
    int light = 15;
    String ground = "minecraft:grass_block";

    /** Lebewesen mit protokolliertem Schaden. */
    static final class Dummy implements LivingHandle {
        final UUID uuid;
        final FakePlayer player;
        Vec3 position;
        Vec3 velocity = Vec3.ZERO;
        double damage;
        double healed;
        double health = 1;
        /** Läuft jeden Tick um diesen Weg davon. */
        Vec3 flee = Vec3.ZERO;
        int burning;
        final Map<String, Integer> effects = new HashMap<>();
        final Map<String, Double> modifiers = new TreeMap<>();

        Dummy(FakePlayer player, Vec3 position) {
            this.uuid = player != null ? player.uuid() : UUID.randomUUID();
            this.player = player;
            this.position = position;
        }

        void step() {
            // Wie im Spiel: 1 Punkt Feuerschaden pro Sekunde.
            if (burning > 0 && burning-- % 20 == 0) {
                damage += 1;
            }
            Vec3 next = position().add(velocity).add(flee);
            boolean floor = next.y() <= FLOOR;
            move(new Vec3(next.x(), Math.max(FLOOR, next.y()), next.z()));
            velocity = new Vec3(velocity.x() * 0.8, floor ? 0 : (velocity.y() - 0.08) * 0.98, velocity.z() * 0.8);
        }

        private void move(Vec3 to) {
            position = to;
            if (player != null) {
                player.position = to;
            }
        }

        @Override public UUID uuid() { return uuid; }
        @Override public String name() { return player != null ? player.name() : "Dummy"; }
        @Override public boolean isPlayer() { return player != null; }
        @Override public WorldRef world() { return de.xmassmp.TestPlatform.WORLD; }
        @Override public Vec3 position() { return player != null ? player.position : position; }
        @Override public double height() { return 1.8; }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isOnGround() { return position().y() <= FLOOR + 0.01; }
        @Override public boolean isInWater() { return false; }
        @Override public boolean isSneaking() { return false; }
        @Override public boolean isInvisible() { return effects.containsKey("minecraft:invisibility"); }
        @Override public boolean damage(PlayerHandle attacker, double points) { damage += points; return true; }
        @Override public double healthFraction() { return health; }
        @Override public void heal(double points) { healed += points; }
        @Override public void push(Vec3 v) { velocity = velocity.add(v); }
        @Override public void setVelocity(Vec3 v) { velocity = v; }
        @Override public void resetFall() { }
        @Override public void teleport(Vec3 to, Vec3 lookAt) { move(to); }
        @Override public void addEffect(String id, int ticks, int amplifier, boolean particles) { effects.put(id, ticks); }
        @Override public void removeEffect(String id) { effects.remove(id); }
        @Override public void ignite(int ticks) { burning = Math.max(burning, ticks); }
        @Override public void modify(String attribute, String key, double amount, boolean multiply) { modifiers.put(attribute + "/" + key, amount); }
        @Override public void unmodify(String attribute, String key) { modifiers.remove(attribute + "/" + key); }
    }

    Dummy add(double x, double z) {
        Dummy dummy = new Dummy(null, new Vec3(x, FLOOR, z));
        bodies.put(dummy.uuid, dummy);
        return dummy;
    }

    void step() {
        bodies.values().forEach(Dummy::step);
    }

    @Override
    public Dummy living(PlayerHandle player) {
        return bodies.computeIfAbsent(player.uuid(), id -> new Dummy((FakePlayer) player, player.position()));
    }

    @Override
    public List<LivingHandle> targets(PlayerHandle caster, WorldRef world, Vec3 center, double radius, boolean passiveMobs) {
        List<LivingHandle> out = new ArrayList<>();
        for (Dummy body : bodies.values()) {
            if (!body.uuid.equals(caster.uuid()) && body.center().subtract(center).length() <= radius + 0.9) {
                out.add(body);
            }
        }
        return out;
    }

    @Override
    public List<LivingHandle> allies(PlayerHandle caster, WorldRef world, Vec3 center, double radius) {
        return List.of(living(caster));
    }

    @Override public boolean clearPath(WorldRef world, Vec3 from, Vec3 to) { return true; }

    @Override
    public BlockHit raycast(WorldRef world, Vec3 from, Vec3 direction, double range) {
        double t = direction.y() < 0 ? (FLOOR - from.y()) / direction.y() : Double.MAX_VALUE;
        return t >= 0 && t <= range ? new BlockHit(from.add(direction.scale(t)), true)
                : new BlockHit(from.add(direction.scale(range)), false);
    }

    @Override
    public double groundY(WorldRef world, Vec3 pos, int up, int down) {
        return FLOOR <= pos.y() + up && FLOOR >= pos.y() - down ? FLOOR : Double.NaN;
    }

    @Override public boolean canStand(WorldRef world, Vec3 pos) { return pos.y() >= FLOOR; }
    @Override public int light(WorldRef world, Vec3 pos) { return light; }
    @Override public String blockAt(WorldRef world, Vec3 pos) { return pos.y() < FLOOR ? ground : "minecraft:air"; }
    @Override public boolean isProtected(PlayerHandle player, WorldRef world, Vec3 pos) { return spawnProtected; }

    @Override
    public void setAirJump(UUID player, boolean allowed) {
        if (allowed) {
            airJump.add(player);
        } else {
            airJump.remove(player);
        }
    }
}
