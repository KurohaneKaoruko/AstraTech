package org.astratech.client;

import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import org.astratech.content.kiln.KilnBlockEntity;
import org.astratech.content.kiln.KilnMenu;
import org.astratech.content.kiln.KilnStructure;

public final class KilnScreen extends AbstractContainerScreen<KilnMenu> {
    private static final int CHARCOAL = 0xFF242628;
    private static final int COPPER = 0xFFC38A59;
    private static final int TEXT = 0xFFE9DED0;
    private static final int MUTED = 0xFFB8ADA0;
    private static final String[] SLOT_LABELS = {"input", "reductant", "output", "residue"};

    public KilnScreen(KilnMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 224;
        imageHeight = 180;
        titleLabelX = 12;
        titleLabelY = 8;
        inventoryLabelX = 31;
        inventoryLabelY = 92;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        graphics.fill(x, y, x + imageWidth, y + imageHeight, 0xFF111314);
        graphics.fill(x + 1, y + 1, x + imageWidth - 1, y + imageHeight - 1, COPPER);
        graphics.fill(x + 2, y + 2, x + imageWidth - 2, y + imageHeight - 2, CHARCOAL);
        graphics.fill(x + 10, y + 20, x + imageWidth - 10, y + 21, 0xFF614B3A);
        for (Slot slot : menu.slots) {
            int border = slot.index >= KilnBlockEntity.OUTPUT && slot.index < KilnMenu.MACHINE_SLOTS
                    ? 0xFF8E6343 : 0xFF555655;
            graphics.fill(x + slot.x - 1, y + slot.y - 1, x + slot.x + 17, y + slot.y + 17, border);
            graphics.fill(x + slot.x, y + slot.y, x + slot.x + 16, y + slot.y + 16, 0xFF121516);
            graphics.fill(x + slot.x, y + slot.y, x + slot.x + 16, y + slot.y + 1, 0xFF080A0B);
        }
        graphics.fill(x + 107, y + 42, x + 121, y + 45, COPPER);
        graphics.fill(x + 118, y + 39, x + 121, y + 48, COPPER);
        graphics.fill(x + 121, y + 41, x + 123, y + 46, COPPER);
        graphics.fill(x + 12, y + 58, x + 212, y + 64, 0xFF111314);
        graphics.fill(x + 13, y + 59, x + 13 + Math.round(menu.progressFraction() * 198), y + 63, COPPER);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, titleLabelX, titleLabelY, TEXT, false);
        graphics.drawString(font, Component.translatable("gui.astratech.kiln.help_marker"), 204, 8, COPPER, false);
        for (int index = 0; index < KilnMenu.MACHINE_SLOTS; index++) {
            Slot slot = menu.getSlot(index);
            drawCentered(graphics, Component.translatable("gui.astratech.kiln.slot." + SLOT_LABELS[index]),
                    slot.x + 8, 24, MUTED);
        }
        Component status = menu.status() == KilnBlockEntity.Status.INCOMPLETE ? structureStatus()
                : Component.translatable(menu.status().translationKey());
        String visibleStatus = status.getString();
        if (font.width(visibleStatus) > 200) {
            visibleStatus = font.plainSubstrByWidth(visibleStatus, 200 - font.width("…")) + "…";
        }
        graphics.drawString(font, visibleStatus, (imageWidth - font.width(visibleStatus)) / 2, 68, statusColor(), false);
        Component time = menu.durationTicks() == 0 ? Component.translatable("gui.astratech.kiln.no_recipe")
                : Component.translatable("gui.astratech.kiln.progress",
                        Math.min(menu.progressTicks(), menu.durationTicks()) / 20, menu.durationTicks() / 20);
        drawCentered(graphics, time, imageWidth / 2, 80, MUTED);
        graphics.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, MUTED, false);
    }

    private void drawCentered(GuiGraphics graphics, Component text, int centerX, int y, int color) {
        graphics.drawString(font, text, centerX - font.width(text) / 2, y, color, false);
    }

    private Component structureStatus() {
        KilnStructure.Inspection inspection = menu.inspection();
        String key = switch (inspection.failure()) {
            case MISSING_LINING -> "missing_lining";
            case BLOCKED_CHAMBER -> "blocked_chamber";
            case BLOCKED_FLUE -> "blocked_flue";
            case UNLOADED -> "unloaded";
            case FORMED -> null;
        };
        return key == null ? Component.translatable(menu.status().translationKey())
                : Component.translatable("gui.astratech.kiln.structure." + key,
                        inspection.position().getX(), inspection.position().getY(), inspection.position().getZ());
    }

    private int statusColor() {
        return switch (menu.status()) {
            case RUNNING -> 0xFFE5B47C;
            case READY -> 0xFFA6C597;
            case INCOMPLETE, INVALID_MATERIALS, ATMOSPHERE_FULL -> 0xFFE29A81;
            default -> TEXT;
        };
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
        if (isHovering(201, 5, 15, 15, mouseX, mouseY)) {
            renderWrappedTooltip(graphics, List.of(
                    Component.translatable("gui.astratech.kiln.help.inventory"),
                    Component.translatable("gui.astratech.kiln.help.withdraw"),
                    Component.translatable("gui.astratech.kiln.help.atmosphere")), mouseX, mouseY);
        } else if (menu.status() == KilnBlockEntity.Status.INCOMPLETE && isHovering(12, 66, 200, 13, mouseX, mouseY)) {
            renderWrappedTooltip(graphics, List.of(menu.inspection().message()), mouseX, mouseY);
        }
    }

    private void renderWrappedTooltip(GuiGraphics graphics, List<Component> lines, int mouseX, int mouseY) {
        graphics.renderTooltip(font, lines.stream().flatMap(line -> font.split(line, 216).stream()).toList(), mouseX, mouseY);
    }
}
