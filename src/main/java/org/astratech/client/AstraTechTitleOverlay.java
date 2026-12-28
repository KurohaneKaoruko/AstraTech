package org.astratech.client;

import net.minecraft.client.gui.components.LogoRenderer;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.ScreenEvent;
import org.astratech.AstraTech;

/** Draws the project title after vanilla's now-transparent logo and edition layers. */
@EventBusSubscriber(modid = AstraTech.MOD_ID, value = Dist.CLIENT)
public final class AstraTechTitleOverlay {
    private static final ResourceLocation TITLE = ResourceLocation.fromNamespaceAndPath(
            AstraTech.MOD_ID, "textures/gui/title/astratech.png");
    private AstraTechTitleOverlay() {
    }

    @SubscribeEvent
    public static void renderTitle(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof TitleScreen screen)) {
            return;
        }

        int top = Math.max(4, Math.min(LogoRenderer.DEFAULT_HEIGHT_OFFSET, screen.height / 4 - 38));
        event.getGuiGraphics().blit(TITLE, (screen.width - LogoRenderer.LOGO_WIDTH) / 2,
                top, LogoRenderer.LOGO_WIDTH, 64,
                0.0F, 0.0F, 512, 128, 512, 128);
    }
}
