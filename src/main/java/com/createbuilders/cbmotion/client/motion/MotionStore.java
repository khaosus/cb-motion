package com.createbuilders.cbmotion.client.motion;

import com.createbuilders.cbmotion.client.motion.gen.MotionVars;
import com.createbuilders.cbmotion.client.motion.gen.PartPose;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.entity.Entity;

/** Per-entity motion state (EMF's per-entity var.* store). Weak keys: state goes with the entity. Render thread only. */
public final class MotionStore {
    private MotionStore() {}

    private static final Map<Entity, MotionVars> VARS = new WeakHashMap<>();
    private static final Map<Entity, Yield> YIELD = new WeakHashMap<>();

    /** Another animator's pose (playerAnimator): w = how much of it is shown (1 while it plays, eases out after); snap = its last pose. */
    public static final class Yield {
        public double w;
        public final PartPose snap = new PartPose();
        /** its last limb bends (rightArm, leftArm, rightLeg, leftLeg): axis angle, bend angle */
        public final float[][] bend = new float[4][2];
        /** our own emote's waist (x, y, z rotation; RigModel eases it with w); zero after another animator */
        public final float[] waist = new float[3];
    }

    public static Yield yield(Entity e) {
        return YIELD.computeIfAbsent(e, k -> new Yield());
    }

    public static MotionVars get(Entity e) {
        return VARS.computeIfAbsent(e, k -> new MotionVars());
    }

    public static void clear() {
        VARS.clear();
        YIELD.clear();
    }
}
