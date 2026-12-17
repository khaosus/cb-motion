package com.createbuilders.cbmotion.client.rig;

import com.createbuilders.cbmotion.client.CBMotionConfig;
import com.createbuilders.cbmotion.client.FirstPerson;
import com.createbuilders.cbmotion.client.compat.PlayerAnimCompat;
import com.createbuilders.cbmotion.client.emote.EmotePlayback;
import com.createbuilders.cbmotion.client.motion.InputsFiller;
import com.createbuilders.cbmotion.client.motion.MotionStore;
import com.createbuilders.cbmotion.client.motion.gen.MotionInputs;
import com.createbuilders.cbmotion.client.motion.gen.MotionProgram;
import com.createbuilders.cbmotion.client.motion.gen.MotionVars;
import com.createbuilders.cbmotion.client.motion.gen.PartPose;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix3f;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The player model with the split rig. Vanilla's setupAnim runs first (its arm poses for item use, attacks and riding
 * are inputs to the motion program, as they are for the EMF pack), then the generated program (build.py's lines)
 * reads the vanilla pose plus the player's state and writes the final pose.
 */
public class RigModel extends PlayerModel<AbstractClientPlayer> {
    private final boolean slimArms;
    private final ModelPart bodyOvl, waist, waistOvl;
    private final Limb rArm, lArm, rLeg, lLeg;
    private final PartPose pose = new PartPose();
    private final MotionInputs in = new MotionInputs();
    private static final boolean DEBUG = Boolean.getBoolean("cbmotion.debug");
    private static final java.util.Set<java.util.UUID> SEEN = new java.util.HashSet<>();
    /** seconds to blend back from another animator's last pose (scope: ~0.15 s inertia blend) */
    private static final double YIELD_EASE = 0.15;

    /** One limb: the vanilla part (upper half) and our children. */
    record Limb(ModelPart upper, ModelPart upperOvl, ModelPart lower, ModelPart lowerOvl, ModelPart joint, ModelPart jointOvl) {
        static Limb of(ModelPart upper, String lowerName, String jointName) {
            ModelPart lower = upper.getChild(lowerName), joint = upper.getChild(jointName);
            return new Limb(upper, upper.getChild(RigMesh.OVL), lower, lower.getChild(RigMesh.OVL), joint, joint.getChild(RigMesh.OVL));
        }

        void straight() {
            lower.setRotation(0F, 0F, 0F);
            joint.setRotation(0F, 0F, 0F);
        }

        void overlays(boolean on) {
            upperOvl.visible = on;
            lowerOvl.visible = on;
            jointOvl.visible = on;
        }
    }

    public RigModel(ModelPart root, boolean slim) {
        super(root, slim);
        this.slimArms = slim;
        this.bodyOvl = body.getChild(RigMesh.OVL);
        this.waist = body.getChild(RigMesh.WAIST);
        this.waistOvl = waist.getChild(RigMesh.OVL);
        this.rArm = Limb.of(rightArm, RigMesh.FORE, RigMesh.ELBOW);
        this.lArm = Limb.of(leftArm, RigMesh.FORE, RigMesh.ELBOW);
        this.rLeg = Limb.of(rightLeg, RigMesh.SHIN, RigMesh.KNEE);
        this.lLeg = Limb.of(leftLeg, RigMesh.SHIN, RigMesh.KNEE);
        // playerAnimator's body bend rotates its "upper parts" (head, arms) about y 6: the chest goes with them
        PlayerAnimCompat.markUpper(body);
        PlayerAnimCompat.markUpper(jacket);
    }

    @Override
    public void setupAnim(AbstractClientPlayer player, float limbSwing, float limbSwingAmount, float ageInTicks,
                          float netHeadYaw, float headPitch) {
        super.setupAnim(player, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);
        eyePlayer = player; eyeAge = ageInTicks; eyeYaw = netHeadYaw;
        // the skin's overlay options (set by PlayerRenderer.setModelProperties before this call)
        boolean rs = rightSleeve.visible, ls = leftSleeve.visible, rp = rightPants.visible, lp = leftPants.visible,
                jk = jacket.visible;
        if (DEBUG && SEEN.add(player.getUUID())) com.createbuilders.cbmotion.client.ClientInit.LOG.info(
                "CBMotion debug: setupAnim {} ({}) fp={} motion={}", player.getName().getString(), player.getClass().getSimpleName(),
                FirstPerson.peek(player), CBMotionConfig.motion());
        if (FirstPerson.consume(player) || !CBMotionConfig.motion()) {
            // first-person arm (vanilla draws the arm part + the vanilla sleeve) or motion off: a straight rig,
            // vanilla overlays, ours hidden
            straightRig();
            return;
        }
        MotionVars s = MotionStore.get(player);
        MotionStore.Yield y = MotionStore.yield(player);
        InputsFiller.fill(in, player, ageInTicks);
        read();
        boolean other = PlayerAnimCompat.active(player);
        // our own emote (scoreboard team cb_emote_<id>), only when no playerAnimator layer plays: it goes through the
        // same hand-off as one (snap + bends + ease-out)
        boolean mine = !other && emoteInto(player, ageInTicks, y);
        if (other) {
            // playerAnimator's pose is in the vanilla parts now: keep it, with our joints straight (the emote's own
            // pose is a straight-limbed vanilla pose)
            y.snap.copyFrom(pose);
            y.snap.cbm_rfore_rx = 0; y.snap.cbm_relbow_rx = 0; y.snap.cbm_lfore_rx = 0; y.snap.cbm_lelbow_rx = 0;
            y.snap.cbm_rshin_rx = 0; y.snap.cbm_rknee_rx = 0; y.snap.cbm_lshin_rx = 0; y.snap.cbm_lknee_rx = 0;
            y.snap.cbm_waist_rx = 0; y.snap.cbm_waist_ry = 0;
            y.waist[0] = y.waist[1] = y.waist[2] = 0F;
            // our overlays bend with the limbs, vanilla's 12 px ones don't: keep vanilla's hidden as the program does
            // (lab 12/13: a straight trouser overlay showed beside the bent shin)
            y.snap.right_sleeve_visible = false; y.snap.left_sleeve_visible = false;
            y.snap.right_pants_visible = false; y.snap.left_pants_visible = false; y.snap.jacket_visible = false;
            y.w = 1;
        }
        MotionProgram.run(s, pose, in);   // always: our state keeps up, so the hand-back starts from the current motion
        if (y.w > 0) {
            if (!other && !mine) y.w = Math.max(0, y.w - in.frame_time / YIELD_EASE);
            double w = y.w * y.w * (3 - 2 * y.w);
            pose.lerpTo(y.snap, w);
        }
        write();
        if (y.w > 0) {
            applyBends(player, other, y);
            if (y.waist[2] != 0F) waist.zRot = (float) (y.waist[2] * y.w * y.w * (3 - 2 * y.w));
        }
        capeShift = true;
        // overlays: ours follow the skin options, vanilla's are hidden (they can't bend)
        rArm.overlays(rs && pose.right_sleeve_visible == false);
        lArm.overlays(ls && pose.left_sleeve_visible == false);
        rLeg.overlays(rp && pose.right_pants_visible == false);
        lLeg.overlays(lp && pose.left_pants_visible == false);
        bodyOvl.visible = jk && !pose.jacket_visible;
        waistOvl.visible = bodyOvl.visible;
        rightSleeve.visible = rs && pose.right_sleeve_visible;
        leftSleeve.visible = ls && pose.left_sleeve_visible;
        rightPants.visible = rp && pose.right_pants_visible;
        leftPants.visible = lp && pose.left_pants_visible;
        jacket.visible = jk && pose.jacket_visible;
    }

    private final PartPose emotePose = new PartPose();

    /**
     * Our emote's pose into the yield snapshot: the pose without it (this frame's vanilla parts, joints straight) goes
     * in, the emote's comes out; its bends and waist go to y. False (nothing changed) when no emote plays.
     */
    private boolean emoteInto(AbstractClientPlayer player, float ageInTicks, MotionStore.Yield y) {
        emotePose.copyFrom(pose);
        if (!EmotePlayback.apply(player, ageInTicks, emotePose, y)) return false;
        y.snap.copyFrom(emotePose);
        y.snap.cbm_rfore_rx = 0; y.snap.cbm_relbow_rx = 0; y.snap.cbm_lfore_rx = 0; y.snap.cbm_lelbow_rx = 0;
        y.snap.cbm_rshin_rx = 0; y.snap.cbm_rknee_rx = 0; y.snap.cbm_lshin_rx = 0; y.snap.cbm_lknee_rx = 0;
        y.snap.cbm_waist_rx = y.waist[0]; y.snap.cbm_waist_ry = y.waist[1];
        y.snap.right_sleeve_visible = false; y.snap.left_sleeve_visible = false;
        y.snap.right_pants_visible = false; y.snap.left_pants_visible = false; y.snap.jacket_visible = false;
        y.w = 1;
        return true;
    }

    private final ModelPart[] lowers = new ModelPart[4];

    /** vanilla's body pose this frame (before the program), the pose stack the model was drawn with, cape on/off */
    private final float[] vb = new float[6];
    private final Matrix4f base = new Matrix4f();
    private boolean capeShift;

    @Override
    public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int light, int overlay, int color) {
        base.set(poseStack.last().pose());
        super.renderToBuffer(poseStack, buffer, light, overlay, color);
        // eyes on the face, in the head's pose (docs/CBMOTION_EYES_DESIGN.md); only for the player set up just before
        com.createbuilders.cbmotion.client.eyes.Eyes.render(eyePlayer, head, poseStack, buffer, light, overlay, color, eyeAge, eyeYaw);
        eyePlayer = null;
    }

    /** the player setupAnim ran for (the renderer always calls it right before renderToBuffer) */
    private AbstractClientPlayer eyePlayer;
    private float eyeAge, eyeYaw;

    /**
     * The cape layer hangs the cape from where vanilla's body is (its only body handling is a crouch tilt), so move
     * it by our body relative to vanilla's: P' = Base D Base^-1 P, D = ours * vanilla^-1 in model space. The cape
     * layer draws right after this model with the same pose stack, so Base is this entity's.
     */
    @Override
    public void renderCloak(PoseStack poseStack, VertexConsumer buffer, int light, int overlay) {
        if (!capeShift) {
            super.renderCloak(poseStack, buffer, light, overlay);
            return;
        }
        Matrix4f d = new Matrix4f().translate(body.x / 16F, body.y / 16F, body.z / 16F).rotateZYX(body.zRot, body.yRot, body.xRot)
                .mul(new Matrix4f().translate(vb[0] / 16F, vb[1] / 16F, vb[2] / 16F).rotateZYX(vb[5], vb[4], vb[3]).invert());
        Matrix4f m = new Matrix4f(base).mul(d).mul(new Matrix4f(base).invert());
        poseStack.pushPose();
        PoseStack.Pose last = poseStack.last();
        last.pose().set(new Matrix4f(m).mul(last.pose()));
        last.normal().set(new Matrix3f(m).invert().transpose().mul(last.normal()));
        super.renderCloak(poseStack, buffer, light, overlay);
        poseStack.popPose();
    }

    /** the armor layer copies our pose into its model: an ArmorRig gets the joints too */
    @Override
    public void copyPropertiesTo(net.minecraft.client.model.HumanoidModel<AbstractClientPlayer> model) {
        super.copyPropertiesTo(model);
        if (model instanceof ArmorRig a) {
            lowers[0] = rArm.lower; lowers[1] = lArm.lower; lowers[2] = rLeg.lower; lowers[3] = lLeg.lower;
            a.copyJoints(waist, lowers);
        }
    }

    private void straightRig() {
        capeShift = false;
        rArm.straight();
        lArm.straight();
        rLeg.straight();
        lLeg.straight();
        waist.setRotation(0F, 0F, 0F);
        rArm.overlays(false);
        lArm.overlays(false);
        rLeg.overlays(false);
        lLeg.overlays(false);
        bodyOvl.visible = false;
        waistOvl.visible = false;
    }

    private void read() {
        PartPose p = pose;
        p.head_tx = head.x; p.head_ty = head.y; p.head_tz = head.z;
        p.head_rx = head.xRot; p.head_ry = head.yRot; p.head_rz = head.zRot;
        p.headwear_tx = hat.x; p.headwear_ty = hat.y; p.headwear_tz = hat.z;
        p.headwear_rx = hat.xRot; p.headwear_ry = hat.yRot; p.headwear_rz = hat.zRot;
        p.body_tx = body.x; p.body_ty = body.y; p.body_tz = body.z;
        p.body_rx = body.xRot; p.body_ry = body.yRot; p.body_rz = body.zRot; p.body_sz = body.zScale;
        vb[0] = body.x; vb[1] = body.y; vb[2] = body.z; vb[3] = body.xRot; vb[4] = body.yRot; vb[5] = body.zRot;
        p.right_arm_tx = rightArm.x; p.right_arm_ty = rightArm.y; p.right_arm_tz = rightArm.z;
        p.right_arm_rx = rightArm.xRot; p.right_arm_ry = rightArm.yRot; p.right_arm_rz = rightArm.zRot;
        p.left_arm_tx = leftArm.x; p.left_arm_ty = leftArm.y; p.left_arm_tz = leftArm.z;
        p.left_arm_rx = leftArm.xRot; p.left_arm_ry = leftArm.yRot; p.left_arm_rz = leftArm.zRot;
        p.right_leg_tx = rightLeg.x; p.right_leg_ty = rightLeg.y; p.right_leg_tz = rightLeg.z;
        p.right_leg_rx = rightLeg.xRot; p.right_leg_ry = rightLeg.yRot; p.right_leg_rz = rightLeg.zRot;
        p.left_leg_tx = leftLeg.x; p.left_leg_ty = leftLeg.y; p.left_leg_tz = leftLeg.z;
        p.left_leg_rx = leftLeg.xRot; p.left_leg_ry = leftLeg.yRot; p.left_leg_rz = leftLeg.zRot;
        p.cbm_rfore_rx = rArm.lower.xRot; p.cbm_relbow_rx = rArm.joint.xRot;
        p.cbm_lfore_rx = lArm.lower.xRot; p.cbm_lelbow_rx = lArm.joint.xRot;
        p.cbm_rshin_rx = rLeg.lower.xRot; p.cbm_rknee_rx = rLeg.joint.xRot;
        p.cbm_lshin_rx = lLeg.lower.xRot; p.cbm_lknee_rx = lLeg.joint.xRot;
        p.cbm_waist_rx = waist.xRot; p.cbm_waist_ry = waist.yRot;
        p.right_sleeve_visible = true; p.left_sleeve_visible = true;
        p.right_pants_visible = true; p.left_pants_visible = true; p.jacket_visible = true;
    }

    private void write() {
        PartPose p = pose;
        set(head, p.head_tx, p.head_ty, p.head_tz, p.head_rx, p.head_ry, p.head_rz);
        set(hat, p.headwear_tx, p.headwear_ty, p.headwear_tz, p.headwear_rx, p.headwear_ry, p.headwear_rz);
        set(body, p.body_tx, p.body_ty, p.body_tz, p.body_rx, p.body_ry, p.body_rz);
        body.zScale = (float) p.body_sz;
        set(rightArm, p.right_arm_tx, p.right_arm_ty, p.right_arm_tz, p.right_arm_rx, p.right_arm_ry, p.right_arm_rz);
        set(leftArm, p.left_arm_tx, p.left_arm_ty, p.left_arm_tz, p.left_arm_rx, p.left_arm_ry, p.left_arm_rz);
        set(rightLeg, p.right_leg_tx, p.right_leg_ty, p.right_leg_tz, p.right_leg_rx, p.right_leg_ry, p.right_leg_rz);
        set(leftLeg, p.left_leg_tx, p.left_leg_ty, p.left_leg_tz, p.left_leg_rx, p.left_leg_ry, p.left_leg_rz);
        rArm.lower.xRot = (float) p.cbm_rfore_rx; rArm.joint.xRot = (float) p.cbm_relbow_rx;
        lArm.lower.xRot = (float) p.cbm_lfore_rx; lArm.joint.xRot = (float) p.cbm_lelbow_rx;
        rLeg.lower.xRot = (float) p.cbm_rshin_rx; rLeg.joint.xRot = (float) p.cbm_rknee_rx;
        lLeg.lower.xRot = (float) p.cbm_lshin_rx; lLeg.joint.xRot = (float) p.cbm_lknee_rx;
        waist.xRot = (float) p.cbm_waist_rx;
        waist.yRot = (float) p.cbm_waist_ry;
        // only applyBends turns these; reset every frame
        for (Limb l : new Limb[] {rArm, lArm, rLeg, lLeg}) {
            l.lower.yRot = 0F; l.lower.zRot = 0F; l.joint.yRot = 0F; l.joint.zRot = 0F;
        }
        waist.zRot = 0F;
        waist.x = 0F; waist.y = RigMesh.WAIST_Y; waist.z = 0F;
    }

    private static final String[] BEND_NAMES = {"rightArm", "leftArm", "rightLeg", "leftLeg"};
    private final float[] bendTmp = new float[2];

    /**
     * playerAnimator's bends on our joints (see PlayerAnimCompat): its box deformation off, each limb bend as a
     * rotation of the forearm/shin (knuckle by half), eased out with the hand-back; the waist counter-rotated against
     * the body bend while it plays.
     */
    private void applyBends(AbstractClientPlayer player, boolean other, MotionStore.Yield y) {
        if (other) {
            for (ModelPart m : new ModelPart[] {body, rightArm, leftArm, rightLeg, leftLeg, jacket, rightSleeve, leftSleeve, rightPants, leftPants})
                PlayerAnimCompat.unbend(m);
        }
        double w = y.w * y.w * (3 - 2 * y.w);
        Limb[] limbs = {rArm, lArm, rLeg, lLeg};
        for (int i = 0; i < 4; i++) {
            if (other) {
                if (!PlayerAnimCompat.bend(player, BEND_NAMES[i], bendTmp)) bendTmp[0] = bendTmp[1] = 0F;
                y.bend[i][0] = bendTmp[0];
                y.bend[i][1] = bendTmp[1];
            }
            float axis = y.bend[i][0], v = (float) (y.bend[i][1] * w);
            if (Math.abs(v) < 1e-4F) continue;
            turn(limbs[i].lower, axis, v);
            turn(limbs[i].joint, axis, v * 0.5F);
        }
        if (other && PlayerAnimCompat.bend(player, "body", bendTmp) && Math.abs(bendTmp[1]) >= 1e-4F)
            counterWaist(bendTmp[0], bendTmp[1]);
    }

    /** part rotation, then bendy-lib's bend in the part's frame: v radians about (cos axis, 0, sin axis) */
    private static void turn(ModelPart m, float axis, float v) {
        Quaternionf q = new Quaternionf().rotationZYX(m.zRot, m.yRot, m.xRot)
                .mul(new Quaternionf().rotateAxis(v, (float) Math.cos(axis), 0F, (float) Math.sin(axis)));
        Vector3f e = q.getEulerAnglesZYX(new Vector3f());
        m.setRotation(e.x, e.y, e.z);
    }

    /**
     * playerAnimator renders the chest (marked upper) under M = rotation of b about (cos -a, 0, sin -a) through model
     * (0, 6, 0) (IBendHelper.rotateMatrixStack). Our waist is the chest's child, so undo M for it: waist' =
     * B^-1 M^-1 B W (B = body transform, W = the waist as written): the hips stay with the unrotated legs.
     */
    private void counterWaist(float a, float b) {
        Matrix4f m = new Matrix4f().translate(0F, 6F, 0F)
                .rotate(b, (float) Math.cos(-a), 0F, (float) Math.sin(-a)).translate(0F, -6F, 0F).invert();
        Matrix4f bt = new Matrix4f().translate(body.x, body.y, body.z).rotateZYX(body.zRot, body.yRot, body.xRot);
        Matrix4f x = new Matrix4f(bt).invert().mul(m).mul(bt)
                .mul(new Matrix4f().translate(waist.x, waist.y, waist.z).rotateZYX(waist.zRot, waist.yRot, waist.xRot));
        Vector3f t = x.getTranslation(new Vector3f());
        Vector3f e = x.getNormalizedRotation(new Quaternionf()).getEulerAnglesZYX(new Vector3f());
        waist.x = t.x; waist.y = t.y; waist.z = t.z;
        waist.setRotation(e.x, e.y, e.z);
    }

    private static void set(ModelPart m, double x, double y, double z, double rx, double ry, double rz) {
        m.x = (float) x; m.y = (float) y; m.z = (float) z;
        m.xRot = (float) rx; m.yRot = (float) ry; m.zRot = (float) rz;
    }

    /**
     * Held items ride the forearm: after the upper arm's transform, apply the forearm's, then step back by the joint
     * offset so the item layer's usual hand offsets land on the bent hand (the EMF pack's handheld attachment).
     */
    @Override
    public void translateToHand(HumanoidArm side, PoseStack poseStack) {
        ModelPart arm = getArm(side);
        Limb limb = side == HumanoidArm.RIGHT ? rArm : lArm;
        float f = slimArms ? 0.5F * (side == HumanoidArm.RIGHT ? 1 : -1) : 0F;
        arm.x += f;
        arm.translateAndRotate(poseStack);
        arm.x -= f;
        ModelPart fore = limb.lower;
        if (fore.xRot != 0F || fore.yRot != 0F || fore.zRot != 0F) {
            fore.translateAndRotate(poseStack);
            poseStack.translate(-fore.x / 16F, -fore.y / 16F, -fore.z / 16F);
        }
    }
}
