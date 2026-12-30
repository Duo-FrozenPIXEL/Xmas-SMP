package de.xmassmp.fabric;

import de.xmassmp.XmasCore;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.platform.PlayerHandle;
import de.xmassmp.platform.WorldRef;
import de.xmassmp.util.Vec3;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** {@link LivingHandle} für ein Minecraft-Lebewesen. Kurzlebig: nach Respawn oder Neuladen neu holen. */
final class FabricLiving implements LivingHandle {

    /** Schaden der Kristall-Kräfte ({@code data/xmassmp/damage_type/crystal.json}). */
    static final ResourceKey<DamageType> CRYSTAL_DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE,
            Identifier.fromNamespaceAndPath(XmasCore.MOD_ID, "crystal"));

    private final LivingEntity entity;

    FabricLiving(LivingEntity entity) {
        this.entity = entity;
    }

    @Override
    public UUID uuid() {
        return entity.getUUID();
    }

    @Override
    public String name() {
        return entity.getName().getString();
    }

    @Override
    public boolean isPlayer() {
        return entity instanceof Player;
    }

    @Override
    public WorldRef world() {
        return FabricPlatform.worldRef(entity.level());
    }

    @Override
    public Vec3 position() {
        return FabricPlatform.vec(entity.position());
    }

    @Override
    public double height() {
        return entity.getBbHeight();
    }

    @Override
    public boolean isAlive() {
        return entity.isAlive() && !entity.isRemoved();
    }

    @Override
    public boolean isOnGround() {
        return entity.onGround();
    }

    @Override
    public boolean isInWater() {
        return entity.isInWater();
    }

    @Override
    public boolean isSneaking() {
        return entity.isShiftKeyDown();
    }

    @Override
    public boolean isInvisible() {
        return entity.isInvisible();
    }

    @Override
    public double healthFraction() {
        return entity.getHealth() / Math.max(1, entity.getMaxHealth());
    }

    @Override
    public boolean canHeal() {
        return entity.getHealth() < entity.getMaxHealth();
    }

    @Override
    public boolean damage(PlayerHandle attacker, double points) {
        if (!isAlive() || !(entity.level() instanceof ServerLevel level)) {
            return false;
        }
        Holder<DamageType> type = level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(CRYSTAL_DAMAGE);
        return entity.hurtServer(level, new DamageSource(type, ((FabricPlayerHandle) attacker).player()), (float) points);
    }

    @Override
    public void heal(double points) {
        if (isAlive()) {
            entity.heal((float) points);
        }
    }

    @Override
    public void push(Vec3 velocity) {
        entity.push(velocity.x(), velocity.y(), velocity.z());
        entity.hurtMarked = true;
    }

    @Override
    public void setVelocity(Vec3 velocity) {
        entity.setDeltaMovement(velocity.x(), velocity.y(), velocity.z());
        // Erst dadurch bekommt auch ein Spieler-Client die neue Geschwindigkeit.
        entity.hurtMarked = true;
    }

    @Override
    public void resetFall() {
        entity.resetFallDistance();
    }

    @Override
    public void teleport(Vec3 position, Vec3 lookAt) {
        if (!(entity.level() instanceof ServerLevel level)) {
            return;
        }
        entity.stopRiding();
        entity.teleportTo(level, position.x(), position.y(), position.z(), Set.of(), entity.getYRot(), entity.getXRot(), true);
        if (lookAt != null) {
            entity.lookAt(EntityAnchorArgument.Anchor.EYES, new net.minecraft.world.phys.Vec3(lookAt.x(), lookAt.y(), lookAt.z()));
        }
    }

    @Override
    public void addEffect(String effectId, int ticks, int amplifier, boolean particles) {
        if (ticks > 0) {
            effect(effectId).ifPresent(effect -> entity.addEffect(
                    new MobEffectInstance(effect, ticks, amplifier, !particles, particles, true)));
        }
    }

    @Override
    public void removeEffect(String effectId) {
        effect(effectId).ifPresent(entity::removeEffect);
    }

    private static Optional<Holder.Reference<MobEffect>> effect(String id) {
        return BuiltInRegistries.MOB_EFFECT.get(McIds.parse(id));
    }

    @Override
    public void ignite(int ticks) {
        entity.igniteForTicks(ticks);
    }

    @Override
    public void modify(String attribute, String key, double amount, boolean multiply) {
        AttributeInstance instance = attribute(attribute);
        if (instance != null) {
            instance.addOrUpdateTransientModifier(new AttributeModifier(modifierId(key), amount,
                    multiply ? AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL : AttributeModifier.Operation.ADD_VALUE));
        }
    }

    @Override
    public void unmodify(String attribute, String key) {
        AttributeInstance instance = attribute(attribute);
        if (instance != null) {
            instance.removeModifier(modifierId(key));
        }
    }

    private AttributeInstance attribute(String id) {
        Optional<Holder.Reference<Attribute>> attribute = BuiltInRegistries.ATTRIBUTE.get(McIds.parse(id));
        return attribute.map(entity::getAttribute).orElse(null);
    }

    private static Identifier modifierId(String key) {
        return Identifier.fromNamespaceAndPath(XmasCore.MOD_ID, key);
    }

    /** Dasselbe Lebewesen, auch wenn der Kern mehrere Handles davon hat. */
    @Override
    public boolean equals(Object other) {
        return other instanceof FabricLiving living && living.entity == entity;
    }

    @Override
    public int hashCode() {
        return entity.getUUID().hashCode();
    }
}
