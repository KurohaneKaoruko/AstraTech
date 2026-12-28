package org.astratech.client;

import java.util.ArrayList;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import org.astratech.content.precision.PrecisionMachineEntity;
import org.astratech.content.precision.PrecisionMenu;

/** Numbered material positions match the recipes in the technology tree. */
public final class PrecisionScreen extends AbstractContainerScreen<PrecisionMenu> {
    private static final int INK = 0xFF35393D;
    private static final int PHOSPHOR = 0xFFA3E5CB;
    private static final int AMBER = 0xFFFFC676;
    private static final int STEEL = 0xFFBAC3C8;
    private static final int DARK = 0xFF25323A;
    private static final String KEY = "precision.astratech.";

    public PrecisionScreen(PrecisionMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = 216;
        imageHeight = 214;
        titleLabelX = 10;
        titleLabelY = 7;
        inventoryLabelX = 26;
        inventoryLabelY = 120;
    }
    private static void bevel(GuiGraphics g, int x, int y, int w, int h, int hi, int low, int fill) {
        g.fill(x, y, x + w, y + h, low);
        g.fill(x, y, x + w - 1, y + h - 1, hi);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
    }
    private static void inset(GuiGraphics g, int x, int y, int w, int h) {
        bevel(g, x, y, w, h, 0xFF485055, 0xFFF2F4F4, DARK);
    }
    private static Component ui(String id, Object... args) { return Component.translatable(KEY + id, args); }
    private int progressPixels(int max) {
        return menu.duration() == 0 ? 0 : Math.min(max, max * menu.progress() / menu.duration());
    }
    @Override protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        int x = leftPos, y = topPos;
        g.fill(x + 2, y, x + 214, y + 214, 0xFF101013);
        g.fill(x, y + 2, x + 216, y + 212, 0xFF101013);
        bevel(g, x + 1, y + 1, 214, 212, 0xFFF8FAFB, 0xFF515458, 0xFFB2B8BC);
        bevel(g, x + 2, y + 2, 212, 210, 0xFFF7F8F9, 0xFF73787C, 0xFFC6C6C6);
        g.fill(x + 7, y + 17, x + 209, y + 18, 0xFF858D91);
        g.fill(x + 7, y + 18, x + 209, y + 19, 0xFFECEEEF);
        bevel(g, x + 198, y + 4, 11, 12, 0xFFFFFFFF, 0xFF717473, STEEL);
        // Stamp the input and output trays in opposite metals.
        int rows = menu.getSlot(3).isActive() ? 2 : 1;
        bevel(g, x + 13, y + 38, 64, rows * 20 + 4, 0xFF6E7E89, 0xFFEEF2F4, 0xFF859AA5);
        bevel(g, x + 135, y + 27, 64, 64, 0xFF856047, 0xFFFFF0CF, 0xFFBE8B66);
        for (Slot slot : menu.slots) {
            if (!slot.isActive()) continue;
            boolean part = slot.index < PrecisionMenu.END;
            bevel(g, x + slot.x - 1, y + slot.y - 1, 18, 18, part ? 0xFF3B4349 : 0xFF373737,
                    0xFFFFFFFF, part ? 0xFF697477 : 0xFF8B8B8B);
        }
        inset(g, x + 202, y + 28, 7, 62);
        int charge = Math.min(60, menu.energy() * 60 / PrecisionMachineEntity.CAPACITY);
        if (charge > 0) {
            g.fill(x + 203, y + 89 - charge, x + 208, y + 89, 0xFF37799F);
            g.fill(x + 204, y + 89 - charge, x + 206, y + 89, 0xFF86DCEF);
        }
        for (int i = 1; i < 6; i++) g.fill(x + 203, y + 89 - 10 * i, x + 205, y + 90 - 10 * i, DARK);
        for (int i = -7; i <= 7; i++) {
            int end = 128 - Math.abs(i);
            int start = Math.abs(i) > 3 ? 119 : 84;
            int line = y + 53 + i;
            g.fill(x + start, line, x + end, line + 1, i < 0 ? 0xFF71797D : 0xFFF0F1EF);
            if (i == 7 || i == -7) continue;
            int left = start + 1, right = end - 2;
            g.fill(x + left, line, x + right, line + 1, 0xFF4C535B);
            int lit = Math.min(right, 85 + progressPixels(41));
            if (lit > left) g.fill(x + left, line, x + lit, line + 1, i <= 0 ? 0xFFFFCD79 : 0xFFD89246);
        }
        inset(g, x + 8, y + 93, 200, 24);
        g.fill(x + 11, y + 105, x + 205, y + 106, 0xFF46535B);
    }
    private void centered(GuiGraphics g, Component c, int center, int row, int color) {
        g.drawString(font, c, center - font.width(c) / 2, row, color, false);
    }
    @Override protected void renderLabels(GuiGraphics g, int mx, int my) {
        g.drawString(font, title, titleLabelX, titleLabelY, INK, false);
        String stored = menu.energy() + " FE";
        g.drawString(font, stored, 192 - font.width(stored), 7, 0xFF224B64, false);
        g.drawString(font, "?", 201, 6, INK, false);
        centered(g, ui("inputs"), 45, 26, INK);
        for (int i = 0; i < PrecisionMenu.FIRST_PRODUCT; i++) {
            Slot slot = menu.getSlot(i);
            if (slot.isActive() && !slot.hasItem()) {
                boolean used = menu.usesInput(i);
                centered(g, Component.literal(used ? Integer.toString(i + 1) : "–"), slot.x + 8, slot.y + 4,
                        used ? 0xFFC7D3D5 : DARK);
            }
        }
        centered(g, Component.literal(menu.duration() == 0 ? "–" : (100 * menu.progress() / menu.duration()) + "%"), 106, 34, INK);
        if (menu.rate() > 0) centered(g, Component.literal(menu.rate() + " FE/t"), 106, 65, INK);
        int color = switch (menu.status()) {
            case POWER, STRUCTURE, FAULT -> AMBER;
            case RUNNING, COLLECT -> PHOSPHOR;
            default -> 0xFFE2E5E4;
        };
        if (menu.automatic()) {
            centered(g, menu.programLabel(), 108, 96, PHOSPHOR);
            centered(g, menu.statusLabel(), 108, 107, menu.outletBlocked() ? AMBER : color);
        } else {
            centered(g, menu.statusLabel(), 108, 96, color);
            centered(g, menu.duration() == 0 ? ui("slots") : menu.stepLabel(), 108, 107, 0xFFBCCFD6);
        }
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, INK, false);
        if (menu.duration() > 0) {
            String ticks = menu.progress() + " / " + menu.duration();
            g.drawString(font, ticks, 188 - font.width(ticks), 120, 0xFF505D66, false);
        }
    }
    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        renderTooltip(g, mx, my);
        var hints = new ArrayList<Component>();
        if (isHovering(196, 3, 15, 14, mx, my)) {
            if (menu.automatic()) {
                hints.add(menu.jobHelp());
                hints.add(ui("automation.switch"));
                hints.add(ui("automation.stop"));
            } else {
                hints.add(ui("help." + menu.station.name));
                hints.add(ui("help." + menu.station.name + ".second"));
                hints.add(ui("help.withdraw"));
            }
        } else if (isHovering(201, 27, 10, 64, mx, my) || isHovering(132, 4, 62, 12, mx, my)) {
            hints.add(ui("energy", menu.energy(), PrecisionMachineEntity.CAPACITY));
            hints.add(ui("paid", menu.paid()));
        } else if (isHovering(8, 93, 200, 24, mx, my) || isHovering(80, 28, 53, 55, mx, my)) {
            if (menu.automatic()) {
                if (menu.status() == PrecisionMachineEntity.Status.COLLECT) {
                    hints.add(menu.statusLabel());
                    hints.add(ui("automation.routing"));
                    if (menu.outletBlocked()) hints.add(ui("automation.take"));
                } else {
                    if (menu.duration() > 0 && menu.status() != PrecisionMachineEntity.Status.RUNNING)
                        hints.add(menu.stepLabel());
                    hints.add(menu.jobHelp());
                    hints.add(ui(menu.progress() > 0 ? "automation.stop" : "automation.routing"));
                }
            } else {
                if (menu.duration() > 0) hints.add(menu.programLabel());
                hints.add(menu.statusLabel());
                hints.add(ui("help.withdraw"));
            }
        } else if (hoveredSlot != null && !hoveredSlot.hasItem() && hoveredSlot.isActive()) {
            int i = hoveredSlot.index;
            if (i < PrecisionMenu.FIRST_PRODUCT) hints.add(menu.inputLabel(i));
            else if (i < PrecisionMenu.END) {
                if (menu.automatic()) {
                    if (menu.outletBlocked()) hints.add(menu.statusLabel());
                    hints.add(ui("automation.routing"));
                    hints.add(ui("automation.take"));
                } else hints.add(ui("outputs"));
            }
        }
        if (!hints.isEmpty()) g.renderTooltip(font, hints.stream().flatMap(c -> font.split(c, Math.min(206, width - 16)).stream()).toList(), mx, my);
    }
}
