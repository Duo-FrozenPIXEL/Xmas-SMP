package de.xmassmp.platform;

import de.xmassmp.util.Vec3;

import java.util.List;
import java.util.UUID;

/** Siehe {@link CombatHost#unsupported()}. */
final class NoCombatHost implements CombatHost {

    static final NoCombatHost INSTANCE = new NoCombatHost();

    private record Passive(PlayerHandle player) implements LivingHandle {
        @Override public UUID uuid() { return player.uuid(); }
        @Override public String name() { return player.name(); }
        @Override public boolean isPlayer() { return true; }
        @Override public WorldRef world() { return player.world(); }
        @Override public Vec3 position() { return player.position(); }
        @Override public double height() { return 1.8; }
        @Override public boolean isAlive() { return player.isAlive(); }
        @Override public boolean isOnGround() { return true; }
        @Override public boolean isInWater() { return false; }
        @Override public boolean isSneaking() { return player.isSneaking(); }
        @Override public boolean isInvisible() { return false; }
        @Override public boolean damage(PlayerHandle attacker, double points) { return false; }
        @Override public void heal(double points) { }
        @Override public void push(Vec3 velocity) { }
        @Override public void setVelocity(Vec3 velocity) { }
        @Override public void resetFall() { }
        @Override public void teleport(Vec3 position, Vec3 lookAt) { }
        @Override public void addEffect(String effectId, int ticks, int amplifier, boolean particles) { }
        @Override public void removeEffect(String effectId) { }
        @Override public void ignite(int ticks) { }
        @Override public void modify(String attribute, String key, double amount, boolean multiply) { }
        @Override public void unmodify(String attribute, String key) { }
    }

    @Override
    public LivingHandle living(PlayerHandle player) {
        return new Passive(player);
    }

    @Override
    public List<LivingHandle> targets(PlayerHandle caster, WorldRef world, Vec3 center, double radius,
                                      boolean passiveMobs) {
        return List.of();
    }

    @Override
    public List<LivingHandle> allies(PlayerHandle caster, WorldRef world, Vec3 center, double radius) {
        return List.of(living(caster));
    }

    @Override
    public boolean clearPath(WorldRef world, Vec3 from, Vec3 to) {
        return true;
    }

    @Override
    public BlockHit raycast(WorldRef world, Vec3 from, Vec3 direction, double range) {
        return new BlockHit(from.add(direction.scale(range)), false);
    }

    @Override
    public double groundY(WorldRef world, Vec3 pos, int up, int down) {
        return Double.NaN;
    }

    @Override
    public boolean canStand(WorldRef world, Vec3 pos) {
        return true;
    }

    @Override
    public int light(WorldRef world, Vec3 pos) {
        return 15;
    }

    @Override
    public String blockAt(WorldRef world, Vec3 pos) {
        return "minecraft:air";
    }

    @Override
    public boolean isProtected(PlayerHandle player, WorldRef world, Vec3 pos) {
        return false;
    }

    @Override
    public void setAirJump(UUID player, boolean allowed) {
    }
}
