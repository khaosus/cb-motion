package com.createbuilders.cbmotion.client.compat;

import com.createbuilders.cbmotion.client.ClientInit;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.Entity;
import net.neoforged.fml.ModList;

/**
 * playerAnimator (player-animation-lib: Emotecraft, Better Combat, ...) coexistence, without a compile dependency.
 * playerAnimator writes its animation into the vanilla parts inside PlayerModel.setupAnim, before CBMotion's program
 * runs; while one of its layers is active on a player, CBMotion yields (RigModel keeps that pose).
 *
 * Bends: playerAnimator bends limbs by deforming box 0 of each vanilla part (bendy-lib). On our rig box 0 is only the
 * upper half, so RigModel switches that deformation off ({@link #unbend}) and turns each bend into a rotation of our
 * forearm/shin (and the knuckle by half). The body bend is applied by playerAnimator's renderToBuffer as a rotation of
 * the "upper parts" (head, arms) about model y 6, our waist joint: the chest is marked upper too ({@link #markUpper}),
 * and RigModel counter-rotates the waist so the hips stay with the legs.
 */
public final class PlayerAnimCompat {
    private PlayerAnimCompat() {}

    private static final Class<?> ANIMATED;
    private static final MethodHandle GET_ANIM, IS_ACTIVE, GET_BEND, PAIR_L, PAIR_R, BEND_PART, SET_UPPER;
    private static final Object BEND_HELPER;

    static {
        Class<?> c = null;
        MethodHandle g = null, a = null, gb = null, pl = null, pr = null, bp = null, su = null;
        Object bh = null;
        if (ModList.get() != null && ModList.get().isLoaded("playeranimator")) {
            try {
                c = Class.forName("dev.kosmx.playerAnim.impl.IAnimatedPlayer");
                Class<?> applier = Class.forName("dev.kosmx.playerAnim.impl.animation.AnimationApplier");
                MethodHandles.Lookup l = MethodHandles.publicLookup();
                g = l.findVirtual(c, "playerAnimator_getAnimation", MethodType.methodType(applier));
                a = l.findVirtual(applier, "isActive", MethodType.methodType(boolean.class));
                try {
                    Class<?> pair = Class.forName("dev.kosmx.playerAnim.core.util.Pair");
                    gb = l.findVirtual(applier, "getBend", MethodType.methodType(pair, String.class));
                    pl = l.findVirtual(pair, "getLeft", MethodType.methodType(Object.class));
                    pr = l.findVirtual(pair, "getRight", MethodType.methodType(Object.class));
                    Class<?> helper = Class.forName("dev.kosmx.playerAnim.impl.animation.IBendHelper");
                    bh = helper.getField("INSTANCE").get(null);
                    bp = l.findVirtual(helper, "bend", MethodType.methodType(void.class, ModelPart.class, pair));
                    Class<?> upper = Class.forName("dev.kosmx.playerAnim.impl.IUpperPartHelper");
                    su = l.findVirtual(upper, "setUpperPart", MethodType.methodType(void.class, boolean.class));
                } catch (Throwable t) {
                    ClientInit.LOG.warn("CBMotion: playerAnimator bend API not found ({}); emotes play straight-limbed", t.toString());
                    gb = pl = pr = bp = su = null;
                    bh = null;
                }
                ClientInit.LOG.info("CBMotion: playerAnimator found; CBMotion yields while its animations play{}",
                        gb != null ? " (bends on our joints)" : "");
            } catch (Throwable t) {
                ClientInit.LOG.warn("CBMotion: playerAnimator is installed but its API was not found ({}); no coexistence", t.toString());
                c = null;
                g = a = null;
                gb = pl = pr = bp = su = null;
                bh = null;
            }
        }
        ANIMATED = c;
        GET_ANIM = g;
        IS_ACTIVE = a;
        GET_BEND = gb;
        PAIR_L = pl;
        PAIR_R = pr;
        BEND_HELPER = bh;
        BEND_PART = bp;
        SET_UPPER = su;
    }

    private static Object anim(Entity e) throws Throwable {
        return ANIMATED != null && ANIMATED.isInstance(e) ? GET_ANIM.invoke(e) : null;
    }

    /** true while a playerAnimator animation is playing on this entity */
    public static boolean active(Entity e) {
        try {
            Object anim = anim(e);
            return anim != null && (boolean) IS_ACTIVE.invoke(anim);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * The playing animation's bend of one part ("rightArm", "leftArm", "rightLeg", "leftLeg", "body") into
     * out[0] = axis angle (around the part's y), out[1] = bend angle, radians; false if none.
     */
    public static boolean bend(Entity e, String part, float[] out) {
        if (GET_BEND == null) return false;
        try {
            Object anim = anim(e);
            if (anim == null) return false;
            Object p = GET_BEND.invoke(anim, part);
            out[0] = ((Number) PAIR_L.invoke(p)).floatValue();
            out[1] = ((Number) PAIR_R.invoke(p)).floatValue();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** switch bendy-lib's deformation off on this part's box 0 (no-op without playerAnimator) */
    public static void unbend(ModelPart part) {
        if (BEND_PART == null) return;
        try {
            BEND_PART.invoke(BEND_HELPER, part, (Object) null);
        } catch (Throwable ignored) {
        }
    }

    /** render this part with playerAnimator's "upper parts" (rotated by the body bend while an animation plays) */
    public static void markUpper(ModelPart part) {
        if (SET_UPPER == null) return;
        try {
            SET_UPPER.invoke((Object) part, true);
        } catch (Throwable ignored) {
        }
    }
}
