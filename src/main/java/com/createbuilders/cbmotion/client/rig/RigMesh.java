package com.createbuilders.cbmotion.client.rig;

import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;

/**
 * The split player rig, in vanilla model space (px, y down, front = -z). Same geometry as the EMF pack
 * (scripts/cbmotion/build.py, "option R"): the vanilla arm/leg part is the UPPER half at the shoulder/hip pivot, so
 * anything that poses the vanilla part (other mods, emotes) carries the whole limb; the lower half is a child at the
 * joint, bent by the elbow/knee. A half-angle "knuckle" box at each joint fills the wedge that opens on the outside of
 * the bend. The body is the chest; the belt half is a child at the waist that follows the pelvis.
 *
 * Skin overlays (sleeves, trousers, jacket) are drawn as separate children of each segment so they bend too; the
 * vanilla overlay parts stay in the model (first-person arm, other mods) and are hidden in third person.
 *
 * UV: a half-height box at the limb's texture offset shows the top half of the limb's side texture; the lower half
 * uses the same offset moved down by the upper half's height, which shows the bottom half of the sides (as the pack).
 */
public final class RigMesh {
    private RigMesh() {}

    public static final float OVERLAY = 0.25F;
    /** the waist joint: the chest/waist split, model y 6 (also playerAnimator's body-bend pivot) */
    public static final float WAIST_Y = 6F;
    public static final float KNUCKLE = 0.03F;
    public static final float KNUCKLE_OVERLAY = 0.22F;

    /** child names */
    public static final String FORE = "cbm_fore", ELBOW = "cbm_elbow", SHIN = "cbm_shin", KNEE = "cbm_knee",
            WAIST = "cbm_waist", OVL = "cbm_ovl";

    public static LayerDefinition create(boolean slim) {
        MeshDefinition mesh = PlayerModel.createMesh(CubeDeformation.NONE, slim);
        PartDefinition root = mesh.getRoot();
        float aw = slim ? 3F : 4F;

        // chest + waist
        PartDefinition body = root.addOrReplaceChild("body",
                CubeListBuilder.create().texOffs(16, 16).addBox(-4F, 0F, -2F, 8F, 6F, 4F), PartPose.ZERO);
        body.addOrReplaceChild(OVL, CubeListBuilder.create().texOffs(16, 32)
                .addBox(-4F, 0F, -2F, 8F, 6F, 4F, new CubeDeformation(OVERLAY)), PartPose.ZERO);
        PartDefinition waist = body.addOrReplaceChild(WAIST,
                CubeListBuilder.create().texOffs(16, 22).addBox(-4F, 0F, -2F, 8F, 6F, 4F), PartPose.offset(0F, WAIST_Y, 0F));
        waist.addOrReplaceChild(OVL, CubeListBuilder.create().texOffs(16, 38)
                .addBox(-4F, 0F, -2F, 8F, 6F, 4F, new CubeDeformation(OVERLAY)), PartPose.ZERO);

        // arms: joint 4 px below the shoulder pivot (the vanilla arm box runs y -2..10)
        limb(root, "right_arm", PartPose.offset(-5F, slim ? 2.5F : 2F, 0F), slim ? -2F : -3F, -2F, aw, 6F, 40, 16, 40, 32, FORE, ELBOW);
        limb(root, "left_arm", PartPose.offset(5F, slim ? 2.5F : 2F, 0F), -1F, -2F, aw, 6F, 32, 48, 48, 48, FORE, ELBOW);
        // legs: joint 6 px below the hip pivot (the vanilla leg box runs y 0..12)
        limb(root, "right_leg", PartPose.offset(-1.9F, 12F, 0F), -2F, 0F, 4F, 6F, 0, 16, 0, 32, SHIN, KNEE);
        limb(root, "left_leg", PartPose.offset(1.9F, 12F, 0F), -2F, 0F, 4F, 6F, 16, 48, 0, 48, SHIN, KNEE);
        return LayerDefinition.create(mesh, 64, 64);
    }

    /**
     * @param x0   the limb box's x (vanilla, relative to the pivot); width w, depth 4, z -2
     * @param y0   the limb box's top y; the joint is at y0 + half
     * @param half the height of each half (the full limb is 12 px)
     */
    private static void limb(PartDefinition root, String name, PartPose pivot, float x0, float y0, float w, float half,
                             int u, int v, int ou, int ov, String lowerName, String jointName) {
        float jx = x0 + w / 2F;          // joint centre x (local)
        float jy = y0 + half;            // joint y (local)
        int vs = (int) half;             // texture rows of the upper half
        PartDefinition upper = root.addOrReplaceChild(name,
                CubeListBuilder.create().texOffs(u, v).addBox(x0, y0, -2F, w, half, 4F), pivot);
        upper.addOrReplaceChild(OVL, CubeListBuilder.create().texOffs(ou, ov)
                .addBox(x0, y0, -2F, w, half, 4F, new CubeDeformation(OVERLAY)), PartPose.ZERO);
        PartDefinition lower = upper.addOrReplaceChild(lowerName,
                CubeListBuilder.create().texOffs(u, v + vs).addBox(-w / 2F, 0F, -2F, w, half, 4F), PartPose.offset(jx, jy, 0F));
        lower.addOrReplaceChild(OVL, CubeListBuilder.create().texOffs(ou, ov + vs)
                .addBox(-w / 2F, 0F, -2F, w, half, 4F, new CubeDeformation(OVERLAY)), PartPose.ZERO);
        PartDefinition joint = upper.addOrReplaceChild(jointName,
                CubeListBuilder.create().texOffs(u, v + 5).addBox(-w / 2F, -1F, -2F, w, 2F, 4F, new CubeDeformation(KNUCKLE)),
                PartPose.offset(jx, jy, 0F));
        joint.addOrReplaceChild(OVL, CubeListBuilder.create().texOffs(ou, ov + 5)
                .addBox(-w / 2F, -1F, -2F, w, 2F, 4F, new CubeDeformation(KNUCKLE_OVERLAY)), PartPose.ZERO);
    }
}
