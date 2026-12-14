package com.createbuilders.cbmotion.client;

import net.minecraft.world.entity.Entity;

/**
 * Marks the next setupAnim of THIS player as the first-person arm render. NeoForge's RenderArmEvent fires right before
 * PlayerRenderer.renderHand, which calls setupAnim exactly once. Only that player's model call may consume the mark
 * (keyed so that, if another mod cancels the hand render after the event, no other player model takes the mark); it
 * is also cleared every frame.
 */
public final class FirstPerson {
    private FirstPerson() {}

    private static Entity pending;

    public static void mark(Entity player) {
        pending = player;
    }

    public static void clear() {
        pending = null;
    }

    public static boolean peek(Entity e) {
        return pending != null && pending == e;
    }

    public static boolean consume(Entity e) {
        if (pending == null || pending != e) return false;
        pending = null;
        return true;
    }
}
