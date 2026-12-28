package org.astratech.client.orbital;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.astratech.AstraTech;
import org.astratech.content.orbital.DysonSwarm;
import org.astratech.content.orbital.OrbitalContent;
import org.astratech.content.orbital.OrbitalMenu;
import org.astratech.content.orbital.RectennaEntity;

/** Ground instrument with an animated projection and the server's metered receiver readings. */
@EventBusSubscriber(modid = AstraTech.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class OrbitalScreen extends AbstractContainerScreen<OrbitalMenu> {
    private static final int INK = 0xff253344, CASE = 0xffc6c6c6, GLASS = 0xff152332;
    private static final int LIGHT = 0xfff2f4f4, SHADE = 0xff464e57, TEXT = 0xffe4ebef;
    private static final int COPPER = 0xffffbd73, GREEN = 0xff9de5b1, FAINT = 0xffadc0cc;
    private static final int[] HUE = {0xff54dce8, 0xff94e784, 0xffc1a0ff};
    private static final DysonSwarm.Plane[] AXES = DysonSwarm.Plane.values();
    private static final String ROOT = "dyson.astratech.";
    private final Button[] buttons = new Button[4];
    private final String[] last = new String[4];
    private int failures;

    @SubscribeEvent public static void register(FMLClientSetupEvent event) {
        event.enqueueWork(() -> MenuScreens.register(OrbitalContent.MENU.get(), OrbitalScreen::new));
    }
    public OrbitalScreen(OrbitalMenu menu, Inventory bag, Component title) {
        super(menu, bag, title);
        imageWidth = 312;
        imageHeight = 222;
    }
    private static Component ui(String key, Object... args) { return Component.translatable(OrbitalMenu.UI + key, args); }
    private static Component axis(int i) { return Component.translatable(ROOT + "plane." + AXES[i].id()); }
    private Component phase() { return Component.translatable(ROOT + "stage." + menu.stage().id()); }
    private void send(int id) {
        if (minecraft != null && minecraft.gameMode != null && minecraft.player != null && minecraft.player.containerMenu == menu)
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, menu.buttonId(id));
    }
    @Override protected void init() {
        super.init();
        for (int i = 0; i < 4; i++) {
            final int index = i;
            last[i] = null;
            buttons[i] = addRenderableWidget(Button.builder(Component.empty(), b -> {
                if (index < 3) send(index);
                else send((menu.mounted() ? OrbitalMenu.REMOVE : OrbitalMenu.FIT) + menu.selected());
            }).bounds(leftPos + 8 + i * 75, topPos + 144, i == 3 ? 71 : 72, 20).build());
        }
        updateButtons();
    }
    private void updateButtons() {
        for (int i = 0; i < 4; i++) {
            Component text;
            if (i == 3) {
                buttons[i].active = menu.mounted() || menu.canMount();
                text = ui(menu.mounted() ? "take" : menu.pending(menu.selected()) >= 0 ? "resume" : "fit");
            } else {
                buttons[i].active = !menu.mounted() && i != menu.selected();
                text = ui("plane", axis(i), shortNumber(menu.count(i)));
                if (font.width(text) > 66) text = ui("plane", ui("short." + AXES[i].id()), shortNumber(menu.count(i)));
            }
            String value = text.getString();
            if (!value.equals(last[i])) {
                if (font.width(value) > buttons[i].getWidth() - 4) failures++;
                buttons[i].setMessage(text);
                last[i] = value;
            }
        }
    }
    private static String shortNumber(int n) {
        if (n < 10_000) return Integer.toString(n);
        if (n < 1_000_000) return n / 1000 + "k";
        if (n < 1_000_000_000) return n / 1_000_000 + "M";
        return n / 1_000_000_000 + "G";
    }
    private static void panel(GuiGraphics g, int x, int y, int w, int h, int near, int far, int middle) {
        g.fill(x, y, x + w, y + h, far);
        g.fill(x, y, x + w - 1, y + h - 1, near);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, middle);
    }
    private static void meter(GuiGraphics g, int x, int y, int width, int n, int total, int color) {
        g.fill(x, y, x + width, y + 5, 0xff070e18);
        g.fill(x + 1, y + 1, x + width - 1, y + 4, 0xff354556);
        int lit = Math.max(0, Math.min(width - 2, n * (width - 2) / total));
        if (lit > 0) {
            g.fill(x + 1, y + 1, x + 1 + lit, y + 4, color);
            g.fill(x + 1, y + 3, x + 1 + lit, y + 4, 0x55000000);
        }
    }
    @Override protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        int x = leftPos, y = topPos;
        g.fill(x + 2, y, x + 310, y + 222, 0xff101113);
        g.fill(x, y + 2, x + 312, y + 220, 0xff101113);
        panel(g, x + 1, y + 1, 310, 220, LIGHT, SHADE, CASE);
        panel(g, x + 2, y + 2, 308, 218, 0xffffffff, 0xff76787b, CASE);
        panel(g, x + 8, y + 18, 150, 120, SHADE, LIGHT, 0xff060b12);
        long time = minecraft.level == null ? 0 : minecraft.level.getGameTime();
        int travelling = 0;
        for (int i = 0; i < 3; i++) if (menu.pending(i) >= 0) travelling++;
        OrbitalView.draw(g, x + 10, y + 20, time, partial, menu.count(0), menu.count(1), menu.count(2),
                menu.free() + travelling, menu.selected(), menu.layers());
        panel(g, x + 161, y + 18, 143, 120, SHADE, LIGHT, GLASS);
        for (int line : new int[]{49, 92}) g.fill(x + 166, y + line, x + 299, y + line + 1, 0xff384e60);
        meter(g, x + 166, y + 126, 132, menu.energy(), RectennaEntity.CAPACITY, 0xff80ceff);
        for (int i = 0; i < 3; i++) {
            int offset = x + 8 + i * 75;
            g.fill(offset, y + 139, offset + 72, y + 143, SHADE);
            g.fill(offset + 1, y + 140, offset + 71, y + 142, HUE[i]);
            if (i != menu.selected()) g.fill(offset + 1, y + 140, offset + 71, y + 142, 0x83000000);
            if (menu.pending(i) >= 0) g.fill(offset + 63, y + 139, offset + 70, y + 143, COPPER);
        }
        g.fill(x + 233, y + 139, x + 304, y + 143, SHADE);
        g.fill(x + 234, y + 140, x + 303, y + 142, menu.mounted() ? COPPER : menu.canMount() ? GREEN : 0xff798085);
        panel(g, x + 8, y + 167, 296, 48, SHADE, LIGHT, GLASS);
        meter(g, x + 14, y + 183, 284, menu.steps(), DysonSwarm.STEPS, HUE[menu.selected()]);
        for (int p : new int[]{DysonSwarm.ACQUIRE, DysonSwarm.TRANSFER}) {
            int tick = x + 15 + p * 282 / DysonSwarm.STEPS;
            g.fill(tick, y + 182, tick + 1, y + 189, 0xffa3adb0);
        }
    }
    private void pair(GuiGraphics g, int x, int right, int y, Component first, Component second, int leftColor, int rightColor) {
        int end = right - font.width(second);
        if (x + font.width(first) > end - 3) failures++;
        g.drawString(font, first, x, y, leftColor, false);
        g.drawString(font, second, end, y, rightColor, false);
    }
    private void reading(GuiGraphics g, int y, String label, int value, int color) {
        pair(g, 167, 298, y, ui(label), Component.literal(shortNumber(value) + " FE/t"), FAINT, color);
    }
    public Component instruction() {
        if (!menu.mounted()) {
            if (menu.state() == RectennaEntity.Guidance.UNASSIGNED && menu.fleet() == 0) return ui("launch");
            if (menu.state() == RectennaEntity.Guidance.READY) {
                if (!menu.available()) return ui("need");
                return menu.pending(menu.selected()) >= 0 ? ui("continue") : ui("choose");
            }
        }
        return Component.translatable(ROOT + "state." + menu.state().id());
    }
    public int layoutFaults() { return failures; }
    @Override protected void renderLabels(GuiGraphics g, int mx, int my) {
        pair(g, 9, 302, 7, title, phase(), INK, 0xff355562);
        pair(g, 167, 298, 24, ui("fleet", shortNumber(menu.fleet())), ui("free", shortNumber(menu.free())), TEXT, GREEN);
        pair(g, 167, 298, 37, ui("sets", shortNumber(menu.sets())), ui("layers", shortNumber(menu.layers())), TEXT, COPPER);
        reading(g, 55, "day", menu.day(), COPPER);
        reading(g, 68, "night", menu.night(), 0xffb9befb);
        reading(g, 81, "net", menu.capacity(), GREEN);
        pair(g, 167, 298, 98, ui("buffer"), Component.literal(menu.energy() + " FE"), FAINT, TEXT);
        pair(g, 167, 298, 112, ui("in", menu.received()), ui("out", menu.sent()), 0xff9be1fd, GREEN);
        int steps = Math.max(0, menu.steps());
        pair(g, 14, 298, 172, ui("progress", axis(menu.selected()), steps, DysonSwarm.STEPS),
                ui("spent", menu.paid(), DysonSwarm.COST), HUE[menu.selected()], TEXT);
        var lines = font.split(instruction(), 282);
        if (lines.size() > 2) failures++;
        int y = lines.size() > 1 ? 191 : 196;
        for (var line : lines) {
            if (font.width(line) > 282) failures++;
            g.drawString(font, line, 15, y, menu.state() == RectennaEntity.Guidance.COMPLETE ? GREEN : TEXT, false);
            y += 10;
        }
    }
    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        updateButtons();
        super.render(g, mx, my, partial);
        List<Component> tips = new ArrayList<>();
        if (isHovering(8, 18, 150, 120, mx, my)) {
            tips.add(ui("distribution", menu.count(0), menu.count(1), menu.count(2)));
            tips.add(ui("goal"));
        } else if (isHovering(161, 18, 143, 75, mx, my)) {
            tips.add(ui("clear", menu.day(), menu.night()));
            tips.add(ui("power", menu.capacity(), (menu.capacity() + 255L) / 256));
            tips.add(ui("shared"));
        } else if (isHovering(161, 93, 143, 45, mx, my)) {
            tips.add(menu.localStatus());
            tips.add(ui("charge", menu.energy(), RectennaEntity.CAPACITY));
            tips.add(ui("flow", menu.received(), menu.sent(), menu.guidanceDraw()));
        } else if (isHovering(232, 139, 73, 26, mx, my)) {
            tips.add(ui(menu.mounted() ? "return_hint" : "fit_hint"));
        } else if (isHovering(8, 167, 296, 48, mx, my)) {
            tips.add(ui("costs"));
            tips.add(ui("pause"));
        } else for (int i = 0; i < 3; i++) if (isHovering(8 + i * 75, 139, 72, 26, mx, my)) {
            tips.add(ui("plane_power", axis(i), AXES[i].dayFE(), AXES[i].nightFE()));
            if (menu.pending(i) >= 0) tips.add(ui("reserved", menu.pending(i), DysonSwarm.STEPS));
            if (menu.mounted()) tips.add(ui("locked"));
        }
        if (!tips.isEmpty()) g.renderTooltip(font, tips.stream().flatMap(c -> font.split(c, Math.min(width - 16, 220)).stream()).toList(), mx, my);
    }
}
