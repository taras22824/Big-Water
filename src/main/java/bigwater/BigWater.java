package bigwater;

import java.lang.reflect.Field;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockFluidRenderer;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.TextureStitchEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/** 1.12.2 port of Big Water by Tec (https://github.com/Tectato/BigWater), CC0. */
@Mod(modid = "bigwater", name = "Big Water", version = "1.0.0", clientSideOnly = true,
        acceptedMinecraftVersions = "[1.12.2]")
public class BigWater {

    static final String[] NAMES = {"water_still", "water_flow", "lava_still", "lava_flow"};

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onStitch(TextureStitchEvent.Pre event) {
        for (String name : NAMES) {
            event.getMap().registerSprite(new ResourceLocation("bigwater", "blocks/" + name));
        }
    }

    /** Swaps the vanilla fluid renderer for ours. The field is found by type, so no mixins are needed. */
    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        BlockRendererDispatcher dispatcher = mc.getBlockRendererDispatcher();
        try {
            for (Field field : BlockRendererDispatcher.class.getDeclaredFields()) {
                if (field.getType() == BlockFluidRenderer.class) {
                    field.setAccessible(true);
                    field.set(dispatcher, new BigFluidRenderer(mc.getBlockColors()));
                    return;
                }
            }
        } catch (IllegalAccessException e) {
            throw new RuntimeException("Big Water: cannot replace the fluid renderer", e);
        }
        throw new RuntimeException("Big Water: fluid renderer field not found");
    }
}
