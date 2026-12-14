package com.createbuilders.cbmotion.client;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Client settings (config/cbmotion-client.toml). */
public final class CBMotionConfig {
    private CBMotionConfig() {}

    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue MOTION, EMOTES;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        MOTION = b.comment("Whole-body player motion (bent elbows and knees, gait, landings). Off: the split model stands",
                        "straight and moves like vanilla.")
                .define("motion", true);
        EMOTES = b.comment("Emotes from resource packs (assets/<namespace>/cbmotion/emotes/<id>.json, Emotecraft format), played",
                        "while a player is on the scoreboard team cb_emote_<id>. Off: those players are not animated by CBMotion.")
                .define("emotes", true);
        SPEC = b.build();
    }

    public static boolean motion() {
        return SPEC.isLoaded() ? MOTION.get() : true;
    }

    public static boolean emotes() {
        return SPEC.isLoaded() ? EMOTES.get() : true;
    }
}
