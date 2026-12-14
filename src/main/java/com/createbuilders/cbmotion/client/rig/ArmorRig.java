package com.createbuilders.cbmotion.client.rig;

import com.createbuilders.cbmotion.client.compat.PlayerAnimCompat;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.player.AbstractClientPlayer;
import org.joml.Vector3f;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.util.List;

/**
 * Armor that bends with the rig: vanilla's armor models with the same split as {@link RigMesh} (chest + waist, upper
 * limb halves on the vanilla parts, forearm/shin children at the joints). The armor layer copies the player's pose into
 * it with {@code copyPropertiesTo} (vanilla parts only); {@link RigModel#copyPropertiesTo} then copies the joints.
 * Armor halves overlap at the joint by the armor's inflation, which covers the outside of a bend; no knuckle box.
 */
public class ArmorRig extends HumanoidModel<AbstractClientPlayer> {
    final ModelPart waist;
    final ModelPart[] lower = new ModelPart[4];   // right arm, left arm, right leg, left leg

    public ArmorRig(ModelPart root) {
        super(root);
        waist = body.getChild(RigMesh.WAIST);
        lower[0] = rightArm.getChild(RigMesh.FORE);
        lower[1] = leftArm.getChild(RigMesh.FORE);
        lower[2] = rightLeg.getChild(RigMesh.SHIN);
        lower[3] = leftLeg.getChild(RigMesh.SHIN);
        PlayerAnimCompat.markUpper(body);
        for (ModelPart m : lower) dropCaps(m);
    }

    /**
     * The lower half box's top/bottom faces sample texture rows that belong to the upper half's sides (opaque on most
     * armor), which showed as a cap at the wrist/ankle where the armor's lower texture is see-through (diamond 12/13).
     * Drop them; armor renders without back-face culling, so the open end still reads as closed.
     */
    private static void dropCaps(ModelPart part) {
        try {
            for (Object cube : (List<?>) CUBES.get(part)) {
                Object[] polys = (Object[]) POLYS.get(cube);
                int keep = 0;
                for (Object poly : polys) if (Math.abs(((Vector3f) NORMAL.get(poly)).y()) < 0.5F) keep++;
                Object[] out = (Object[]) Array.newInstance(polys.getClass().getComponentType(), keep);
                int i = 0;
                for (Object poly : polys) if (Math.abs(((Vector3f) NORMAL.get(poly)).y()) < 0.5F) out[i++] = poly;
                POLYS.set(cube, out);
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            com.createbuilders.cbmotion.client.ClientInit.LOG.warn("CBMotion: armor caps kept ({})", ex.toString());
        }
    }

    private static final Field CUBES, POLYS, NORMAL;

    static {
        Field c = null, p = null, n = null;
        try {
            c = ModelPart.class.getDeclaredField("cubes");
            p = ModelPart.Cube.class.getDeclaredField("polygons");
            n = Class.forName("net.minecraft.client.model.geom.ModelPart$Polygon").getDeclaredField("normal");
            c.setAccessible(true);
            p.setAccessible(true);
            n.setAccessible(true);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            c = p = n = null;
        }
        CUBES = c;
        POLYS = p;
        NORMAL = n;
    }

    /** the rig's joints, after the vanilla parts were copied */
    void copyJoints(ModelPart rigWaist, ModelPart[] rigLower) {
        waist.copyFrom(rigWaist);
        // rotations only: a slim rig's forearm sits 0.5 px off the 4 px armor forearm's centre
        for (int i = 0; i < 4; i++) lower[i].setRotation(rigLower[i].xRot, rigLower[i].yRot, rigLower[i].zRot);
        for (ModelPart m : new ModelPart[] {body, rightArm, leftArm, rightLeg, leftLeg}) PlayerAnimCompat.unbend(m);
    }

    /** vanilla HumanoidModel.createMesh(d, 0) with split body, arms and legs; 64x32 like vanilla armor */
    public static LayerDefinition create(CubeDeformation d) {
        MeshDefinition mesh = HumanoidModel.createMesh(d, 0F);
        PartDefinition root = mesh.getRoot();
        PartDefinition body = root.addOrReplaceChild("body",
                CubeListBuilder.create().texOffs(16, 16).addBox(-4F, 0F, -2F, 8F, 6F, 4F, d), PartPose.ZERO);
        body.addOrReplaceChild(RigMesh.WAIST,
                CubeListBuilder.create().texOffs(16, 22).addBox(-4F, 0F, -2F, 8F, 6F, 4F, d), PartPose.offset(0F, RigMesh.WAIST_Y, 0F));
        limb(root, "right_arm", PartPose.offset(-5F, 2F, 0F), -3F, -2F, 40, 16, false, d, RigMesh.FORE);
        limb(root, "left_arm", PartPose.offset(5F, 2F, 0F), -1F, -2F, 40, 16, true, d, RigMesh.FORE);
        limb(root, "right_leg", PartPose.offset(-1.9F, 12F, 0F), -2F, 0F, 0, 16, false, d, RigMesh.SHIN);
        limb(root, "left_leg", PartPose.offset(1.9F, 12F, 0F), -2F, 0F, 0, 16, true, d, RigMesh.SHIN);
        return LayerDefinition.create(mesh, 64, 32);
    }

    /** 4 px wide limb (vanilla armor arms are wide for slim skins too), 6 + 6 px; joint at y0 + 6 */
    private static void limb(PartDefinition root, String name, PartPose pivot, float x0, float y0, int u, int v,
                             boolean mirror, CubeDeformation d, String lowerName) {
        CubeListBuilder up = CubeListBuilder.create().texOffs(u, v);
        CubeListBuilder lo = CubeListBuilder.create().texOffs(u, v + 6);
        if (mirror) {
            up.mirror();
            lo.mirror();
        }
        PartDefinition upper = root.addOrReplaceChild(name, up.addBox(x0, y0, -2F, 4F, 6F, 4F, d), pivot);
        upper.addOrReplaceChild(lowerName, lo.addBox(-2F, 0F, -2F, 4F, 6F, 4F, d), PartPose.offset(x0 + 2F, y0 + 6F, 0F));
    }
}
