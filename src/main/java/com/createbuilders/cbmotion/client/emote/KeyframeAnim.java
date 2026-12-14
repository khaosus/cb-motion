package com.createbuilders.cbmotion.client.emote;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;

/**
 * One emote in the Emotecraft JSON format (the open format), played by playerAnimator's keyframe rules: the same port
 * as scripts/cbmotion/emotes.py (KeyframeAnimationPlayer.Axis of player-animation-lib 2.0.1, MIT): ease from the earlier
 * keyframe (or the later one with easeBeforeKeyframe), the lead-in from the default value at beginTick, the hold to
 * endTick and the return to the current pose by stopTick, loops (returnTick..endTick), 'turn', clampToRadian.
 */
public final class KeyframeAnim {
    static final String[] PARTS = {"head", "body", "torso", "rightArm", "leftArm", "rightLeg", "leftLeg"};
    static final String[] AXES = {"x", "y", "z", "pitch", "yaw", "roll", "bend", "axis"};
    static final int HEAD = 0, BODY = 1, TORSO = 2, RARM = 3, LARM = 4, RLEG = 5, LLEG = 6;
    static final int X = 0, Y = 1, Z = 2, PITCH = 3, YAW = 4, ROLL = 5, BEND = 6, AXIS = 7;
    /** playerAnimator AnimationBuilder defaults for x, y, z (angles default to 0) */
    private static final float[][] DEFAULT_POS = {{0, 0, 0}, {0, 0, 0}, {0, 0, 0}, {-5, 2, 0}, {5, 2, 0}, {-1.9F, 12, 0.1F}, {1.9F, 12, 0.1F}};
    private static final double PI = Math.PI;

    record Kf(int tick, double v, Ease ease) {}

    final int begin, end, stop, ret;
    final boolean loop, easeBefore;
    /** [part * 8 + axis]: keyframes sorted by tick, or null (the axis is left to the current pose) */
    private final Kf[][] frames = new Kf[PARTS.length * AXES.length][];

    private KeyframeAnim(int begin, int end, int stop, boolean loop, int ret, boolean easeBefore) {
        this.begin = begin; this.end = end; this.stop = stop; this.loop = loop; this.ret = ret; this.easeBefore = easeBefore;
    }

    static KeyframeAnim parse(Reader r) {
        JsonObject d = JsonParser.parseReader(r).getAsJsonObject();
        JsonObject e = d.getAsJsonObject("emote");
        int version = d.has("version") ? d.get("version").getAsInt() : 1;
        int begin = Math.max(geti(e, "beginTick", 0), 0);
        int endTick = e.get("endTick").getAsInt();
        int end = Math.max(begin + 1, endTick);
        int stop = geti(e, "stopTick", endTick);
        boolean loop = e.has("isLoop") && e.get("isLoop").getAsBoolean() && e.has("returnTick");
        int ret = loop ? e.get("returnTick").getAsInt() : 0;
        boolean easeBefore = e.has("easeBeforeKeyframe") && e.get("easeBeforeKeyframe").getAsBoolean();
        boolean degrees = !e.has("degrees") || e.get("degrees").getAsBoolean();
        KeyframeAnim a = new KeyframeAnim(begin, end, stop, loop, ret, easeBefore);
        List<List<Kf>> lists = new ArrayList<>();
        for (int i = 0; i < a.frames.length; i++) lists.add(null);
        for (JsonElement me : e.getAsJsonArray("moves")) {
            JsonObject m = me.getAsJsonObject();
            int tick = m.get("tick").getAsInt();
            Ease ez = Ease.of(m.has("easing") ? m.get("easing").getAsString() : "linear",
                    m.has("easingArg") ? m.get("easingArg").getAsFloat() : null);
            int turn = geti(m, "turn", 0);
            for (var en : m.entrySet()) {
                if (!en.getValue().isJsonObject()) continue;
                String part = en.getKey();
                if (version < 3 && part.equals("torso")) part = "body";
                int p = indexOf(PARTS, part);
                if (p < 0) continue;
                JsonObject vals = en.getValue().getAsJsonObject();
                for (int ax = 0; ax < AXES.length; ax++) {
                    if (!vals.has(AXES[ax])) continue;
                    double v = vals.get(AXES[ax]).getAsDouble();
                    boolean angle = ax >= PITCH;
                    if (angle && degrees) v = Math.toRadians(v);
                    add(lists, p * AXES.length + ax, new Kf(tick, v, ez));
                    if (angle && turn != 0) add(lists, p * AXES.length + ax, new Kf(tick, v + 2 * PI * turn, ez));
                }
            }
        }
        for (int k = 0; k < lists.size(); k++) {
            List<Kf> fr = lists.get(k);
            if (fr == null) continue;
            // AnimationBuilder.optimizeEmote: drop the middle of three equal keyframes (not across a loop's start)
            for (int i = 1; i < fr.size() - 1; ) {
                Kf p0 = fr.get(i - 1), p1 = fr.get(i), p2 = fr.get(i + 1);
                if (p0.v == p1.v && p1.v == p2.v && (!loop || p0.tick >= ret || p1.tick < ret)) fr.remove(i);
                else i++;
            }
            a.frames[k] = fr.toArray(new Kf[0]);
        }
        return a;
    }

    private static void add(List<List<Kf>> lists, int k, Kf kf) {
        List<Kf> fr = lists.get(k);
        if (fr == null) lists.set(k, fr = new ArrayList<>());
        fr.add(find(fr, kf.tick) + 1, kf);   // State.addKeyFrame: after any keyframe on the same tick
    }

    private static int find(List<Kf> fr, int tick) {
        int i = -1;
        for (int j = 0; j < fr.size(); j++) if (fr.get(j).tick <= tick) i = j;
        return i;
    }

    private static int find(Kf[] fr, int tick) {
        int i = -1;
        for (int j = 0; j < fr.length; j++) if (fr[j].tick <= tick) i = j;
        return i;
    }

    private static int geti(JsonObject o, String k, int def) {
        return o.has(k) ? o.get(k).getAsInt() : def;
    }

    private static int indexOf(String[] a, String s) {
        for (int i = 0; i < a.length; i++) if (a[i].equals(s)) return i;
        return -1;
    }

    boolean enabled(int part, int ax) {
        return frames[part * AXES.length + ax] != null;
    }

    double def(int part, int ax) {
        return ax <= Z ? DEFAULT_POS[part][ax] : 0.0;
    }

    /** KeyframeAnimationPlayer.Axis.getValueAtCurrentTick; current = the value without the emote */
    double value(int part, int ax, int tick, float delta, boolean loopStarted, double current) {
        Kf[] fr = frames[part * AXES.length + ax];
        if (fr == null) return current;
        boolean rot = ax >= PITCH;
        if (rot) current = clampRad(current);
        double dv = def(part, ax);
        int pos = find(fr, tick);
        Kf kb = before(fr, pos, tick, current, dv);
        if (loopStarted && kb.tick < ret) kb = before(fr, find(fr, end), tick, current, dv);
        Kf ka = after(fr, pos, tick, current, dv);
        if (loop && ka.tick > end) ka = after(fr, find(fr, ret - 1), tick, current, dv);
        int tb = kb.tick, ta = ka.tick;
        if (tb >= ta) {
            if (tick < tb) tb -= end - ret + 1;
            else ta += end - ret + 1;
        }
        double v;
        if (tb == ta) v = kb.v;
        else {
            double f = (tick + delta - tb) / (double) (ta - tb);
            Kf src = easeBefore ? ka : kb;
            v = kb.v + src.ease.apply(f) * (ka.v - kb.v);
        }
        return rot ? clampRad(v) : v;
    }

    private Kf before(Kf[] fr, int pos, int tick, double current, double dv) {
        if (pos == -1) {
            if (tick < begin) return new Kf(0, current, Ease.INOUTSINE);
            return tick < end ? new Kf(begin, dv, Ease.INOUTSINE) : new Kf(end, dv, Ease.INOUTSINE);
        }
        Kf f = fr[pos];
        if (!loop && tick >= end && pos == fr.length - 1 && f.tick < end) return new Kf(end, f.v, f.ease);
        return f;
    }

    private Kf after(Kf[] fr, int pos, int tick, double current, double dv) {
        if (fr.length > pos + 1) return fr[pos + 1];
        if (loop) return new Kf(end + 1, dv, Ease.INOUTSINE);
        if (tick < end && fr.length > 0) {
            Kf f = fr[fr.length - 1];
            return new Kf(end, f.v, f.ease);
        }
        if (tick >= end) return new Kf(stop, current, Ease.INOUTSINE);
        return tick >= begin ? new Kf(end, dv, Ease.INOUTSINE) : new Kf(begin, dv, Ease.INOUTSINE);
    }

    static double clampRad(double f) {
        double b = (f + PI) % (2 * PI);
        if (b < 0) b += 2 * PI;
        return b - PI;
    }

    /** playerAnimator Ease/Easing (easeFromString: unknown names are LINEAR) */
    interface Ease {
        double apply(double t);

        Ease LINEAR = t -> t;
        Ease INOUTSINE = io(t -> 1 - Math.cos(t * PI / 2));

        static Ease of(String name, Float arg) {
            String n = name == null ? "LINEAR" : name.toUpperCase(java.util.Locale.ROOT);
            if (n.startsWith("EASE")) n = n.substring(4);
            if (n.equals("LINEAR")) return LINEAR;
            if (n.equals("CONSTANT")) return t -> 0.0;
            String[] pres = {"INOUT", "IN", "OUT"};
            for (String pre : pres) {
                if (!n.startsWith(pre)) continue;
                Ease base = base(n.substring(pre.length()), arg);
                if (base == null) continue;
                return pre.equals("INOUT") ? io(base) : pre.equals("OUT") ? out(base) : base;
            }
            return LINEAR;
        }

        private static Ease base(String k, Float arg) {
            switch (k) {
                case "SINE": return t -> 1 - Math.cos(t * PI / 2);
                case "CUBIC": return t -> t * t * t;
                case "QUAD": return t -> t * t;
                case "QUART": return t -> t * t * t * t;
                case "QUINT": return t -> t * t * t * t * t;
                case "EXPO": return t -> Math.pow(2, 10 * (t - 1));
                case "CIRC": return t -> 1 - Math.sqrt(Math.max(0.0, 1 - t * t));
                case "BACK": {
                    double n2 = arg == null ? 1.70158 : arg * 1.70158;
                    return t -> t * t * ((n2 + 1) * t - n2);
                }
                case "ELASTIC": {
                    double n2 = arg == null ? 1.0 : arg;
                    return t -> 1 - Math.pow(Math.cos(t * PI / 2), 3) * Math.cos(t * n2 * PI);
                }
                case "BOUNCE": {
                    double n = arg == null ? 0.5 : arg;
                    return x -> Math.min(Math.min(7.5625 * x * x, 30.25 * n * Math.pow(x - 0.54545456, 2) + 1 - n),
                            Math.min(121 * n * n * Math.pow(x - 0.8181818, 2) + 1 - n * n,
                                    484 * n * n * n * Math.pow(x - 0.95454544, 2) + 1 - n * n * n));
                }
                default: return null;
            }
        }

        private static Ease io(Ease f) {
            return t -> t < 0.5 ? f.apply(t * 2) / 2 : 1 - f.apply((1 - t) * 2) / 2;
        }

        private static Ease out(Ease f) {
            return t -> 1 - f.apply(1 - t);
        }
    }
}
