package com.createbuilders.cbmotion.client.motion;

import com.createbuilders.cbmotion.client.FrameClock;
import com.createbuilders.cbmotion.client.motion.gen.MotionInputs;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;

/**
 * Fills the program's inputs from the entity, with the same meaning as EMF's built-in variables of the same name
 * (EMF 3.3.x EMFMath / VariableRegistry), so the generated lines behave as they do in the resource pack.
 */
public final class InputsFiller {
    private InputsFiller() {}

    /** search limit (blocks) for height_above_ground / fluid_depth_up; the program only compares them with small values */
    private static final int SEARCH = 32;

    public static void fill(MotionInputs in, LivingEntity e, float ageInTicks) {
        Minecraft mc = Minecraft.getInstance();
        float pt = Mth.clamp(ageInTicks - e.tickCount, 0F, 1F);
        boolean paused = mc.isPaused();

        in.frame_counter = FrameClock.frame();
        in.frame_time = paused ? 1.0E-9 : mc.getTimer().getGameTimeDeltaTicks() / 20.0;
        in.is_paused = paused;
        in.is_first_person_hand = false;   // first-person renders never reach the program (RigModel)

        // limb values: vanilla's walk animation; none while riding (EMF: minecart/boat cases are for those entities)
        if (!e.isPassenger()) {
            float o = e.walkAnimation.position(pt), n = e.walkAnimation.speed(pt);
            if (e.isBaby()) o *= 3F;
            in.limb_swing = o;
            in.limb_speed = Math.min(n, 1F);
        } else {
            in.limb_swing = 0;
            in.limb_speed = 0;
        }

        in.pos_x = Mth.lerp(pt, e.xo, e.getX());
        in.pos_y = Mth.lerp(pt, e.yo, e.getY());
        in.pos_z = Mth.lerp(pt, e.zo, e.getZ());
        in.rot_y = Math.toRadians(Mth.rotLerp(pt, e.yBodyRotO, e.yBodyRot));
        in.health = e.getHealth();
        in.hurt_time = e.hurtTime > 0 ? e.hurtTime - pt : 0;
        in.swing_progress = e.getAttackAnim(pt);

        Level level = e.level();
        BlockPos bp = e.blockPosition();
        in.height_above_ground = heightAboveGround(level, bp, e, in.pos_y);
        in.fluid_depth_up = fluidDepthUp(level, bp);

        in.is_on_ground = e.onGround();
        in.is_in_water = e.isInWater();
        in.is_climbing = e.onClimbable();
        in.is_riding = e.isPassenger();
        in.is_sneaking = e.isCrouching();
        in.is_sprinting = e.isSprinting();
        in.is_swimming = e.isSwimming();
        in.is_gliding = e.isFallFlying();
        in.is_blocking = e.isBlocking();
        in.is_crawling = e.isVisuallyCrawling();
        in.is_using_item = e.isUsingItem();

        boolean rightHanded = e.getMainArm() == HumanoidArm.RIGHT;
        in.is_right_handed = rightHanded;
        in.is_holding_item_right = !e.getItemInHand(rightHanded ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND).isEmpty();
        in.is_holding_item_left = !e.getItemInHand(rightHanded ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND).isEmpty();
        boolean swinging = in.swing_progress != 0 || in.is_using_item;
        boolean mainHand = e.getUsedItemHand() == InteractionHand.MAIN_HAND;
        in.is_swinging_right_arm = swinging && (rightHanded == mainHand);
        in.is_swinging_left_arm = swinging && (rightHanded != mainHand);
    }

    private static double heightAboveGround(Level level, BlockPos start, LivingEntity e, double y) {
        BlockPos.MutableBlockPos pos = start.mutable();
        int bottom = Math.max(level.getMinBuildHeight(), start.getY() - SEARCH);
        while (!level.getBlockState(pos).entityCanStandOn(level, pos, e) && pos.getY() > bottom) {
            pos.move(0, -1, 0);
        }
        return y - pos.getY();
    }

    private static double fluidDepthUp(Level level, BlockPos start) {
        if (level.getFluidState(start).isEmpty()) return 0;
        BlockPos.MutableBlockPos pos = start.mutable();
        int top = Math.min(level.getMaxBuildHeight(), start.getY() + SEARCH);
        while (!level.getFluidState(pos).isEmpty() && pos.getY() < top) {
            pos.move(0, 1, 0);
        }
        return pos.getY() - start.getY();
    }
}
