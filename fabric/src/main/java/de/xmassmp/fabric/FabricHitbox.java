package de.xmassmp.fabric;

import de.xmassmp.effect.DisplayHandle;
import de.xmassmp.effect.DisplayTransform;
import de.xmassmp.util.Vec3;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ChunkAttachment;
import eu.pb4.polymer.virtualentity.api.elements.InteractionElement;
import eu.pb4.polymer.virtualentity.api.elements.VirtualElement;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** Unsichtbare, schlagbare Fläche als virtuelle Entity (z. B. der Stamm des Weltenbaums). */
final class FabricHitbox implements DisplayHandle {

    /** Mindestabstand zwischen zwei Schlägen eines Spielers; bremst Autoklicker. */
    private static final int HIT_DELAY_TICKS = 8;

    private final ElementHolder holder = new ElementHolder();
    private boolean removed;

    FabricHitbox(ServerLevel level, Vec3 position, double width, double height, Consumer<UUID> onHit) {
        InteractionElement element = new InteractionElement(new VirtualElement.InteractionHandler() {
            private final Map<UUID, Integer> lastHit = new HashMap<>();

            @Override
            public void attack(ServerPlayer player) {
                int now = level.getServer().getTickCount();
                Integer last = lastHit.get(player.getUUID());
                if (!removed && !player.isSpectator() && (last == null || now - last >= HIT_DELAY_TICKS)) {
                    lastHit.put(player.getUUID(), now);
                    onHit.accept(player.getUUID());
                }
            }
        });
        element.setSize((float) width, (float) height);
        holder.addElement(element);
        ChunkAttachment.ofTicking(holder, level, new net.minecraft.world.phys.Vec3(position.x(), position.y(), position.z()));
    }

    @Override
    public void moveTo(Vec3 position, int ticks) {
        // Hitboxen stehen fest.
    }

    @Override
    public void transform(DisplayTransform transform, int ticks) {
    }

    @Override
    public void remove() {
        if (!removed) {
            removed = true;
            holder.destroy();
        }
    }

    @Override
    public boolean isRemoved() {
        return removed;
    }
}
