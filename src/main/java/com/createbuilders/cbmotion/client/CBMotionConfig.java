package com.createbuilders.cbmotion.client;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Client settings (config/cbmotion-client.toml). */
public final class CBMotionConfig {
    private CBMotionConfig() {}

    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue MOTION, EMOTES, EYES, BLINK, GLANCE;
    private static final ModConfigSpec.IntValue EYE_DISTANCE;
    private static final ModConfigSpec.ConfigValue<String> LOOK_NAMES;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        MOTION = b.comment("Whole-body player motion (bent elbows and knees, gait, landings). Off: the split model stands",
                        "straight and moves like vanilla.")
                .define("motion", true);
        EMOTES = b.comment("Emotes from resource packs (assets/<namespace>/cbmotion/emotes/<id>.json, Emotecraft format), played",
                        "while a player is on the scoreboard team cb_emote_<id>. Off: those players are not animated by CBMotion.")
                .define("emotes", true);
        EYES = b.comment("Eyes on player faces, found from each skin's own face pixels (skins where that isn't clear keep the",
                        "vanilla face). Off: no eye, blink or glance drawing at all.")
                .define("eyes", true);
        BLINK = b.comment("Blinking. Skins that use Entity Texture Features' own skin blink are left to ETF.")
                .define("blink", true);
        GLANCE = b.comment("Pupils that slide: they lead head turns and glance around now and then.")
                .define("glance", true);
        EYE_DISTANCE = b.comment("Eyes are drawn on players within this many blocks of the camera.")
                .defineInRange("eyeDistance", 16, 1, 64);
        LOOK_NAMES = b.comment("Players whose name matches this regular expression also turn their eyes slightly toward you",
                        "when you are close (meant for NPC bodies, e.g. \"^npc_\"). Empty: nobody.")
                .define("lookAtViewerNames", "");
        SPEC = b.build();
    }

    public static boolean motion() {
        return SPEC.isLoaded() ? MOTION.get() : true;
    }

    public static boolean emotes() {
        return SPEC.isLoaded() ? EMOTES.get() : true;
    }

    public static boolean eyes() {
        return SPEC.isLoaded() ? EYES.get() : true;
    }

    public static boolean blink() {
        return SPEC.isLoaded() ? BLINK.get() : true;
    }

    public static boolean glance() {
        return SPEC.isLoaded() ? GLANCE.get() : true;
    }

    public static int eyeDistance() {
        return SPEC.isLoaded() ? EYE_DISTANCE.get() : 16;
    }

    public static String lookAtViewerNames() {
        return SPEC.isLoaded() ? LOOK_NAMES.get() : "";
    }
}
