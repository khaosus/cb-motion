package com.createbuilders.cbmotion.client.emote;

import com.createbuilders.cbmotion.client.CBMotionConfig;
import com.createbuilders.cbmotion.client.motion.MotionStore;
import com.createbuilders.cbmotion.client.motion.gen.PartPose;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.scores.PlayerTeam;
import org.joml.Matrix3d;
import org.joml.Vector3d;

/**
 * Plays an emote on a player while they are on the scoreboard team cb_emote_&lt;id&gt; (NPC bodies: cb_npcemote_&lt;id&gt;).
 * Teams are vanilla and sent to every client, so a server, a datapack or an op's /team command starts an emote that
 * everyone with CBMotion sees, with no server mod. Leaving the team stops it (RigModel eases back); a non-looping
 * emote ends by itself at its stopTick. The pose is the same composition as scripts/cbmotion/emotes.py pose():
 * playerAnimator's parts (pivots absolute, model px), its whole-body part (blocks, pivot 0.7 blocks up) and its body
 * bend (upper parts about the waist), on our rig: limb bends turn our forearm/shin, the chest's bend is undone for the
 * waist so the hips stay with the legs. Render thread only.
 */
public final class EmotePlayback {
    private EmotePlayback() {}

    static final String[] PREFIXES = {"cb_emote_", "cb_npcemote_"};
    private static final double PLAYER_SCALE = 0.9375;
    private static final double BODY_PIVOT = 16 * (1.501 - 0.7 / PLAYER_SCALE);   // model px (y down)
    private static final double BLOCK_PX = 16 / PLAYER_SCALE;
    private static final double WAIST_Y = 6.0;   // body bend pivot (playerAnimator rotateMatrixStack)

    private static final class Playing {
        final String id;
        final KeyframeAnim anim;
        float start;
        boolean done;

        Playing(String id, KeyframeAnim anim, float start) {
            this.id = id; this.anim = anim; this.start = start;
        }
    }

    private static final Map<Entity, Playing> PLAYING = new WeakHashMap<>();

    /** the emote id this player's team asks for, or null */
    static String teamEmote(AbstractClientPlayer player) {
        PlayerTeam t = player.getTeam();
        if (t == null) return null;
        String n = t.getName();
        for (String p : PREFIXES) if (n.startsWith(p) && n.length() > p.length()) return n.substring(p.length());
        return null;
    }

    /**
     * If an emote is playing on this player now: its pose into {@code out} (which holds the pose without the emote),
     * its limb bends and waist into {@code y}; true. Otherwise false and nothing is changed.
     */
    public static boolean apply(AbstractClientPlayer player, float ageInTicks, PartPose out, MotionStore.Yield y) {
        if (!CBMotionConfig.emotes()) return false;
        String id = teamEmote(player);
        Playing pl = PLAYING.get(player);
        if (id == null) {
            if (pl != null) PLAYING.remove(player);
            return false;
        }
        if (pl == null || !pl.id.equals(id)) {
            pl = new Playing(id, EmoteLibrary.INSTANCE.get(id), ageInTicks);
            PLAYING.put(player, pl);
        }
        if (pl.anim == null || pl.done) return false;
        float t = ageInTicks - pl.start;
        if (t < 0) {   // the entity's age went back: start over
            pl.start = ageInTicks;
            t = 0;
        }
        KeyframeAnim a = pl.anim;
        int tick = (int) t;
        float delta = t - tick;
        boolean loopStarted = false;
        if (a.loop && tick > a.end) {
            tick = a.ret + (tick - a.end - 1) % (a.end - a.ret + 1);
            loopStarted = true;
        } else if (!a.loop && tick >= a.stop) {
            pl.done = true;
            return false;
        }
        pose(a, tick, delta, loopStarted, out, y);
        return true;
    }

    private static final int[] LIMBS = {KeyframeAnim.RARM, KeyframeAnim.LARM, KeyframeAnim.RLEG, KeyframeAnim.LLEG};

    private static void pose(KeyframeAnim a, int tick, float d, boolean ls, PartPose p, MotionStore.Yield y) {
        final int X = KeyframeAnim.X, Y = KeyframeAnim.Y, Z = KeyframeAnim.Z, PITCH = KeyframeAnim.PITCH,
                YAW = KeyframeAnim.YAW, ROLL = KeyframeAnim.ROLL, BEND = KeyframeAnim.BEND, AXIS = KeyframeAnim.AXIS;
        // whole body (pre-flip entity frame -> model space: pitch and yaw flip sign, offsets (-x, -y, z) * 16 / scale)
        int B = KeyframeAnim.BODY;
        Matrix3d m = zyx(-v(a, B, PITCH, tick, d, ls, 0), -v(a, B, YAW, tick, d, ls, 0), v(a, B, ROLL, tick, d, ls, 0));
        Vector3d tr = new Vector3d(-v(a, B, X, tick, d, ls, 0) * BLOCK_PX, -v(a, B, Y, tick, d, ls, 0) * BLOCK_PX,
                v(a, B, Z, tick, d, ls, 0) * BLOCK_PX);
        // body bend (head, arms and chest about the waist); the torso cube bend = torso bend + body bend
        double bb = v(a, B, BEND, tick, d, ls, 0), ba = v(a, B, AXIS, tick, d, ls, 0);
        Matrix3d bBody = axisAngle(bb, Math.cos(ba), 0, -Math.sin(ba));
        int T = KeyframeAnim.TORSO;
        double tb = v(a, T, BEND, tick, d, ls, 0) + bb, ta = v(a, T, AXIS, tick, d, ls, 0) + ba;
        Matrix3d bTorso = axisAngle(tb, Math.cos(ta), 0, -Math.sin(ta));

        double[] cur = new double[6], res = new double[6];
        // head, arms, legs
        for (int part : new int[] {KeyframeAnim.HEAD, KeyframeAnim.RARM, KeyframeAnim.LARM, KeyframeAnim.RLEG, KeyframeAnim.LLEG}) {
            read(p, part, cur);
            Vector3d pos = new Vector3d(v(a, part, X, tick, d, ls, cur[0]), v(a, part, Y, tick, d, ls, cur[1]), v(a, part, Z, tick, d, ls, cur[2]));
            Matrix3d r = zyx(v(a, part, PITCH, tick, d, ls, cur[3]), v(a, part, YAW, tick, d, ls, cur[4]), v(a, part, ROLL, tick, d, ls, cur[5]));
            if (part == KeyframeAnim.HEAD || part == KeyframeAnim.RARM || part == KeyframeAnim.LARM)
                about(pos, r, bBody, new Vector3d(0, WAIST_Y, 0));
            whole(pos, r, m, tr);
            out(pos, r, res);
            write(p, part, res);
        }
        p.headwear_tx = p.head_tx; p.headwear_ty = p.head_ty; p.headwear_tz = p.head_tz;
        p.headwear_rx = p.head_rx; p.headwear_ry = p.head_ry; p.headwear_rz = p.head_rz;
        for (int i = 0; i < 4; i++) {
            y.bend[i][0] = (float) v(a, LIMBS[i], AXIS, tick, d, ls, 0);
            y.bend[i][1] = (float) v(a, LIMBS[i], BEND, tick, d, ls, 0);
        }
        // chest: the body part (pivot at the neck) turned about the waist by the cube bend; the waist child undoes it
        Vector3d tp = new Vector3d(v(a, T, X, tick, d, ls, p.body_tx), v(a, T, Y, tick, d, ls, p.body_ty), v(a, T, Z, tick, d, ls, p.body_tz));
        Matrix3d rt = zyx(v(a, T, PITCH, tick, d, ls, p.body_rx), v(a, T, YAW, tick, d, ls, p.body_ry), v(a, T, ROLL, tick, d, ls, p.body_rz));
        Vector3d w = rt.transform(new Vector3d(0, WAIST_Y, 0)).add(tp);
        Vector3d pos = new Vector3d(tp);
        Matrix3d r = new Matrix3d(rt);
        about(pos, r, bTorso, w);
        whole(pos, r, m, tr);
        out(pos, r, res);
        p.body_tx = res[0]; p.body_ty = res[1]; p.body_tz = res[2];
        p.body_rx = res[3]; p.body_ry = res[4]; p.body_rz = res[5];
        // waist = Rt^T Bt^T Rt
        Matrix3d wr = new Matrix3d(rt).transpose().mul(new Matrix3d(bTorso).transpose()).mul(rt);
        euler(wr, res);
        y.waist[0] = (float) res[0];
        y.waist[1] = (float) res[1];
        y.waist[2] = (float) res[2];
    }

    private static double v(KeyframeAnim a, int part, int ax, int tick, float d, boolean ls, double current) {
        return a.value(part, ax, tick, d, ls, current);
    }

    /** p, r turned by b about the point c */
    private static void about(Vector3d p, Matrix3d r, Matrix3d b, Vector3d c) {
        p.sub(c);
        b.transform(p);
        p.add(c);
        r.set(new Matrix3d(b).mul(r));
    }

    /** playerAnimator's whole-body part: turned by m about (0, BODY_PIVOT, 0), then moved by t */
    private static void whole(Vector3d p, Matrix3d r, Matrix3d m, Vector3d t) {
        p.y -= BODY_PIVOT;
        m.transform(p);
        p.y += BODY_PIVOT;
        p.add(t);
        r.set(new Matrix3d(m).mul(r));
    }

    /** ModelPart rotation order: Rz * Ry * Rx */
    private static Matrix3d zyx(double x, double y, double z) {
        return new Matrix3d().rotateZYX(z, y, x);
    }

    private static Matrix3d axisAngle(double ang, double x, double y, double z) {
        return new Matrix3d().rotation(ang, x, y, z);
    }

    private static void out(Vector3d p, Matrix3d r, double[] res) {
        res[0] = p.x; res[1] = p.y; res[2] = p.z;
        double[] e = new double[3];
        euler(r, e);
        res[3] = e[0]; res[4] = e[1]; res[5] = e[2];
    }

    /** ZYX angles (x, y, z) of m = Rz * Ry * Rx (JOML mCR = column C, row R) */
    static void euler(Matrix3d m, double[] e) {
        double sy = Math.max(-1.0, Math.min(1.0, -m.m02));
        double y = Math.asin(sy);
        if (Math.abs(sy) < 0.99999) {
            e[0] = Math.atan2(m.m12, m.m22);
            e[1] = y;
            e[2] = Math.atan2(m.m01, m.m00);
        } else {   // gimbal lock: z folded into x
            e[0] = Math.atan2(-m.m21, m.m11);
            e[1] = y;
            e[2] = 0;
        }
    }

    private static void read(PartPose p, int part, double[] c) {
        switch (part) {
            case KeyframeAnim.HEAD -> set(c, p.head_tx, p.head_ty, p.head_tz, p.head_rx, p.head_ry, p.head_rz);
            case KeyframeAnim.RARM -> set(c, p.right_arm_tx, p.right_arm_ty, p.right_arm_tz, p.right_arm_rx, p.right_arm_ry, p.right_arm_rz);
            case KeyframeAnim.LARM -> set(c, p.left_arm_tx, p.left_arm_ty, p.left_arm_tz, p.left_arm_rx, p.left_arm_ry, p.left_arm_rz);
            case KeyframeAnim.RLEG -> set(c, p.right_leg_tx, p.right_leg_ty, p.right_leg_tz, p.right_leg_rx, p.right_leg_ry, p.right_leg_rz);
            case KeyframeAnim.LLEG -> set(c, p.left_leg_tx, p.left_leg_ty, p.left_leg_tz, p.left_leg_rx, p.left_leg_ry, p.left_leg_rz);
            default -> throw new IllegalArgumentException("part " + part);
        }
    }

    private static void set(double[] c, double... v) {
        System.arraycopy(v, 0, c, 0, 6);
    }

    private static void write(PartPose p, int part, double[] r) {
        switch (part) {
            case KeyframeAnim.HEAD -> { p.head_tx = r[0]; p.head_ty = r[1]; p.head_tz = r[2]; p.head_rx = r[3]; p.head_ry = r[4]; p.head_rz = r[5]; }
            case KeyframeAnim.RARM -> { p.right_arm_tx = r[0]; p.right_arm_ty = r[1]; p.right_arm_tz = r[2]; p.right_arm_rx = r[3]; p.right_arm_ry = r[4]; p.right_arm_rz = r[5]; }
            case KeyframeAnim.LARM -> { p.left_arm_tx = r[0]; p.left_arm_ty = r[1]; p.left_arm_tz = r[2]; p.left_arm_rx = r[3]; p.left_arm_ry = r[4]; p.left_arm_rz = r[5]; }
            case KeyframeAnim.RLEG -> { p.right_leg_tx = r[0]; p.right_leg_ty = r[1]; p.right_leg_tz = r[2]; p.right_leg_rx = r[3]; p.right_leg_ry = r[4]; p.right_leg_rz = r[5]; }
            case KeyframeAnim.LLEG -> { p.left_leg_tx = r[0]; p.left_leg_ty = r[1]; p.left_leg_tz = r[2]; p.left_leg_rx = r[3]; p.left_leg_ry = r[4]; p.left_leg_rz = r[5]; }
            default -> throw new IllegalArgumentException("part " + part);
        }
    }
}
