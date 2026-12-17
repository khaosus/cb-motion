package com.createbuilders.cbmotion.client;

import com.createbuilders.cbmotion.CBMotion;
import com.createbuilders.cbmotion.client.rig.ArmorRig;
import com.createbuilders.cbmotion.client.rig.RigMesh;
import com.createbuilders.cbmotion.client.rig.RigModel;
import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderArmEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Client wiring: our rig layers, the model swap on both player renderers, the frame clock. */
public final class ClientInit {
    private ClientInit() {}

    public static final Logger LOG = LoggerFactory.getLogger("CBMotion");
    public static final ModelLayerLocation WIDE = new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(CBMotion.MOD_ID, "player"), "main");
    public static final ModelLayerLocation SLIM = new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(CBMotion.MOD_ID, "player_slim"), "main");
    public static final ModelLayerLocation ARMOR_INNER = new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(CBMotion.MOD_ID, "player"), "inner_armor");
    public static final ModelLayerLocation ARMOR_OUTER = new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(CBMotion.MOD_ID, "player"), "outer_armor");

    public static void init(IEventBus modBus) {
        ModLoadingContext.get().getActiveContainer().registerConfig(ModConfig.Type.CLIENT, CBMotionConfig.SPEC);
        modBus.addListener(ClientInit::layers);
        modBus.addListener(ClientInit::addLayers);
        modBus.addListener((net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent e) ->
                e.registerReloadListener(com.createbuilders.cbmotion.client.emote.EmoteLibrary.INSTANCE));
        NeoForge.EVENT_BUS.addListener(ClientInit::frame);
        NeoForge.EVENT_BUS.addListener(ClientInit::arm);
    }

    private static void layers(EntityRenderersEvent.RegisterLayerDefinitions e) {
        e.registerLayerDefinition(WIDE, () -> RigMesh.create(false));
        e.registerLayerDefinition(SLIM, () -> RigMesh.create(true));
        // vanilla LayerDefinitions: inner armor (leggings) inflated 0.5, outer 1.0
        e.registerLayerDefinition(ARMOR_INNER, () -> ArmorRig.create(new CubeDeformation(0.5F)));
        e.registerLayerDefinition(ARMOR_OUTER, () -> ArmorRig.create(new CubeDeformation(1.0F)));
    }

    /** Runs after every resource reload that rebuilds the renderers: put our model into both player renderers. */
    private static void addLayers(EntityRenderersEvent.AddLayers e) {
        for (PlayerSkin.Model skin : e.getSkins()) {
            if (!(e.getSkin(skin) instanceof PlayerRenderer renderer)) continue;
            boolean slim = skin == PlayerSkin.Model.SLIM;
            RigModel model = new RigModel(e.getContext().bakeLayer(slim ? SLIM : WIDE), slim);
            try {
                MODEL_FIELD.set(renderer, model);
                LOG.info("CBMotion rig on the {} player renderer", slim ? "slim" : "wide");
                int armor = 0;
                for (Object layer : (List<?>) LAYERS_FIELD.get(renderer)) {
                    if (layer.getClass() != HumanoidArmorLayer.class) continue;   // subclasses: another mod's own armor
                    INNER_FIELD.set(layer, new ArmorRig(e.getContext().bakeLayer(ARMOR_INNER)));
                    OUTER_FIELD.set(layer, new ArmorRig(e.getContext().bakeLayer(ARMOR_OUTER)));
                    armor++;
                }
                if (armor != 1) LOG.warn("CBMotion: {} vanilla armor layers on the {} player renderer (expected 1)", armor, slim ? "slim" : "wide");
            } catch (IllegalAccessException ex) {
                LOG.error("CBMotion could not replace the player model; players stay vanilla", ex);
            }
        }
        com.createbuilders.cbmotion.client.motion.MotionStore.clear();
        com.createbuilders.cbmotion.client.eyes.Eyes.clear();
    }

    private static final Field MODEL_FIELD, LAYERS_FIELD, INNER_FIELD, OUTER_FIELD;

    static {
        try {
            MODEL_FIELD = LivingEntityRenderer.class.getDeclaredField("model");
            MODEL_FIELD.setAccessible(true);
            LAYERS_FIELD = LivingEntityRenderer.class.getDeclaredField("layers");
            LAYERS_FIELD.setAccessible(true);
            // final instance fields: settable by reflection once accessible
            INNER_FIELD = HumanoidArmorLayer.class.getDeclaredField("innerModel");
            INNER_FIELD.setAccessible(true);
            OUTER_FIELD = HumanoidArmorLayer.class.getDeclaredField("outerModel");
            OUTER_FIELD.setAccessible(true);
        } catch (NoSuchFieldException ex) {
            throw new IllegalStateException("renderer field not found", ex);
        }
    }

    private static void frame(RenderFrameEvent.Pre e) {
        FrameClock.tick();
        FirstPerson.clear();
    }

    private static void arm(RenderArmEvent e) {
        FirstPerson.mark(e.getPlayer());
    }
}
