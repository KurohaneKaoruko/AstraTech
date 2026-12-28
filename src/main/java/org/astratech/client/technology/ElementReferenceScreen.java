package org.astratech.client.technology;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.astratech.content.element.Element;
import org.astratech.content.element.ElementCatalog;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialNames;
import org.lwjgl.glfw.GLFW;

/** Read-only element data browser; entries are catalogue records, not physical item stacks. */
public final class ElementReferenceScreen extends Screen {
    private static final int BACKGROUND = 0xFF111416;
    private static final int PANEL = 0xF21B2022;
    private static final int EDGE = 0xFF53504A;
    private static final int PRIMARY = 0xFFECE3D7;
    private static final int MUTED = 0xFFB7B0A6;
    private static final int ACCENT = 0xFFE0A66C;
    private static final int LINK = 0xFF90C8D1;
    private final Screen returnScreen;
    private final List<Element> elements = ElementCatalog.all();
    private int selected;
    private int scroll;
    private int listX;
    private int listY;
    private int listWidth;
    private int listHeight;
    private int detailScroll;
    private int detailMaxScroll;

    public ElementReferenceScreen(Screen returnScreen) {
        super(Component.translatable("gui.astratech.element_reference.title"));
        this.returnScreen = returnScreen;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, BACKGROUND);
        graphics.fill(0, 0, width, 43, 0xFF171B1D);
        graphics.fill(0, 42, width, 43, EDGE);
        graphics.drawString(font, title, 12, 8, PRIMARY, false);
        graphics.drawString(font, Component.translatable("gui.astratech.element_reference.subtitle",
                ElementCatalog.REFERENCE_TEMPERATURE_CELSIUS, ElementCatalog.REFERENCE_PRESSURE_KPA), 12, 25, MUTED, false);
        int closeX = width - 26;
        graphics.fill(closeX - 5, 7, closeX + 13, 26, 0xFF303638);
        graphics.drawString(font, "×", closeX, 10, PRIMARY, false);

        int top = 50;
        int bottom = Math.max(top, height - 10);
        listX = 10;
        listY = top;
        listWidth = Math.min(190, Math.max(92, width / 3));
        listHeight = bottom - top;
        int detailX = listX + listWidth + 8;
        int detailWidth = Math.max(0, width - detailX - 10);
        drawPanel(graphics, listX, listY, listWidth, listHeight);
        drawPanel(graphics, detailX, top, detailWidth, listHeight);
        renderList(graphics);
        renderSelected(graphics, detailX, top, detailWidth, listHeight);
    }

    private void renderList(GuiGraphics graphics) {
        if (listWidth <= 4 || listHeight <= 4) return;
        int rowHeight = 18;
        int maxScroll = Math.max(0, elements.size() * rowHeight - (listHeight - 4));
        scroll = clamp(scroll, 0, maxScroll);
        graphics.enableScissor(listX + 2, listY + 2, listX + listWidth - 2, listY + listHeight - 2);
        int first = Math.max(0, scroll / rowHeight);
        int last = Math.min(elements.size(), (scroll + listHeight + rowHeight - 1) / rowHeight);
        for (int index = first; index < last; index++) {
            int y = listY + 2 + index * rowHeight - scroll;
            if (index == selected) {
                graphics.fill(listX + 3, y, listX + listWidth - 3, y + rowHeight - 1, 0xFF39342E);
                graphics.fill(listX + 3, y, listX + 5, y + rowHeight - 1, ACCENT);
            }
            Element element = elements.get(index);
            Component label = Component.literal(String.format(java.util.Locale.ROOT, "%3d  %s  ",
                    element.atomicNumber(), element.symbol()))
                    .append(Component.translatable("element.astratech." + element.materialId()));
            graphics.drawString(font, font.plainSubstrByWidth(label.getString(), listWidth - 15), listX + 9, y + 5,
                    index == selected ? PRIMARY : MUTED, false);
        }
        graphics.disableScissor();
        drawScrollbar(graphics, listX + listWidth - 4, listY + 2, listHeight - 4,
                elements.size() * rowHeight, scroll);
    }

    private void renderSelected(GuiGraphics graphics, int x, int y, int panelWidth, int panelHeight) {
        if (panelWidth <= 0 || panelHeight <= 0) return;
        Element element = elements.get(selected);
        int textX = x + 10;
        int textWidth = Math.max(24, panelWidth - 22);
        List<ReferenceLine> lines = selectedDetails(element);
        int contentHeight = measureReference(lines, textWidth);
        int viewportTop = y + 5;
        int viewportBottom = y + panelHeight - 4;
        int viewport = Math.max(0, viewportBottom - viewportTop);
        detailMaxScroll = Math.max(0, contentHeight - viewport);
        detailScroll = clamp(detailScroll, 0, detailMaxScroll);
        graphics.enableScissor(x + 4, viewportTop, x + panelWidth - 4, viewportBottom);
        int lineY = viewportTop - detailScroll;
        for (ReferenceLine line : lines) {
            List<FormattedCharSequence> wrapped = font.split(line.text(), textWidth);
            for (FormattedCharSequence part : wrapped) {
                if (lineY + 9 >= viewportTop && lineY < viewportBottom) {
                    graphics.drawString(font, part, textX, lineY, line.color(), false);
                }
                lineY += 10;
            }
            lineY += line.heading() ? 4 : 2;
        }
        graphics.disableScissor();
        drawScrollbar(graphics, x + panelWidth - 4, viewportTop, viewport, contentHeight, detailScroll);
    }

    private List<ReferenceLine> selectedDetails(Element element) {
        List<ReferenceLine> lines = new java.util.ArrayList<>();
        Component name = Component.translatable("element.astratech." + element.materialId());
        lines.add(new ReferenceLine(Component.literal(element.symbol() + " · ").append(name)
                .append(" · ").append(phaseLabel(element)), ACCENT, true));
        lines.add(new ReferenceLine(Component.translatable("gui.astratech.element_reference.atomic_number",
                element.atomicNumber()), PRIMARY, false));
        lines.add(new ReferenceLine(Component.translatable("gui.astratech.element_reference.protons",
                element.protonCount()), PRIMARY, false));
        lines.add(new ReferenceLine(Component.translatable("gui.astratech.element_reference.electrons",
                element.neutralElectronCount()), PRIMARY, false));
        lines.add(new ReferenceLine(Component.translatable(element.occurrence().translationKey()), MUTED, false));
        String shellCounts = element.electronShells().stream().map(String::valueOf)
                .collect(java.util.stream.Collectors.joining(" · "));
        lines.add(new ReferenceLine(Component.translatable("gui.astratech.element_reference.shells", shellCounts),
                PRIMARY, false));
        if (element.atomicNumber() >= 100) {
            lines.add(new ReferenceLine(Component.translatable("gui.astratech.element_reference.predicted_shells"),
                    MUTED, false));
        }

        lines.add(new ReferenceLine(Component.translatable("gui.astratech.element_reference.sources"), ACCENT, true));
        List<MineralDeposits.Deposit> sources = MineralDeposits.deposits().stream()
                .filter(deposit -> deposit.minerals().elementalComposition().elements().containsKey(element.materialId()))
                .toList();
        if (sources.isEmpty()) {
            lines.add(new ReferenceLine(Component.translatable("gui.astratech.element_reference.no_source"), MUTED, false));
            String routeKey = element.occurrence() == org.astratech.content.element.ElementOccurrence.SYNTHETIC
                    || element.occurrence() == org.astratech.content.element.ElementOccurrence.MAINLY_SYNTHETIC
                    ? "gui.astratech.element_reference.synthetic_route_unavailable"
                    : "gui.astratech.element_reference.natural_route_unavailable";
            lines.add(new ReferenceLine(Component.translatable(routeKey), MUTED, false));
        } else {
            for (MineralDeposits.Deposit deposit : sources) {
                Component oreName = Component.translatable("block.astratech." + deposit.block());
                lines.add(new ReferenceLine(Component.literal("• ").append(oreName).append(" · ")
                        .append(Component.literal(deposit.formula())), PRIMARY, false));
                lines.add(new ReferenceLine(Component.translatable("gui.astratech.element_reference.deposit_location",
                        Component.translatable("mineral.astratech.host." + deposit.environment()),
                        deposit.minY(), deposit.maxY()), MUTED, false));
                lines.add(new ReferenceLine(Component.translatable("gui.astratech.element_reference.deposit_method",
                        Component.translatable("mineral.astratech.method." + deposit.method()), deposit.recovery()),
                        LINK, false));
                if (MineralDeposits.phase(deposit.material()).kind() == MaterialKind.ELEMENT) {
                    lines.add(new ReferenceLine(Component.translatable(
                            "gui.astratech.element_reference.element_recovery_available"), ACCENT, false));
                } else {
                    List<MineralProcesses.Reaction> routes = MineralProcesses.reactions().stream()
                            .filter(route -> route.feed().equals(deposit.material())
                                    || route.feed().equals(deposit.gangue()))
                            .filter(route -> route.outputs().keySet().stream().anyMatch(output ->
                                    MineralDeposits.amount(output, route.outputs().get(output))
                                            .elementalComposition().elements().containsKey(element.materialId())))
                            .toList();
                    if (routes.isEmpty()) {
                        lines.add(new ReferenceLine(Component.translatable(
                                "gui.astratech.element_reference.conversion_unavailable"), MUTED, false));
                    } else {
                        lines.add(new ReferenceLine(Component.translatable(
                                "gui.astratech.element_reference.conversion_available"), ACCENT, false));
                        for (MineralProcesses.Reaction route : routes) {
                            String outputs = route.outputs().keySet().stream()
                                    .map(key -> MaterialNames.material(MineralDeposits.phase(key)).getString())
                                    .collect(java.util.stream.Collectors.joining(", "));
                            Component reagent = route.reagent().isEmpty() ? Component.translatable(
                                    "gui.astratech.element_reference.no_added_reagent")
                                    : MaterialNames.material(MineralDeposits.phase(route.reagent()));
                            lines.add(new ReferenceLine(Component.translatable(
                                    "gui.astratech.element_reference.process_route",
                                    Component.translatable("mineral.astratech.method." + route.method()),
                                    reagent, outputs), LINK, false));
                        }
                    }
                }
            }
        }
        return List.copyOf(lines);
    }

    private int measureReference(List<ReferenceLine> lines, int textWidth) {
        int height = 0;
        for (ReferenceLine line : lines) {
            height += Math.max(1, font.split(line.text(), textWidth).size()) * 10 + (line.heading() ? 4 : 2);
        }
        return height;
    }

    private static Component phaseLabel(Element element) {
        return Component.translatable("gui.astratech.element_reference.phase." + element.phase().id());
    }

    private int drawWrapped(GuiGraphics graphics, Component text, int x, int y, int textWidth, int color) {
        if (textWidth <= 0) return y;
        List<FormattedCharSequence> lines = font.split(text, textWidth);
        for (FormattedCharSequence line : lines) {
            if (y + 9 > height - 8) break;
            graphics.drawString(font, line, x, y, color, false);
            y += 10;
        }
        return y + 1;
    }

    private void drawPanel(GuiGraphics graphics, int x, int y, int panelWidth, int panelHeight) {
        if (panelWidth <= 0 || panelHeight <= 0) return;
        graphics.fill(x, y, x + panelWidth, y + panelHeight, PANEL);
        graphics.fill(x, y, x + panelWidth, y + 1, EDGE);
        graphics.fill(x, y + panelHeight - 1, x + panelWidth, y + panelHeight, EDGE);
        graphics.fill(x, y, x + 1, y + panelHeight, EDGE);
        graphics.fill(x + panelWidth - 1, y, x + panelWidth, y + panelHeight, EDGE);
    }

    private void drawScrollbar(GuiGraphics graphics, int x, int y, int viewport, int content, int offset) {
        if (viewport <= 0 || content <= viewport) return;
        int thumbHeight = Math.min(viewport, Math.max(8, viewport * viewport / content));
        int thumbY = y + (viewport - thumbHeight) * offset / (content - viewport);
        graphics.fill(x, y, x + 2, y + viewport, 0xAA454A49);
        graphics.fill(x, thumbY, x + 2, thumbY + thumbHeight, ACCENT);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_1) return super.mouseClicked(mouseX, mouseY, button);
        if (mouseX >= width - 32 && mouseY < 33) {
            onClose();
            return true;
        }
        if (mouseX >= listX && mouseX < listX + listWidth && mouseY >= listY && mouseY < listY + listHeight) {
            int index = (int) ((mouseY - listY + scroll - 2) / 18);
            if (index >= 0 && index < elements.size()) selected = index;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        if (mouseX >= listX && mouseX < listX + listWidth && mouseY >= listY && mouseY < listY + listHeight) {
            int maxScroll = Math.max(0, elements.size() * 18 - (listHeight - 4));
            scroll = clamp(scroll - (int) Math.round(scrollY * 18), 0, maxScroll);
            return true;
        }
        int detailX = listX + listWidth + 8;
        if (mouseX >= detailX && mouseX < width - 8 && mouseY >= listY && mouseY < listY + listHeight) {
            detailScroll = clamp(detailScroll - (int) Math.round(scrollY * 24), 0, detailMaxScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DOWN || keyCode == GLFW.GLFW_KEY_UP) {
            selected = clamp(selected + (keyCode == GLFW.GLFW_KEY_DOWN ? 1 : -1), 0, elements.size() - 1);
            detailScroll = 0;
            int selectedBottom = (selected + 1) * 18;
            if (selectedBottom - scroll > listHeight - 4) scroll = selectedBottom - (listHeight - 4);
            if (selected * 18 < scroll) scroll = selected * 18;
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private record ReferenceLine(Component text, int color, boolean heading) {
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(returnScreen);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
