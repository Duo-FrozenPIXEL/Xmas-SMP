package de.xmassmp.fabric;

import de.xmassmp.platform.CombatHost;
import de.xmassmp.platform.LivingHandle;
import de.xmassmp.platform.PlayerHandle;
import de.xmassmp.platform.WorldRef;
import de.xmassmp.util.Vec3;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.Npc;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;
import java.util.UUID;

/** Spielwelt-Anbindung der Kristall-Kräfte. */
final class FabricCombatHost implements CombatHost {

    private final FabricPlatform platform;
    private final MinecraftServer server;

    FabricCombatHost(FabricPlatform platform) {
        this.platform = platform;
        this.server = platform.server();
    }

    @Override
    public LivingHandle living(PlayerHandle player) {
        return new FabricLiving(((FabricPlayerHandle) player).player());
    }

    @Override
    public List<LivingHandle> targets(PlayerHandle caster, WorldRef world, Vec3 center, double radius, boolean passiveMobs) {
        ServerPlayer player = ((FabricPlayerHandle) caster).player();
        return nearby(world, center, radius).stream()
                .filter(entity -> isTarget(player, entity, passiveMobs))
                .map(entity -> (LivingHandle) new FabricLiving(entity)).toList();
    }

    private static boolean isTarget(ServerPlayer caster, LivingEntity entity, boolean passiveMobs) {
        if (entity == caster || caster.isAlliedTo(entity)) {
            return false;
        }
        if (entity instanceof ServerPlayer other) {
            return !other.isCreative() && !other.isSpectator() && caster.canHarmPlayer(other);
        }
        if (entity instanceof ArmorStand || entity instanceof Npc
                || entity instanceof OwnableEntity pet && pet.getOwnerReference() != null) {
            return false;
        }
        // Wer angreift, ist immer ein Ziel – auch z. B. ein gereizter Wolf oder Eisengolem.
        return passiveMobs || entity instanceof Enemy || entity instanceof Mob mob && mob.getTarget() == caster;
    }

    @Override
    public List<LivingHandle> allies(PlayerHandle caster, WorldRef world, Vec3 center, double radius) {
        ServerPlayer player = ((FabricPlayerHandle) caster).player();
        return nearby(world, center, radius).stream()
                .filter(entity -> entity == player || entity instanceof ServerPlayer other && !other.isSpectator() && player.isAlliedTo(other))
                .map(entity -> (LivingHandle) new FabricLiving(entity)).toList();
    }

    /** Lebewesen, deren Hitbox die Kugel berührt. */
    private List<LivingEntity> nearby(WorldRef world, Vec3 center, double radius) {
        ServerLevel level = platform.level(world);
        if (level == null) {
            return List.of();
        }
        net.minecraft.world.phys.Vec3 at = mc(center);
        return level.getEntitiesOfClass(LivingEntity.class, AABB.ofSize(at, radius * 2, radius * 2, radius * 2),
                entity -> entity.isAlive() && entity.getBoundingBox().distanceToSqr(at) <= radius * radius);
    }

    @Override
    public boolean clearPath(WorldRef world, Vec3 from, Vec3 to) {
        ServerLevel level = platform.level(world);
        return level != null && clip(level, from, to).getType() == HitResult.Type.MISS;
    }

    @Override
    public BlockHit raycast(WorldRef world, Vec3 from, Vec3 direction, double range) {
        Vec3 end = from.add(direction.scale(range));
        ServerLevel level = platform.level(world);
        // Ungeladene Chunks nicht nur fürs Zielen laden.
        if (level == null || !level.isLoaded(BlockPos.containing(mc(end)))) {
            return new BlockHit(end, false);
        }
        BlockHitResult hit = clip(level, from, end);
        return new BlockHit(FabricPlatform.vec(hit.getLocation()), hit.getType() != HitResult.Type.MISS);
    }

    private static BlockHitResult clip(ServerLevel level, Vec3 from, Vec3 to) {
        return level.clip(new ClipContext(mc(from), mc(to), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                CollisionContext.empty()));
    }

    @Override
    public double groundY(WorldRef world, Vec3 pos, int up, int down) {
        ServerLevel level = platform.level(world);
        BlockPos start = BlockPos.containing(mc(pos));
        if (level == null || !level.isLoaded(start)) {
            return Double.NaN;
        }
        BlockPos.MutableBlockPos cursor = start.mutable();
        double here = surface(level, cursor);
        if (!Double.isNaN(here)) {
            // Im Boden: nach oben bis zur Oberfläche.
            for (int i = 0; i <= up; i++) {
                double above = surface(level, cursor.move(Direction.UP));
                if (Double.isNaN(above)) {
                    return here;
                }
                here = above;
            }
            return Double.NaN;
        }
        for (int i = 0; i < down; i++) {
            double below = surface(level, cursor.move(Direction.DOWN));
            if (!Double.isNaN(below)) {
                return below;
            }
        }
        return Double.NaN;
    }

    /** Oberkante des Blocks (auch Flüssigkeit) oder {@code NaN}, wenn er durchlässig ist. */
    private static double surface(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        VoxelShape shape = state.getCollisionShape(level, pos);
        if (!shape.isEmpty()) {
            return pos.getY() + shape.max(Direction.Axis.Y);
        }
        return state.getFluidState().isEmpty() ? Double.NaN : pos.getY() + state.getFluidState().getHeight(level, pos);
    }

    @Override
    public boolean canStand(WorldRef world, Vec3 pos) {
        ServerLevel level = platform.level(world);
        if (level == null) {
            return false;
        }
        BlockPos feet = BlockPos.containing(mc(pos));
        AABB body = EntityType.PLAYER.getDimensions().makeBoundingBox(mc(pos)).deflate(0.01);
        return level.isLoaded(feet) && level.isInWorldBounds(feet) && level.getWorldBorder().isWithinBounds(feet)
                && level.noCollision(body) && !level.getFluidState(feet).is(FluidTags.LAVA)
                && !level.getFluidState(feet.below()).is(FluidTags.LAVA);
    }

    @Override
    public int light(WorldRef world, Vec3 pos) {
        ServerLevel level = platform.level(world);
        return level == null ? 15 : level.getMaxLocalRawBrightness(BlockPos.containing(mc(pos)));
    }

    @Override
    public String blockAt(WorldRef world, Vec3 pos) {
        ServerLevel level = platform.level(world);
        BlockPos at = BlockPos.containing(mc(pos));
        return level == null || !level.isLoaded(at) ? "minecraft:air" : McIds.id(level.getBlockState(at).getBlock());
    }

    @Override
    public boolean isProtected(PlayerHandle player, WorldRef world, Vec3 pos) {
        ServerLevel level = platform.level(world);
        BlockPos at = BlockPos.containing(mc(pos));
        return level == null || !level.getWorldBorder().isWithinBounds(at)
                || server.isUnderSpawnProtection(level, at, ((FabricPlayerHandle) player).player());
    }

    /**
     * Mit Flugerlaubnis meldet der Client den Leertasten-Doppeltipp als „fliegen“;
     * {@link XmasSmpFabric#onToggleFlight} macht daraus den Doppelsprung.
     */
    @Override
    public void setAirJump(UUID uuid, boolean allowed) {
        ServerPlayer player = server.getPlayerList().getPlayer(uuid);
        if (player == null || player.isCreative() || player.isSpectator() || player.getAbilities().mayfly == allowed) {
            return;
        }
        player.getAbilities().mayfly = allowed;
        player.getAbilities().flying = false;
        player.onUpdateAbilities();
    }

    private static net.minecraft.world.phys.Vec3 mc(Vec3 v) {
        return new net.minecraft.world.phys.Vec3(v.x(), v.y(), v.z());
    }
}
