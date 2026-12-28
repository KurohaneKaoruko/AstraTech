package org.astratech.client.orbital;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;

/** The screen owns placement and labels. All scene coordinates are local to the viewport. */
public final class OrbitalView {
    private static final OrbitPixels SKY = new OrbitPixels();

    private OrbitalView() {}

    public static void draw(GuiGraphics gfx, int x, int y, long ticks, float partial,
                            int equator, int inclined, int polar, int unassigned, int selected, int layers) {
        int[] pixels = SKY.render(ticks, partial, equator, inclined, polar, unassigned, selected, layers);
        Matrix4f pose = gfx.pose().last().pose();
        VertexConsumer out = gfx.bufferSource().getBuffer(RenderType.gui());
        // Emit one contiguous GUI batch. No per-pixel calls to GuiGraphics.fill or GL state changes.
        for (int row = 0, offset = 0; row < OrbitPixels.HEIGHT; row++, offset += OrbitPixels.WIDTH) {
            for (int start = 0, end; start < OrbitPixels.WIDTH; start = end) {
                int rgb = pixels[offset + start];
                end = start + 1;
                while (end < OrbitPixels.WIDTH && pixels[offset + end] == rgb) end++;
                int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
                out.vertex(pose, x + end, y + row, 0).color(r, g, b, 255).endVertex();
                out.vertex(pose, x + start, y + row, 0).color(r, g, b, 255).endVertex();
                out.vertex(pose, x + start, y + row + 1, 0).color(r, g, b, 255).endVertex();
                out.vertex(pose, x + end, y + row + 1, 0).color(r, g, b, 255).endVertex();
            }
        }
        gfx.flush();
    }
}
