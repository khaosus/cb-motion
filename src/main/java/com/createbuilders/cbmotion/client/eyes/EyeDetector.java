package com.createbuilders.cbmotion.client.eyes;

/**
 * Finds a skin's eyes from its pixels (no Minecraft types, so it can be checked offline). Input: the 64x64 skin as
 * ARGB ints, row-major ({@code px[y * 64 + x]}). Face front = x 8-15, y 8-15; hat front = x 40-47, y 8-15.
 *
 * Rule (docs/CBMOTION_EYES_DESIGN.md): the face row (2-6) with the clearest mirrored pair of white + pupil pixels at
 * columns (a, a+1) and (6-a, 7-a): luminance gap >= 50, or a colour gap >= 40 with the more saturated pixel as the
 * pupil; the pupil off the skin tone; both eyes alike. The same pair in the next row makes the eye 2 px tall. Anything
 * else, or an opaque hat pixel over an eye, means "no eyes": the face stays vanilla.
 */
public final class EyeDetector {
    private EyeDetector() {}

    /** One eye: white and pupil columns (0-7 on the face), lid source pixel per column (absolute skin x, y). */
    public record Eye(int white, int pupil, int lidU0, int lidV0, int lidU1, int lidV1) {
        public int lo() { return Math.min(white, pupil); }
        public int hi() { return Math.max(white, pupil); }
    }

    /** row = top eye row on the face (0-7), height 1 or 2; blink = false when ETF's own skin blink is set */
    public record Result(int row, int height, Eye left, Eye right, boolean blink) {}

    static final int LUM_GAP = 50, COLOUR_GAP = 40, SKIN_NEAR = 40, LID_NEAR = 60, MATCH = 60, BAR_NEAR = 20;

    /** null = no eyes (or not sure). */
    public static Result detect(int[] px) {
        if (px == null || px.length != 64 * 64) return null;
        int skin = skinTone(px);
        if (skin == 0) return null;                                   // transparent / empty face: not loaded yet
        int bestR = -1, bestA = -1;
        double best = 0;
        for (int[] tier : new int[][] {{1}})                      // columns 1-2 / 5-6 only (edge/inner pairs were hair, beards)
            if (bestR < 0)
                for (int a : tier)
                    for (int r = 2; r <= 6; r++) {                  // left eye cols a, a+1; right 6-a, 7-a
                        double sc = score(px, r, a, skin);
                        if (sc > best) { best = sc; bestR = r; bestA = a; }
                    }
        if (bestR < 0) return null;
        int r = bestR, a = bestA;
        Eye l = pair(px, r, new int[] {a, a + 1}, skin), rr = pair(px, r, new int[] {6 - a, 7 - a}, skin);
        if (l == null || rr == null) return null;
        // a second white/pupil row right below with the same columns and colours: a 2 px tall eye
        int h = 1;
        if (r < 7 && score(px, r + 1, a, skin) > 0 && same(px, r, r + 1, l) && same(px, r, r + 1, rr)) h = 2;
        if (hatCovers(px, r, h, l) || hatCovers(px, r, h, rr)) return null;
        return new Result(r, h, l, rr, !etfBlinks(px));
    }

    /**
     * How clearly face row r holds two white + pupil eyes at cols (a, a+1) and (6-a, 7-a): the smaller of the two eyes'
     * contrasts, doubled when both whites are off the skin tone (real eye whites, not a brow or lash row over skin);
     * 0 when it isn't a pair (no contrast, a pupil on the skin tone, the two whites don't match, or a hat-layer
     * pixel over it). The pupils may
     * differ in colour and sit on either side (looking sideways).
     */
    static double score(int[] px, int r, int a, int skin) {
        int l0 = face(px, a, r), l1 = face(px, a + 1, r), r0 = face(px, 6 - a, r), r1 = face(px, 7 - a, r);
        for (int c : new int[] {l0, l1, r0, r1}) if (alpha(c) < 255) return 0;
        for (int c : new int[] {a, a + 1, 6 - a, 7 - a})              // hair/mask on the hat layer over this row: not the eyes
            if (alpha(px[(8 + r) * 64 + 40 + c]) > 0) return 0;
        double cl = contrast(l0, l1), cr = contrast(r0, r1);
        if (cl <= 0 || cr <= 0) return 0;
        int wl = pupilOf(l0, l1) == l0 ? l1 : l0, wr = pupilOf(r0, r1) == r0 ? r1 : r0;
        int pl = wl == l0 ? l1 : l0, pr = wr == r0 ? r1 : r0;
        if (dist(wl, wr) > MATCH) return 0;
        if (dist(pl, skin) <= SKIN_NEAR || dist(pr, skin) <= SKIN_NEAR) return 0;
        boolean whites = dist(wl, skin) > SKIN_NEAR && dist(wr, skin) > SKIN_NEAR;
        // dot eyes (the "white" is skin): the dot sits on the inner column; an outer dark pixel next to skin is a hair strand
        if (!whites && (pl == l0 || pr == r1)) return 0;
        // the nose bridge between the eyes (cols 3, 4): never the pupil colour (glasses frames), and not the white colour
        // when the whites are real whites off the skin (a visor bar); skin-coloured "whites" (dot eyes) sit next to skin
        for (int c : new int[] {face(px, 3, r), face(px, 4, r)}) {
            if (dist(c, pl) <= SKIN_NEAR || dist(c, pr) <= SKIN_NEAR) return 0;
            if (whites && (dist(c, wl) <= BAR_NEAR || dist(c, wr) <= BAR_NEAR)) return 0;
        }
        return Math.min(cl, cr) * (whites ? 2 : 1);
    }

    /** > 0 when two pixels read as white + pupil: luminance gap, else colour gap */
    static double contrast(int p, int q) {
        int g = Math.abs(lum(p) - lum(q));
        if (g >= LUM_GAP) return g;
        double d = dist(p, q);
        return d >= COLOUR_GAP ? d / 2 : 0;
    }

    static int pupilOf(int p, int q) {
        if (Math.abs(lum(p) - lum(q)) >= LUM_GAP) return lum(p) < lum(q) ? p : q;
        return sat(p) > sat(q) ? p : q;
    }

    static boolean same(int[] px, int r1, int r2, Eye e) {
        return dist(face(px, e.white(), r1), face(px, e.white(), r2)) <= MATCH
                && dist(face(px, e.pupil(), r1), face(px, e.pupil(), r2)) <= MATCH;
    }

    /** the most common opaque colour (within 24) of the face's centre columns (2-5), rows 3-7 (below the hair, around
     * the nose): the skin tone; 0 if no colour covers 4 of those 20 pixels */
    static int skinTone(int[] px) {
        int best = 0, bestN = 0;
        for (int y = 11; y <= 15; y++)
            for (int x = 10; x <= 13; x++) {
                int c = px[y * 64 + x];
                if (alpha(c) < 255) continue;
                int n = 0;
                for (int y2 = 11; y2 <= 15; y2++)
                    for (int x2 = 10; x2 <= 13; x2++)
                        if (alpha(px[y2 * 64 + x2]) == 255 && dist(px[y2 * 64 + x2], c) <= 24) n++;
                if (n > bestN) { bestN = n; best = c; }
            }
        return bestN >= 4 ? best : 0;
    }

    static Eye pair(int[] px, int r, int[] g, int skin) {
        int a = g[0], b = g[1], pa = face(px, a, r), pb = face(px, b, r);
        int white, pupil;
        if (Math.abs(lum(pa) - lum(pb)) >= LUM_GAP) {
            white = lum(pa) > lum(pb) ? a : b;
        } else if (dist(pa, pb) >= COLOUR_GAP) {
            white = sat(pa) < sat(pb) ? a : b;
        } else {
            return null;                                              // two alike pixels: eyebrow or dark eye, not sure
        }
        pupil = white == a ? b : a;
        int bridge = b < 4 ? b + 1 : a - 1;                            // the face pixel on the nose side of this eye
        int[] l0 = lid(px, a, r, bridge), l1 = lid(px, b, r, bridge);
        return new Eye(white, pupil, l0[0], l0[1], l1[0], l1[1]);
    }

    /**
     * The lid's texture pixel: the pixel above the eye when it is skin-like (close to the nose-bridge pixel beside the
     * eye), else the nose-bridge pixel itself (lab 12-16: the face's most common colour was a beard on Gearheart).
     */
    static int[] lid(int[] px, int c, int r, int bridge) {
        int above = face(px, c, r - 1), side = face(px, bridge, r);
        if (r > 0 && alpha(above) == 255 && dist(above, side) <= LID_NEAR) return new int[] {8 + c, 8 + r - 1};
        return new int[] {8 + bridge, 8 + r};
    }

    static boolean hatCovers(int[] px, int r, int h, Eye e) {
        for (int y = r; y < r + h; y++)
            for (int c = e.lo(); c <= e.hi(); c++)
                if (alpha(px[(8 + y) * 64 + 40 + c]) > 0) return true;
        return false;
    }

    /**
     * ETF's skin features: the marker pixels (red 1,16; green 2,16; blue 0,18; white 3,18; checked against our own
     * ETF-blinking NPC skins, scripts/npc-skins/blink, verified in game 12-10) plus a blink choice at 52,16. Such a skin
     * blinks through ETF; we don't add a second blink (lab 12-16: red/blue were swapped here, NPCs blinked twice).
     */
    static boolean etfBlinks(int[] px) {
        boolean marker = rgb(px[16 * 64 + 1]) == 0xFF0000 && rgb(px[16 * 64 + 2]) == 0x00FF00
                && rgb(px[18 * 64]) == 0x0000FF && rgb(px[18 * 64 + 3]) == 0xFFFFFF
                && alpha(px[16 * 64 + 1]) == 255 && alpha(px[18 * 64]) == 255;
        return marker && alpha(px[16 * 64 + 52]) > 0;
    }

    static int face(int[] px, int c, int r) { return px[(8 + r) * 64 + 8 + c]; }
    static int alpha(int c) { return c >>> 24; }
    static int rgb(int c) { return c & 0xFFFFFF; }
    static int lum(int c) { return (int) (0.3 * ((c >> 16) & 255) + 0.59 * ((c >> 8) & 255) + 0.11 * (c & 255)); }

    static double dist(int p, int q) {
        int dr = ((p >> 16) & 255) - ((q >> 16) & 255), dg = ((p >> 8) & 255) - ((q >> 8) & 255), db = (p & 255) - (q & 255);
        return Math.sqrt(dr * dr + dg * dg + db * db);
    }

    static double sat(int c) {
        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255, hi = Math.max(r, Math.max(g, b)), lo = Math.min(r, Math.min(g, b));
        return hi == 0 ? 0 : (hi - lo) / (double) hi;
    }
}
