package org.astratech.client;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.silicon.SiliconFurnaceBlockEntity;
import org.astratech.content.silicon.SiliconFurnaceMenu;
import org.astratech.content.silicon.SiliconReductionProcess;

/** Compact furnace face: reactants, six recoverable product slots and the actual FE reserve. */
public final class SiliconFurnaceScreen extends AbstractContainerScreen<SiliconFurnaceMenu> {
    private static final int PANEL = 0xFF242628;
    private static final int COPPER = 0xFFC38A59;
    private static final int TEXT = 0xFFE9DED0;
    private static final int MUTED = 0xFFB8ADA0;
    private static final int WARNING = 0xFFE29A81;
    private static final int POWER = 0xFF81B4CF;

    public SiliconFurnaceScreen(SiliconFurnaceMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 224;
        imageHeight = 211;
        titleLabelX = 12;
        titleLabelY = 8;
        inventoryLabelX = 31;
        inventoryLabelY = 119;
    }

    @Override protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        graphics.fill(x, y, x + imageWidth, y + imageHeight, 0xFF111314);
        graphics.fill(x + 1, y + 1, x + imageWidth - 1, y + imageHeight - 1, COPPER);
        graphics.fill(x + 2, y + 2, x + imageWidth - 2, y + imageHeight - 2, PANEL);
        graphics.fill(x + 10, y + 20, x + 214, y + 21, 0xFF614B3A);
        graphics.fill(x + 9, y + 86, x + 215, y + 115, 0xFF191D1F);
        graphics.fill(x + 10, y + 99, x + 214, y + 100, 0xFF393D3E);
        for (Slot slot : menu.slots) {
            int border = slot.index >= SiliconFurnaceBlockEntity.OUTPUT_START
                    && slot.index < SiliconFurnaceMenu.MACHINE_SLOTS ? 0xFF8E6343 : 0xFF555655;
            graphics.fill(x + slot.x - 1, y + slot.y - 1, x + slot.x + 17, y + slot.y + 17, border);
            graphics.fill(x + slot.x, y + slot.y, x + slot.x + 16, y + slot.y + 16, 0xFF121516);
            graphics.fill(x + slot.x, y + slot.y, x + slot.x + 16, y + slot.y + 1, 0xFF080A0B);
        }
        graphics.fill(x + 88, y + 45, x + 111, y + 48, COPPER);
        graphics.fill(x + 108, y + 42, x + 111, y + 51, COPPER);
        graphics.fill(x + 111, y + 44, x + 114, y + 49, COPPER);
        graphics.fill(x + 202, y + 29, x + 213, y + 71, 0xFF111314);
        int energyHeight = Math.round(menu.energyFraction() * 40);
        graphics.fill(x + 203, y + 70 - energyHeight, x + 212, y + 70, POWER);
        graphics.fill(x + 12, y + 78, x + 212, y + 84, 0xFF111314);
        graphics.fill(x + 13, y + 79, x + 13 + Math.round(menu.progressFraction() * 198), y + 83, COPPER);
    }

    @Override protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, fit(title, 185), titleLabelX, titleLabelY, TEXT, false);
        graphics.drawString(font, "?", 205, 8, COPPER, false);
        drawCentered(graphics, Component.translatable("gui.astratech.silicon.quartz"), 28, 26, MUTED);
        drawCentered(graphics, Component.translatable("gui.astratech.silicon.carbon"), 76, 26, MUTED);
        drawCentered(graphics, Component.translatable("gui.astratech.silicon.products"), 156, 22, MUTED);
        drawCentered(graphics, Component.translatable("gui.astratech.silicon.progress",
                Math.min(menu.progressTicks(), menu.durationTicks()), menu.durationTicks()), 72, 65, MUTED);
        String line = fit(status(), 200);
        graphics.drawString(font, line, (imageWidth - font.width(line)) / 2, 89, statusColor(), false);
        if (menu.siliconGrams() > 0) {
            String mass = menu.siliconGrams() < 1000 ? menu.siliconGrams() + " g"
                    : BigDecimal.valueOf(menu.siliconGrams(), 3).stripTrailingZeros().toPlainString() + " kg";
            graphics.drawString(font, Component.translatable("gui.astratech.silicon.yield", mass), 13, 103, 0xFFB6D5A7, false);
            var cost = Component.translatable("gui.astratech.silicon.remaining", menu.remainingCost());
            graphics.drawString(font, cost, 211 - font.width(cost), 103, POWER, false);
        } else {
            drawCentered(graphics, Component.translatable("gui.astratech.silicon.energy",
                    menu.energyStored(), menu.energyCapacity()), imageWidth / 2, 103, POWER);
        }
        graphics.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, MUTED, false);
    }

    private Component status() {
        if (menu.quarantined()) return Component.translatable("gui.astratech.silicon.status.quarantined");
        if (!menu.inspection().formed()) return menu.inspection().message();
        if (menu.result() == MaterialProcessRuntime.Result.IDLE) {
            for (int slot = SiliconFurnaceBlockEntity.OUTPUT_START; slot < SiliconFurnaceMenu.MACHINE_SLOTS; slot++) {
                if (menu.getSlot(slot).hasItem()) return Component.translatable("gui.astratech.silicon.collect");
            }
        }
        return Component.translatable("gui.astratech.silicon.status." + menu.result().name().toLowerCase(Locale.ROOT));
    }

    private int statusColor() {
        if (menu.quarantined() || !menu.inspection().formed()) return WARNING;
        return switch (menu.result()) {
            case PROGRESSED -> 0xFFE5B47C;
            case COMPLETED -> 0xFFA6C597;
            case NEEDS_HEAT, OUTPUT_BLOCKED, INVALID_INPUT, INVALID_OUTPUT, INVALIDATED, INPUT_CHANGED,
                    INVENTORY_CHANGED, INVALID_TRANSACTION, COMMIT_FAILED -> WARNING;
            default -> TEXT;
        };
    }

    private String fit(Component text, int width) {
        String value = text.getString();
        return font.width(value) <= width ? value : font.plainSubstrByWidth(value, width - font.width("…")) + "…";
    }

    private void drawCentered(GuiGraphics graphics, Component text, int centerX, int y, int color) {
        graphics.drawString(font, text, centerX - font.width(text) / 2, y, color, false);
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
        if (isHovering(201, 5, 15, 15, mouseX, mouseY)) {
            renderWrappedTooltip(graphics, List.of(
                    Component.translatable("gui.astratech.silicon.help.feed"),
                    Component.translatable("gui.astratech.silicon.help.outputs"),
                    Component.translatable("gui.astratech.silicon.help.withdraw"),
                    Component.translatable("gui.astratech.silicon.help.structure")), mouseX, mouseY);
        } else if (isHovering(12, 87, 200, 13, mouseX, mouseY)) {
            renderWrappedTooltip(graphics, List.of(status()), mouseX, mouseY);
        } else if (isHovering(201, 28, 13, 44, mouseX, mouseY) || isHovering(112, 100, 100, 14, mouseX, mouseY)) {
            renderWrappedTooltip(graphics, List.of(
                    Component.translatable("gui.astratech.silicon.energy", menu.energyStored(), menu.energyCapacity()),
                    Component.translatable("gui.astratech.silicon.help.energy", SiliconReductionProcess.FE_PER_TICK,
                            SiliconReductionProcess.FE_PER_TICK * SiliconReductionProcess.DURATION)), mouseX, mouseY);
        } else if (isHovering(12, 77, 200, 8, mouseX, mouseY) || isHovering(12, 100, 100, 14, mouseX, mouseY)) {
            renderWrappedTooltip(graphics, List.of(Component.translatable("gui.astratech.silicon.help.progress")),
                    mouseX, mouseY);
        }
    }

    private void renderWrappedTooltip(GuiGraphics graphics, List<Component> lines, int mouseX, int mouseY) {
        graphics.renderTooltip(font, lines.stream().flatMap(line -> font.split(line, 216).stream()).toList(), mouseX, mouseY);
    }
}
