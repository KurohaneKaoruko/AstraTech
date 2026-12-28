package org.astratech.client;

import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import org.astratech.content.forming.FormingMenu;
import org.lwjgl.glfw.GLFW;

public final class FormingScreen extends AbstractContainerScreen<FormingMenu> {
    private static final int COPPER = 0xFFC38A59;
    private static final int TEXT = 0xFFE9DED0;
    private static final int MUTED = 0xFFB8ADA0;
    private Button previous;
    private Button next;
    private Button stroke;
    private boolean holdingStroke;
    private int heldTicks;

    public FormingScreen(FormingMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = 224;
        titleLabelX = 8;
        titleLabelY = 7;
        inventoryLabelX = 8;
        inventoryLabelY = 130;
    }

    @Override
    protected void init() {
        stopHolding();
        super.init();
        previous = addRenderableWidget(Button.builder(Component.literal("<"), button -> cycleRecipe(-1))
                .bounds(leftPos + 8, topPos + 22, 20, 18)
                .tooltip(Tooltip.create(Component.translatable("gui.astratech.forming.previous"))).build());
        next = addRenderableWidget(Button.builder(Component.literal(">"), button -> cycleRecipe(1))
                .bounds(leftPos + 148, topPos + 22, 20, 18)
                .tooltip(Tooltip.create(Component.translatable("gui.astratech.forming.next"))).build());
        stroke = addRenderableWidget(Button.builder(Component.translatable("gui.astratech.forming.apply", menu.strokeMultiplier()),
                        button -> sendButton(FormingMenu.APPLY_STROKE))
                .bounds(leftPos + 36, topPos + 87, 104, 20)
                .tooltip(Tooltip.create(Component.translatable("gui.astratech.forming.manual_help"))).build());
        updateButtons();
    }

    private void sendButton(int button) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, button);
        }
    }

    private void cycleRecipe(int direction) {
        int count = menu.recipes().size();
        if (count > 0) {
            int selected = Math.floorMod(menu.selectedIndex() + direction, count);
            sendButton(FormingMenu.SELECT_RECIPE_BASE + selected);
        }
    }

    private void updateButtons() {
        int modes = menu.recipes().size();
        boolean hasModes = modes > 1 || (modes > 0 && menu.selectedRecipe().isEmpty());
        previous.active = hasModes;
        next.active = hasModes;
        stroke.active = menu.status() == FormingMenu.READY && menu.selectedRecipe().isPresent();
        stroke.setMessage(Component.translatable("gui.astratech.forming.apply", menu.strokeMultiplier()));
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        updateButtons();
        if (!holdingStroke) {
            return;
        }
        if (minecraft == null || minecraft.screen != this || !minecraft.isWindowActive() || !stroke.active
                || GLFW.glfwGetMouseButton(minecraft.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS) {
            stopHolding();
            return;
        }
        if (++heldTicks >= 4) {
            heldTicks = 0;
            sendButton(FormingMenu.APPLY_STROKE);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        boolean clickedStroke = button == 0 && stroke.active && stroke.isMouseOver(mouseX, mouseY);
        boolean handled = super.mouseClicked(mouseX, mouseY, button);
        if (button == 0) {
            holdingStroke = clickedStroke && handled;
            heldTicks = 0;
        }
        return handled;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0) {
            stopHolding();
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (button == 0 && !stroke.isMouseOver(mouseX, mouseY)) {
            stopHolding();
        }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    private void stopHolding() {
        holdingStroke = false;
        heldTicks = 0;
    }

    @Override
    public void onClose() {
        stopHolding();
        super.onClose();
    }

    @Override
    public void removed() {
        stopHolding();
        super.removed();
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        graphics.fill(x, y, x + imageWidth, y + imageHeight, 0xFF111314);
        graphics.fill(x + 1, y + 1, x + imageWidth - 1, y + imageHeight - 1, COPPER);
        graphics.fill(x + 2, y + 2, x + imageWidth - 2, y + imageHeight - 2, 0xFF242628);
        for (Slot slot : menu.slots) {
            int border = slot.index == 1 ? 0xFF8E6343 : 0xFF555655;
            graphics.fill(x + slot.x - 1, y + slot.y - 1, x + slot.x + 17, y + slot.y + 17, border);
            graphics.fill(x + slot.x, y + slot.y, x + slot.x + 16, y + slot.y + 16, 0xFF121516);
        }
        graphics.fill(x + 59, y + 56, x + 116, y + 63, 0xFF111314);
        int filled = menu.strokes() == 0 ? 0 : net.minecraft.util.Mth.clamp(menu.progress() * 55 / menu.strokes(), 0, 55);
        graphics.fill(x + 60, y + 57, x + 60 + filled, y + 62, COPPER);
        graphics.fill(x + 113, y + 53, x + 118, y + 66, COPPER);
        graphics.fill(x + 118, y + 56, x + 121, y + 63, COPPER);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, titleLabelX, titleLabelY, TEXT, false);
        Component mode = menu.selectedRecipe().map(holder -> Component.translatable("gui.astratech.forming.batch",
                holder.value().result().getCount(), holder.value().result().getHoverName()))
                .orElse(Component.translatable("gui.astratech.forming.status.no_recipe"));
        drawCentered(graphics, Component.literal(font.plainSubstrByWidth(mode.getString(), 114)), 88, 27, TEXT);
        drawCentered(graphics, Component.translatable("gui.astratech.forming.input"), 43, 42, MUTED);
        drawCentered(graphics, Component.translatable("gui.astratech.forming.output"), 133, 42, MUTED);
        drawCentered(graphics, Component.translatable("gui.astratech.forming.progress", menu.progress(), menu.strokes()),
                88, 74, MUTED);
        String status = switch (menu.status()) {
            case FormingMenu.READY -> "ready";
            case FormingMenu.INVALID_INPUT -> "invalid_input";
            case FormingMenu.OUTPUT_FULL -> "output_full";
            case FormingMenu.NO_RECIPE -> "no_recipe";
            case FormingMenu.INSUFFICIENT_INPUT -> "insufficient_input";
            case FormingMenu.WRONG_SHAPE -> "wrong_shape";
            case FormingMenu.COMPLETE -> "complete";
            default -> "needs_input";
        };
        drawCentered(graphics, Component.translatable("gui.astratech.forming.status." + status), 88, 111,
                menu.status() == FormingMenu.READY ? 0xFFA6C597 : TEXT);
        graphics.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, MUTED, false);
    }

    private void drawCentered(GuiGraphics graphics, Component text, int centerX, int y, int color) {
        graphics.drawString(font, text, centerX - font.width(text) / 2, y, color, false);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
        if (isHovering(29, 22, 118, 18, mouseX, mouseY)) {
            menu.selectedRecipe().ifPresent(holder -> graphics.renderComponentTooltip(font, List.of(
                    Component.translatable("gui.astratech.forming.batch", holder.value().result().getCount(),
                            holder.value().result().getHoverName()),
                    Component.translatable("gui.astratech.forming.required_input", holder.value().inputCount()),
                    Component.translatable("gui.astratech.forming.mode_help")), mouseX, mouseY));
        }
    }
}
