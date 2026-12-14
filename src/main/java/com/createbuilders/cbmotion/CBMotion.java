package com.createbuilders.cbmotion;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

/**
 * CBMotion: whole-body player motion (split elbows/knees/waist, a gait from one phase, landings, reactions).
 * Client-only. On a dedicated server this class is loaded and does nothing; everything lives under {@code client/}.
 */
@Mod(CBMotion.MOD_ID)
public final class CBMotion {
    public static final String MOD_ID = "cbmotion";

    public CBMotion(IEventBus modBus, Dist dist) {
        if (dist.isClient()) {
            com.createbuilders.cbmotion.client.ClientInit.init(modBus);
        }
    }
}
