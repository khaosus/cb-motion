package com.createbuilders.cbmotion.client;

/**
 * One count per rendered frame, wrapping at 27720 like EMF's frame_counter (the program's dt and "already updated this
 * frame" checks rely on the same wrap). A second render of the same player in one frame (inventory preview) sees no
 * new frame, so its state doesn't advance twice.
 */
public final class FrameClock {
    private FrameClock() {}

    public static final int WRAP = 27720;
    private static int frame;

    public static void tick() {
        frame = (frame + 1) % WRAP;
    }

    public static int frame() {
        return frame;
    }
}
