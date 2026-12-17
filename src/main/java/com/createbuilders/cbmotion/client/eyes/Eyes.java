package com.createbuilders.cbmotion.client.eyes;

import com.createbuilders.cbmotion.client.CBMotionConfig;
import com.createbuilders.cbmotion.client.FrameClock;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.opengl.GL11;

/**
 * Eyes + blinking (docs/CBMOTION_EYES_DESIGN.md). Per skin: {@link EyeDetector} finds the eyes once, and we bake a few
 * zero-depth cubes whose front faces sample the skin's own pixels (white covers, a sliding pupil, lids). Per frame:
 * the cubes are drawn in the head's pose into the model's own vertex consumer (same texture, no extra draw call, no
 * allocation). The look follows scripts/npc-eyes/build.py's tracking mode (same constants).
 */
public final class Eyes {
    private Eyes() {}

    // build.py --track defaults
    private static final double EASE = 7.0, LEAD = 10.0, GAZE = 35.0, CONV = 0.3, NEAR = 2.0, FAR = 8.0;
    // z of each layer, in pixels: face front is -4, the hat layer -4.5 (build.py: white -4.06, pupil -4.12)
    private static final float ZW = -4.06F, ZP = -4.12F, ZL = -4.16F;
    private static final EnumSet<Direction> NORTH = EnumSet.of(Direction.NORTH);

    /** baked cubes for one skin; NONE = no eyes */
    static final class Geo {
        final EyeDetector.Result r;
        final ModelPart.Cube[] whites;          // per eye: lo + hi columns, sampling the white pixel
        final ModelPart.Cube[] pupils;          // per eye: one cube at the painted pupil column
        final ModelPart.Cube[] lidsFull, lidsHalf;
        final float[][] range = new float[2][3]; // per eye: min / max shift in px, centre offset
        final int[] inward = new int[2];

        /** the "no eyes" sentinel */
        Geo() {
            r = null;
            whites = pupils = lidsFull = lidsHalf = new ModelPart.Cube[0];
        }

        Geo(EyeDetector.Result r) {
            this.r = r;
            EyeDetector.Eye[] es = {r.left(), r.right()};
            whites = new ModelPart.Cube[4]; pupils = new ModelPart.Cube[2];
            lidsFull = new ModelPart.Cube[4]; lidsHalf = new ModelPart.Cube[4];
            int top = r.row(), h = r.height();
            for (int i = 0; i < 2; i++) {
                EyeDetector.Eye e = es[i];
                int k = 0;
                for (int c : new int[] {e.lo(), e.hi()}) {
                    whites[i * 2 + k] = cube(8 + e.white(), 8 + top, c, top, h, ZW);
                    int lu = c == e.lo() ? e.lidU0() : e.lidU1(), lv = c == e.lo() ? e.lidV0() : e.lidV1();
                    lidsFull[i * 2 + k] = cube(lu, lv, c, top, h, ZL, 1);
                    lidsHalf[i * 2 + k] = cube(lu, lv, c, top, 1, ZL, 1);
                    k++;
                }
                pupils[i] = cube(8 + e.pupil(), 8 + top, e.pupil(), top, h, ZP);
                range[i][0] = e.lo() - e.pupil();
                range[i][1] = e.hi() - e.pupil();
                range[i][2] = (e.lo() + e.hi()) / 2F - e.pupil();      // +-0.5: the pupil rests centred in its 2-px eye
                inward[i] = e.hi() < 4 ? 1 : -1;                       // the nose is between columns 3 and 4
            }
        }

        /** a 1 px wide, h px tall, 0 deep cube on face column col, row row, at depth z, front face sampling (u, v) */
        private static ModelPart.Cube cube(int u, int v, int col, int row, int h, float z) {
            return cube(u, v, col, row, h, z, h);
        }

        /** uvH: texture rows sampled (1 = one pixel stretched over the cube, for lids) */
        private static ModelPart.Cube cube(int u, int v, int col, int row, int h, float z, int uvH) {
            // face column c <-> model x [c-4, c-3]; face row r <-> model y [r-8, r-7] (vanilla head box -4,-8,-4 8x8x8)
            float texH = 64F * h / uvH;
            return new ModelPart.Cube(u, Math.round(v * h / (float) uvH), col - 4F, row - 8F, z, 1F, h, 0F, 0F, 0F, 0F,
                    false, 64F, texH, NORTH);
        }
    }

    private static final Geo NONE = new Geo();

    private static final Map<ResourceLocation, Geo> CACHE = new HashMap<>();
    private static final Map<ResourceLocation, Integer> RETRY = new HashMap<>();

    /** per-player look/blink state */
    static final class State {
        int frame = -1;
        long lastNanos;
        double hy, ex, cv;           // slow copy of head yaw, eased gaze, eased convergence
        float nextBlink = -1, blinkStart = -1;
        int blinks;
    }

    private static final Map<AbstractClientPlayer, State> STATE = new WeakHashMap<>();
    private static Pattern lookPattern;
    private static String lookSource;

    public static void clear() {
        CACHE.clear();
        RETRY.clear();
        STATE.clear();
    }

    /** Draws the eyes on the head part's pose (call after the model drew itself). */
    public static void render(AbstractClientPlayer p, ModelPart head, PoseStack ps, VertexConsumer buf, int light,
                              int overlay, int color, float age, float netHeadYaw) {
        if (p == null || !CBMotionConfig.eyes() || !head.visible || head.skipDraw) return;
        if (p.isInvisible() || p.isSpectator()) return;
        if (coversFace(p.getItemBySlot(EquipmentSlot.HEAD))) return;
        Minecraft mc = Minecraft.getInstance();
        var cam = mc.getCameraEntity();
        double dist = cam == null ? 0 : cam.distanceTo(p);
        if (cam == p && mc.options.getCameraType().isFirstPerson()) return;
        if (dist > CBMotionConfig.eyeDistance()) return;
        Geo g = geo(p.getSkin().texture());
        if (g == NONE || g.r == null) return;

        State s = STATE.computeIfAbsent(p, k -> new State());
        boolean shut = p.isSleeping() || p.getPose() == Pose.SLEEPING || p.isDeadOrDying() || p.hurtTime > 6;
        int lids = shut ? 2 : (CBMotionConfig.blink() && g.r.blink() ? blink(s, p, age) : 0);
        if (FrameClock.frame() != s.frame) {                          // once per frame (inventory preview draws again)
            s.frame = FrameClock.frame();
            long now = System.nanoTime();
            double dt = s.lastNanos == 0 ? 0 : Math.min(0.25, (now - s.lastNanos) / 1e9);
            s.lastNanos = now;
            look(s, p, age, netHeadYaw, dist, dt);
        }

        ps.pushPose();
        head.translateAndRotate(ps);
        PoseStack.Pose pose = ps.last();
        if (lids != 2) {
            for (ModelPart.Cube c : g.whites) c.compile(pose, buf, light, overlay, color);
            for (int i = 0; i < 2; i++) {
                float dx = CBMotionConfig.glance()
                        ? (float) Math.max(g.range[i][0], Math.min(g.range[i][1], g.range[i][2] - 0.5 * s.ex + g.inward[i] * s.cv))
                        : 0F;
                ps.pushPose();
                ps.translate(dx / 16F, 0F, 0F);
                g.pupils[i].compile(ps.last(), buf, light, overlay, color);
                ps.popPose();
            }
        }
        if (lids > 0) for (ModelPart.Cube c : (lids == 2 || g.r.height() == 1 ? g.lidsFull : g.lidsHalf)) c.compile(pose, buf, light, overlay, color);
        ps.popPose();
    }

    /** 0 open, 1 half shut, 2 shut. Every 2.5-6 s (seeded per player), 4 ticks: half, shut, shut, half; 1 in 8 double. */
    private static int blink(State s, AbstractClientPlayer p, float age) {
        if (s.nextBlink < 0 || age < s.blinkStart - 200) s.nextBlink = age + 20 + rnd(p, s.blinks++) * 100;   // first, or age jumped
        if (s.blinkStart < 0 && age >= s.nextBlink) s.blinkStart = age;
        if (s.blinkStart < 0) return 0;
        float t = age - s.blinkStart;
        if (t >= 4) {
            s.blinkStart = -1;
            boolean twice = rnd(p, s.blinks++) < 0.125;
            s.nextBlink = age + (twice ? 3 : 50 + rnd(p, s.blinks++) * 70);
            return 0;
        }
        return t < 1 || t >= 3 ? 1 : 2;
    }

    /** deterministic 0..1 per player and blink count (no Random, no allocation) */
    private static float rnd(AbstractClientPlayer p, int n) {
        long x = p.getUUID().getLeastSignificantBits() ^ (n * 0x9E3779B97F4A7C15L);
        x ^= x >>> 33; x *= 0xff51afd7ed558ccdL; x ^= x >>> 33; x *= 0xc4ceb9fe1a85ec53L; x ^= x >>> 33;
        return (x >>> 40) / (float) (1L << 24);
    }

    /** build.py LOOK_TRACK: gaze from the head's turn, a lead during turns, the 1/4-rate idle glance, convergence */
    private static void look(State s, AbstractClientPlayer p, float age, float headYaw, double dist, double dt) {
        s.hy = s.hy + (headYaw - s.hy) * Math.min(1, dt * 2.5);
        double hv = headYaw - s.hy;
        double hg = clamp(headYaw / GAZE, -1, 1);
        int id = p.getId();
        double eg = Math.sin(age * 0.045 + id * 0.37);
        double gl = (clamp((eg - 0.86) * 12, 0, 1) - clamp((-eg - 0.86) * 12, 0, 1))
                * clamp((Math.sin(age * 0.01125 + id * 0.0925) - 0.8) * 12, 0, 1);
        double et = clamp(hg + hv / LEAD + gl, -1, 1);
        s.ex = s.ex + (et - s.ex) * Math.min(1, dt * EASE);
        double cvT = looksAtViewer(p) ? CONV * clamp((FAR - dist) / (FAR - NEAR), 0, 1) : 0;
        s.cv = s.cv + (cvT - s.cv) * Math.min(1, dt * 4);
        if (!Double.isFinite(s.ex)) s.ex = 0;
        if (!Double.isFinite(s.cv)) s.cv = 0;
        if (!Double.isFinite(s.hy)) s.hy = 0;
    }

    private static boolean looksAtViewer(AbstractClientPlayer p) {
        String src = CBMotionConfig.lookAtViewerNames();
        if (src == null || src.isEmpty()) return false;
        if (!src.equals(lookSource)) {
            lookSource = src;
            try { lookPattern = Pattern.compile(src); } catch (RuntimeException e) { lookPattern = null; }
        }
        return lookPattern != null && lookPattern.matcher(p.getGameProfile().getName()).find();
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }

    /** a head-slot item that replaces or covers the face: anything but plain armor (skulls, pumpkins, custom head models) */
    static boolean coversFace(ItemStack st) {
        return !st.isEmpty() && !(st.getItem() instanceof ArmorItem);
    }

    /** the skin's eyes, detected once per texture; a skin still downloading is retried every 40 frames */
    private static Geo geo(ResourceLocation loc) {
        Geo g = CACHE.get(loc);
        if (g != null) return g;
        Integer at = RETRY.get(loc);
        if (at != null && Math.floorMod(FrameClock.frame() - at, FrameClock.WRAP) < 40) return NONE;
        int[] px = pixels(loc);
        if (px == null) {                                             // not uploaded yet: try again later
            RETRY.put(loc, FrameClock.frame());
            return NONE;
        }
        RETRY.remove(loc);
        EyeDetector.Result r = EyeDetector.detect(px);
        g = r == null ? NONE : new Geo(r);
        if (CACHE.size() > 512) CACHE.clear();
        CACHE.put(loc, g);
        return g;
    }

    /** the 64x64 skin as ARGB ints, or null when it isn't readable yet / isn't 64x64 */
    private static int[] pixels(ResourceLocation loc) {
        if (!RenderSystem.isOnRenderThread()) return null;
        AbstractTexture tex = Minecraft.getInstance().getTextureManager().getTexture(loc);
        NativeImage img = null;
        boolean own = false;
        try {
            if (tex instanceof DynamicTexture dyn && dyn.getPixels() != null) {
                img = dyn.getPixels();
            } else {
                int id = tex.getId();
                if (id <= 0) return null;
                RenderSystem.bindTexture(id);
                int w = GlStateManager._getTexLevelParameter(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
                int h = GlStateManager._getTexLevelParameter(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
                if (w != 64 || h != 64) return null;
                img = new NativeImage(64, 64, false);
                own = true;
                img.downloadTexture(0, false);
            }
            if (img.getWidth() != 64 || img.getHeight() != 64) return null;
            int[] px = new int[64 * 64];
            boolean any = false;
            for (int y = 0; y < 64; y++)
                for (int x = 0; x < 64; x++) {
                    int abgr = img.getPixelRGBA(x, y);              // NativeImage stores ABGR
                    int argb = (abgr & 0xFF00FF00) | ((abgr & 0xFF) << 16) | ((abgr >> 16) & 0xFF);
                    px[y * 64 + x] = argb;
                    if (y >= 8 && y < 16 && x >= 8 && x < 16 && (argb >>> 24) != 0) any = true;
                }
            return any ? px : null;                                   // an empty face: still downloading
        } catch (RuntimeException e) {
            return null;
        } finally {
            if (own && img != null) img.close();
        }
    }
}
