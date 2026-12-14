package com.createbuilders.cbmotion.client.emote;

import com.createbuilders.cbmotion.client.ClientInit;
import java.io.Reader;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;

/**
 * Emotes come from resource packs: assets/&lt;namespace&gt;/cbmotion/emotes/&lt;id&gt;.json (Emotecraft JSON). A reload only
 * indexes the file names; each emote is parsed the first time a player plays it (no load-time cost per emote).
 * Ids are the file names (a-z0-9_); if two namespaces have the same id, the top resource pack wins, then the
 * namespace sorted first. Render thread only.
 */
public final class EmoteLibrary implements ResourceManagerReloadListener {
    public static final EmoteLibrary INSTANCE = new EmoteLibrary();
    private static final String DIR = "cbmotion/emotes";

    private final Map<String, ResourceLocation> index = new HashMap<>();
    private final Map<String, Optional<KeyframeAnim>> parsed = new HashMap<>();

    private EmoteLibrary() {}

    @Override
    public void onResourceManagerReload(ResourceManager rm) {
        index.clear();
        parsed.clear();
        rm.listResources(DIR, rl -> rl.getPath().endsWith(".json")).keySet().stream().sorted().forEach(rl -> {
            String file = rl.getPath().substring(DIR.length() + 1);
            if (file.contains("/")) return;
            String id = file.substring(0, file.length() - 5);
            if (id.matches("[a-z0-9_]+")) index.putIfAbsent(id, rl);
        });
        ClientInit.LOG.info("CBMotion: {} emote(s) in resource packs", index.size());
    }

    /** the emote, or null if there is none with this id or it does not parse (logged once) */
    public KeyframeAnim get(String id) {
        Optional<KeyframeAnim> o = parsed.get(id);
        if (o == null) {
            o = Optional.empty();
            ResourceLocation rl = index.get(id);
            if (rl != null) {
                Optional<Resource> res = Minecraft.getInstance().getResourceManager().getResource(rl);
                if (res.isPresent()) {
                    try (Reader r = res.get().openAsReader()) {
                        o = Optional.of(KeyframeAnim.parse(r));
                    } catch (Exception ex) {
                        ClientInit.LOG.warn("CBMotion: emote {} ({}) does not load: {}", id, rl, ex.toString());
                    }
                }
            }
            parsed.put(id, o);
        }
        return o.orElse(null);
    }
}
