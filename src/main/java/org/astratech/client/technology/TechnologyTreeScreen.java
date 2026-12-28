package org.astratech.client.technology;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import org.astratech.platform.forge.recipe.RecipeHolder;
import org.lwjgl.glfw.GLFW;

/** Read-only, scrollable browser for the generated capability DAG. */
public final class TechnologyTreeScreen extends Screen {
    private static final String GUI = "gui.astratech.technology.";
    private static final int PANEL = 0xF21B2022;
    private static final int PANEL_EDGE = 0xFF53504A;
    private static final int TEXT = 0xFFECE3D7;
    private static final int MUTED = 0xFFB7B0A6;
    private static final int COPPER = 0xFFE0A66C;
    private static final int LINK = 0xFF90C8D1;
    private static final int GREEN = 0xFF91C49B;
    private static final int AMBER = 0xFFE2B276;
    private static final int RED = 0xFFD28A78;
    private static final int NODE_ROW_HEIGHT = 62;
    private static final int NODE_CARD_HEIGHT = 54;
    private static final int BRANCH_ROW_HEIGHT = 23;
    private final Screen returnScreen;
    private final TechnologyTreeData data;
    private final List<String> orderedEras;
    private final List<NodeRect> nodeHitboxes = new ArrayList<>();
    private final List<LinkHitbox> linkHitboxes = new ArrayList<>();
    private int branchIndex;
    private int eraFilterIndex = -1;
    private int branchScroll;
    private int graphScrollX;
    private int graphScrollY;
    private int detailScroll;
    private int detailMaxScroll;
    private String selectedNodeId;
    private Panel lastBranchPanel;
    private Panel lastGraphPanel;
    private Panel lastDetailPanel;
    private Panel lastGraphCanvas;
    private boolean compactLayout;

    public TechnologyTreeScreen() {
        this(null);
    }

    public TechnologyTreeScreen(Screen returnScreen) {
        super(Component.translatable(GUI + "title"));
        this.returnScreen = returnScreen;
        data = TechnologyTreeData.load(Minecraft.getInstance().getResourceManager());
        orderedEras = data.eras();
        selectedNodeId = data.nodes().isEmpty() ? null : data.nodes().get(0).id();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xFF111416);
        renderHeader(graphics);

        Layout layout = layout();
        lastBranchPanel = layout.branches();
        lastGraphPanel = layout.graph();
        lastDetailPanel = layout.details();
        compactLayout = layout.compact();
        if (!compactLayout) {
            drawPanel(graphics, layout.branches());
        }
        drawPanel(graphics, layout.graph());
        drawPanel(graphics, layout.details());

        if (!data.isAvailable()) {
            renderLoadError(graphics, layout);
        } else {
            if (!compactLayout) {
                renderBranches(graphics, layout.branches());
            }
            renderGraph(graphics, layout.graph());
            renderDetails(graphics, layout.details(), mouseX, mouseY);
            renderNodeHover(graphics, mouseX, mouseY);
        }
    }

    private void renderHeader(GuiGraphics graphics) {
        int bottom = height < 260 ? 32 : 49;
        graphics.fill(0, 0, width, bottom, 0xFF171B1D);
        graphics.fill(0, bottom - 1, width, bottom, 0xFF5A4938);
        graphics.drawString(font, clip(title.getString(), Math.max(0, width - 180)), 14, 9, TEXT, false);
        if (height >= 260) graphics.drawString(font, clip(text("subtitle").getString(), width - 28), 14, 30, MUTED, false);
        int referenceX = width - 112;
        graphics.fill(referenceX, 7, referenceX + 76, 26, 0xFF303638);
        graphics.drawString(font, clip(Component.translatable("gui.astratech.element_reference.open").getString(), 66),
                referenceX + 5, 12, LINK, false);
        int closeX = width - 27;
        graphics.fill(closeX - 5, 8, closeX + 13, 26, 0xFF303638);
        graphics.drawString(font, "×", closeX, 11, TEXT, false);
    }

    private Layout layout() {
        int outerX = 12;
        int outerY = height < 260 ? 36 : 58;
        int outerWidth = Math.max(0, width - 24);
        int outerHeight = Math.max(0, height - outerY - (height < 260 ? 6 : 12));
        if (outerWidth < 680) {
            int detailWidth = Math.min(330, Math.max(160, Math.round(outerWidth * 0.36f)));
            int gap = 8;
            int graphWidth = Math.max(0, outerWidth - detailWidth - gap);
            Panel branches = new Panel(outerX, outerY, 0, outerHeight);
            Panel graph = new Panel(outerX, outerY, graphWidth, outerHeight);
            Panel details = new Panel(graph.x() + graph.width() + gap, outerY, detailWidth, outerHeight);
            return new Layout(branches, graph, details, true);
        }
        int branchWidth = Math.min(168, Math.max(106, Math.round(outerWidth * 0.17f)));
        int detailWidth = Math.min(380, Math.max(226, Math.round(outerWidth * 0.31f)));
        if (branchWidth + detailWidth + 220 > outerWidth) {
            branchWidth = Math.max(88, Math.round(outerWidth * 0.15f));
            detailWidth = Math.max(205, Math.round(outerWidth * 0.30f));
        }
        int gap = 8;
        int graphWidth = Math.max(0, outerWidth - branchWidth - detailWidth - gap * 2);
        Panel branches = new Panel(outerX, outerY, branchWidth, outerHeight);
        Panel graph = new Panel(outerX + branchWidth + gap, outerY, graphWidth, outerHeight);
        Panel details = new Panel(graph.x() + graph.width() + gap, outerY, detailWidth, outerHeight);
        return new Layout(branches, graph, details, false);
    }

    private void drawPanel(GuiGraphics graphics, Panel panel) {
        if (panel.width() <= 0 || panel.height() <= 0) {
            return;
        }
        graphics.fill(panel.x(), panel.y(), panel.x() + panel.width(), panel.y() + panel.height(), PANEL);
        graphics.fill(panel.x(), panel.y(), panel.x() + panel.width(), panel.y() + 1, PANEL_EDGE);
        graphics.fill(panel.x(), panel.y() + panel.height() - 1,
                panel.x() + panel.width(), panel.y() + panel.height(), PANEL_EDGE);
        graphics.fill(panel.x(), panel.y(), panel.x() + 1, panel.y() + panel.height(), PANEL_EDGE);
        graphics.fill(panel.x() + panel.width() - 1, panel.y(),
                panel.x() + panel.width(), panel.y() + panel.height(), PANEL_EDGE);
    }

    private void renderLoadError(GuiGraphics graphics, Layout layout) {
        String key = switch (data.loadError()) {
            case "missing" -> "resource_missing";
            case "empty" -> "resource_empty";
            default -> "resource_invalid";
        };
        int x = layout.graph().x() + 14;
        int y = layout.graph().y() + 16;
        for (FormattedCharSequence line : font.split(text(key), Math.max(40, layout.graph().width() - 28))) {
            graphics.drawString(font, line, x, y, RED, false);
            y += 11;
        }
    }

    private void renderBranches(GuiGraphics graphics, Panel panel) {
        graphics.drawString(font, text("branches_title"), panel.x() + 9, panel.y() + 9, COPPER, false);
        int listTop = panel.y() + 31;
        int listBottom = panel.y() + panel.height() - 5;
        int visibleHeight = Math.max(0, listBottom - listTop);
        int rowHeight = BRANCH_ROW_HEIGHT;
        int count = data.branches().size() + 1;
        branchScroll = clamp(branchScroll, 0, Math.max(0, count * rowHeight - visibleHeight));
        graphics.enableScissor(panel.x() + 3, listTop, panel.x() + panel.width() - 3, listBottom);
        for (int row = 0; row < count; row++) {
            int y = listTop + row * rowHeight - branchScroll;
            if (y + rowHeight < listTop || y > listBottom) {
                continue;
            }
            boolean selected = row == branchIndex;
            int x = panel.x() + 5;
            int itemWidth = panel.width() - 10;
            if (selected) {
                graphics.fill(x, y, x + itemWidth, y + rowHeight - 2, 0xFF39342E);
                graphics.fill(x, y, x + 2, y + rowHeight - 2, COPPER);
            }
            Component label = row == 0 ? text("branch.all") : branchLabel(data.branches().get(row - 1));
            List<FormattedCharSequence> lines = font.split(label, itemWidth - 13);
            int firstLine = y + (lines.size() > 1 ? 2 : 7);
            for (int i = 0; i < Math.min(2, lines.size()); i++) {
                graphics.drawString(font, lines.get(i), x + 7, firstLine + i * 10, selected ? TEXT : MUTED, false);
            }
        }
        graphics.disableScissor();
        renderScrollbar(graphics, panel.x() + panel.width() - 4, listTop, visibleHeight,
                count * rowHeight, branchScroll, 0xFF806C58);
    }

    private void renderGraph(GuiGraphics graphics, Panel panel) {
        Component eraTitle = eraFilterIndex < 0
                ? text("era.all") : eraLabel(orderedEras.get(eraFilterIndex));
        int eraLabelWidth = Math.max(0, panel.width() - 68);
        String eraText = text("era.recommended", eraTitle).getString();
        if (font.width(eraText) > eraLabelWidth) eraText = eraTitle.getString();
        int eraRowY = panel.y() + (compactLayout ? 28 : 8);
        drawSmallButton(graphics, panel.x() + 8, eraRowY, "‹");
        drawSmallButton(graphics, panel.x() + panel.width() - 29, eraRowY, "›");
        graphics.drawString(font, clip(eraText, eraLabelWidth), panel.x() + 34, eraRowY + 5, TEXT, false);

        int legendY = panel.y() + (compactLayout ? 57 : 36);
        List<FormattedCharSequence> legend = font.split(text("dependency_legend"), Math.max(32, panel.width() - 18));
        int legendLines = height < 260 ? 0 : Math.min(2, legend.size());
        for (int index = 0; index < legendLines; index++) {
            graphics.drawString(font, legend.get(index), panel.x() + 9, legendY + index * 10, MUTED, false);
        }

        int canvasX = panel.x() + 4;
        int canvasY = height < 260 ? eraRowY + 23 : panel.y() + (compactLayout ? 80 : 61);
        int canvasWidth = Math.max(0, panel.width() - 8);
        int canvasHeight = Math.max(0, panel.y() + panel.height() - canvasY - 6);
        Panel canvas = new Panel(canvasX, canvasY, canvasWidth, canvasHeight);
        lastGraphCanvas = canvas;
        graphics.fill(canvasX, canvasY, canvasX + canvasWidth, canvasY + canvasHeight, 0xAA101416);

        if (compactLayout) {
            drawSmallButton(graphics, panel.x() + 8, panel.y() + 5, "‹");
            drawSmallButton(graphics, panel.x() + panel.width() - 29, panel.y() + 5, "›");
            String branchText = branchLabel(selectedBranch() == null ? "all" : selectedBranch()).getString();
            graphics.drawString(font, clip(branchText, eraLabelWidth), panel.x() + 34, panel.y() + 10, TEXT, false);
        }

        GraphContents contents = graphContents();
        int cardWidth = Math.max(108, Math.min(160, panel.width() - 30));
        int cellWidth = cardWidth + 20;
        int columns = contents.eras().size();
        int maxRows = contents.nodesByEra().values().stream().mapToInt(List::size).max().orElse(0);
        int contentWidth = Math.max(canvasWidth, 16 + columns * cellWidth);
        int contentHeight = Math.max(canvasHeight, 30 + maxRows * NODE_ROW_HEIGHT);
        graphScrollX = clamp(graphScrollX, 0, Math.max(0, contentWidth - canvasWidth));
        graphScrollY = clamp(graphScrollY, 0, Math.max(0, contentHeight - canvasHeight));

        nodeHitboxes.clear();
        Map<String, NodeRect> rects = new LinkedHashMap<>();
        for (int col = 0; col < contents.eras().size(); col++) {
            String era = contents.eras().get(col);
            int x = canvas.x() + 8 + col * cellWidth - graphScrollX;
            List<TechnologyNode> eraNodes = contents.nodesByEra().getOrDefault(era, List.of());
            for (int row = 0; row < eraNodes.size(); row++) {
                TechnologyNode node = eraNodes.get(row);
                int y = canvas.y() + 26 + row * NODE_ROW_HEIGHT - graphScrollY;
                NodeRect rect = new NodeRect(node, x, y, cardWidth, NODE_CARD_HEIGHT);
                rects.put(node.id(), rect);
                nodeHitboxes.add(rect);
            }
        }

        graphics.enableScissor(canvas.x(), canvas.y(), canvas.x() + canvas.width(), canvas.y() + canvas.height());
        for (int col = 0; col < contents.eras().size(); col++) {
            String era = contents.eras().get(col);
            int x = canvas.x() + 8 + col * cellWidth - graphScrollX;
            graphics.drawString(font, clip(eraLabel(era).getString(), cardWidth), x, canvas.y() + 6, COPPER, false);
        }
        graphics.enableScissor(canvas.x(), canvas.y() + 22, canvas.x() + canvas.width(), canvas.y() + canvas.height());
        renderEdges(graphics, rects);
        for (NodeRect rect : nodeHitboxes) {
            renderNodeCard(graphics, rect);
        }
        graphics.disableScissor();
        graphics.disableScissor();
        renderScrollbar(graphics, panel.x() + panel.width() - 5, canvas.y(), canvas.height(),
                contentHeight, graphScrollY, 0xFF806C58);
        renderHorizontalScrollbar(graphics, canvas, contentWidth, graphScrollX);
    }

    private GraphContents graphContents() {
        String branch = selectedBranch();
        List<String> eras = eraFilterIndex < 0
                ? orderedEras : List.of(orderedEras.get(eraFilterIndex));
        Map<String, List<TechnologyNode>> grouped = new LinkedHashMap<>();
        for (String era : eras) {
            grouped.put(era, new ArrayList<>());
        }
        for (TechnologyNode node : data.nodes()) {
            if ((branch == null || branch.equals(node.branch())) && grouped.containsKey(eraOf(node))) {
                grouped.get(eraOf(node)).add(node);
            }
        }
        return new GraphContents(eras, grouped);
    }

    private void renderEdges(GuiGraphics graphics, Map<String, NodeRect> rects) {
        for (NodeRect child : nodeHitboxes) {
            TechnologyNode node = child.node();
            for (String requirement : node.requiresAll()) {
                NodeRect parent = rects.get(requirement);
                if (parent != null) {
                    drawEdge(graphics, parent, child, 0x887FB7A0);
                }
            }
            for (List<String> group : node.requiresAny()) {
                for (String requirement : group) {
                    NodeRect parent = rects.get(requirement);
                    if (parent != null) {
                        drawEdge(graphics, parent, child, 0x99C69B64);
                    }
                }
            }
        }
    }

    private void drawEdge(GuiGraphics graphics, NodeRect from, NodeRect to, int color) {
        int startX = from.x() + from.width();
        int endX = to.x();
        int startY = from.y() + from.height() / 2;
        int endY = to.y() + to.height() / 2;
        if (startX > endX) {
            startX = from.x();
            endX = to.x() + to.width();
        }
        int middleX = (startX + endX) / 2;
        fillLine(graphics, startX, startY, middleX, startY, color);
        fillLine(graphics, middleX, startY, middleX, endY, color);
        fillLine(graphics, middleX, endY, endX, endY, color);
    }

    private void fillLine(GuiGraphics graphics, int x1, int y1, int x2, int y2, int color) {
        int left = Math.min(x1, x2);
        int top = Math.min(y1, y2);
        int right = Math.max(x1, x2) + 1;
        int bottom = Math.max(y1, y2) + 1;
        graphics.fill(left, top, right, bottom, color);
    }

    private void renderNodeCard(GuiGraphics graphics, NodeRect rect) {
        TechnologyNode node = rect.node();
        boolean selected = node.id().equals(selectedNodeId);
        int border = selected ? COPPER : 0xFF535A59;
        graphics.fill(rect.x(), rect.y(), rect.x() + rect.width(), rect.y() + rect.height(), border);
        graphics.fill(rect.x() + 1, rect.y() + 1,
                rect.x() + rect.width() - 1, rect.y() + rect.height() - 1,
                selected ? 0xFF38332E : 0xFF222829);
        graphics.fill(rect.x() + 3, rect.y() + 4, rect.x() + 5, rect.y() + rect.height() - 4,
                statusColor(node.status()));
        String name = node.name();
        List<FormattedCharSequence> lines = font.split(Component.literal(name), rect.width() - 14);
        int textY = rect.y() + 5;
        int linesToDraw = Math.min(3, lines.size());
        for (int index = 0; index < linesToDraw; index++) {
            graphics.drawString(font, lines.get(index), rect.x() + 9, textY + index * 9, TEXT, false);
        }
        graphics.drawString(font, clip(statusLabel(node.status()).getString(), rect.width() - 14), rect.x() + 9,
                rect.y() + rect.height() - 13, statusColor(node.status()), false);
    }

    private void renderDetails(GuiGraphics graphics, Panel panel, int mouseX, int mouseY) {
        linkHitboxes.clear();
        TechnologyNode node = selectedNodeId == null ? null : data.nodesById().get(selectedNodeId);
        graphics.drawString(font, text("details_title"), panel.x() + 10, panel.y() + 9, COPPER, false);
        if (node == null) {
            int y = panel.y() + 32;
            for (var line : font.split(text("details_empty"), panel.width() - 20)) {
                graphics.drawString(font, line, panel.x() + 10, y, MUTED, false);
                y += 10;
            }
            return;
        }

        int contentX = panel.x() + 10;
        int contentWidth = Math.max(30, panel.width() - 22);
        int contentTop = panel.y() + 29;
        int contentBottom = panel.y() + panel.height() - 5;
        int viewportHeight = Math.max(0, contentBottom - contentTop);
        List<DetailEntry> entries = detailEntries(node);
        int totalHeight = measureDetails(entries, contentWidth);
        detailMaxScroll = Math.max(0, totalHeight - viewportHeight);
        detailScroll = clamp(detailScroll, 0, detailMaxScroll);
        graphics.enableScissor(panel.x() + 4, contentTop, panel.x() + panel.width() - 4, contentBottom);

        int y = contentTop - detailScroll;
        ItemStack hoveredStack = ItemStack.EMPTY;
        for (DetailEntry entry : entries) {
            y += entry.gapBefore();
            if (entry.divider()) {
                graphics.fill(contentX, y + 3, contentX + contentWidth, y + 4, 0xFF48443E);
                y += 10;
                continue;
            }
            if (entry.recipeId() != null) {
                if (y < contentBottom && y + RECIPE_CARD_HEIGHT > contentTop) {
                    ItemStack hovered = renderRecipeCard(graphics, entry.recipeId(), contentX, y,
                            contentWidth, mouseX, mouseY, contentTop, contentBottom);
                    if (!hovered.isEmpty()) hoveredStack = hovered;
                }
                y += RECIPE_CARD_HEIGHT + 3;
                continue;
            }
            if (entry.structure() != null) {
                y += renderStructure(graphics, entry.structure(), contentX, y, contentWidth,
                        contentTop, contentBottom, mouseX, mouseY);
                continue;
            }
            List<FormattedCharSequence> lines = font.split(entry.text(), contentWidth);
            int lineHeight = 10;
            if (entry.linkId() != null) {
                int top = Math.max(y, contentTop);
                int bottom = Math.min(y + lines.size() * lineHeight, contentBottom);
                if (top < bottom) linkHitboxes.add(new LinkHitbox(contentX, top, contentWidth, bottom - top, entry.linkId()));
            }
            for (FormattedCharSequence line : lines) {
                graphics.drawString(font, line, contentX, y, entry.color(), false);
                y += lineHeight;
            }
            y += entry.heading() ? 3 : 2;
        }
        graphics.disableScissor();
        if (!hoveredStack.isEmpty()) graphics.renderTooltip(font, hoveredStack, mouseX, mouseY);
        renderScrollbar(graphics, panel.x() + panel.width() - 5, contentTop, viewportHeight,
                totalHeight, detailScroll, 0xFF806C58);
    }

    private List<DetailEntry> detailEntries(TechnologyNode node) {
        List<DetailEntry> entries = new ArrayList<>();
        entries.add(new DetailEntry(Component.literal(node.name()), TEXT, null, false, false, 2));
        entries.add(new DetailEntry(text("node_meta", branchLabel(node.branch()), eraLabel(eraOf(node))),
                MUTED, null, false, false, 3));
        entries.add(new DetailEntry(statusLabel(node.status()), statusColor(node.status()), null, false, false, 2));
        if (!node.notes().isBlank()) {
            entries.add(DetailEntry.separator());
            entries.add(DetailEntry.body(Component.literal(node.notes())));
        }
        addList(entries, "section.equipment", node.equipment());
        addList(entries, "section.inputs", node.inputs());
        addList(entries, "section.outputs", node.outputs());
        if (!node.recipeIds().isEmpty()) {
            entries.add(DetailEntry.separator());
            entries.add(DetailEntry.section(text("section.recipes")));
            for (String recipeId : node.recipeIds()) entries.add(DetailEntry.recipe(recipeId));
        }
        if (!node.structureIds().isEmpty()) {
            for (String structureId : node.structureIds()) {
                TechnologyStructure structure = data.structuresById().get(structureId);
                if (structure == null) continue;
                entries.add(DetailEntry.separator());
                entries.add(DetailEntry.section(text("section.structures")));
                entries.add(DetailEntry.structure(structure));
            }
        }
        if (node.requiresAll().isEmpty() && node.requiresAny().isEmpty()) return entries;
        entries.add(DetailEntry.separator());
        if (!node.requiresAll().isEmpty()) {
            entries.add(DetailEntry.section(text("section.requires_all")));
            for (String id : node.requiresAll()) {
                entries.add(dependencyEntry(id, "all"));
            }
        }

        if (!node.requiresAny().isEmpty()) {
            entries.add(DetailEntry.section(text("section.requires_any")));
            for (int groupIndex = 0; groupIndex < node.requiresAny().size(); groupIndex++) {
                entries.add(DetailEntry.section(text("alternative_group", groupIndex + 1)));
                for (String id : node.requiresAny().get(groupIndex)) {
                    entries.add(dependencyEntry(id, "or"));
                }
            }
        }

        return entries;
    }

    private DetailEntry dependencyEntry(String id, String kind) {
        TechnologyNode dependency = data.nodesById().get(id);
        String label = dependency == null ? id : dependency.name();
        String prefix = kind.equals("or") ? "◇ " : "• ";
        return new DetailEntry(Component.literal(prefix + label), LINK,
                id, false, false, 0);
    }

    private void addList(List<DetailEntry> entries, String section, List<String> values) {
        entries.add(DetailEntry.section(text(section)));
        if (values.isEmpty()) {
            entries.add(DetailEntry.body(text("no_entries")));
            return;
        }
        for (String value : values) {
            entries.add(DetailEntry.body(Component.literal("• " + value)));
        }
    }

    private int measureDetails(List<DetailEntry> entries, int contentWidth) {
        int height = 0;
        for (DetailEntry entry : entries) {
            height += entry.gapBefore();
            if (entry.divider()) {
                height += 10;
            } else if (entry.recipeId() != null) {
                height += RECIPE_CARD_HEIGHT + 3;
            } else if (entry.structure() != null) {
                height += measureStructure(entry.structure(), contentWidth);
            } else {
                int lineCount = Math.max(1, font.split(entry.text(), contentWidth).size());
                height += lineCount * 10 + (entry.heading() ? 3 : 2);
            }
        }
        return height;
    }

    private static final int RECIPE_CARD_HEIGHT = 38;

    private ItemStack renderRecipeCard(GuiGraphics graphics, String recipeId, int x, int y,
                                       int contentWidth, int mouseX, int mouseY,
                                       int contentTop, int contentBottom) {
        RecipeHolder<?> holder = findRecipe(recipeId);
        int bottom = y + RECIPE_CARD_HEIGHT;
        graphics.fill(x, y, x + contentWidth, bottom, 0xAA171B1D);
        graphics.fill(x, y, x + contentWidth, y + 1, 0xFF48443E);
        Component outputName = holder == null ? Component.literal(recipeId)
                : holder.value().getResultItem(Minecraft.getInstance().level.registryAccess()).getHoverName();
        graphics.drawString(font, clip(outputName.getString(), contentWidth - 8), x + 4, y + 3, TEXT, false);
        if (holder == null) {
            graphics.drawString(font, text("recipe.unavailable"), x + 4, y + 19, MUTED, false);
            return ItemStack.EMPTY;
        }

        List<Ingredient> ingredients = holder.value().getIngredients().stream().filter(ingredient -> !ingredient.isEmpty()).toList();
        int availableWidth = Math.max(0, contentWidth - 34);
        int visibleInputs = Math.min(4, ingredients.size());
        int gap = visibleInputs <= 1 ? 0 : Math.min(3, Math.max(0, (availableWidth - visibleInputs * 16) / (visibleInputs - 1)));
        int cursorX = x + 5;
        ItemStack hovered = ItemStack.EMPTY;
        for (int index = 0; index < visibleInputs; index++) {
            ItemStack[] variants = ingredients.get(index).getItems();
            if (variants.length == 0) continue;
            ItemStack display = variants[0];
            graphics.renderItem(display, cursorX, y + 18);
            if (contains(cursorX, y + 17, 18, 18, mouseX, mouseY)
                    && mouseY >= contentTop && mouseY < contentBottom) hovered = display;
            cursorX += 16 + gap;
        }
        if (ingredients.size() > visibleInputs) {
            String moreInputs = "+" + (ingredients.size() - visibleInputs);
            graphics.drawString(font, moreInputs,
                    Math.max(x + 5, x + contentWidth - 40 - font.width(moreInputs)), y + 23, MUTED, false);
        }
        graphics.drawString(font, "→", Math.max(x + 7, x + contentWidth - 34), y + 22, COPPER, false);
        ItemStack output = holder.value().getResultItem(Minecraft.getInstance().level.registryAccess());
        int outputX = x + Math.max(5, contentWidth - 20);
        graphics.renderItem(output, outputX, y + 18);
        if (contains(outputX, y + 17, 18, 18, mouseX, mouseY)
                && mouseY >= contentTop && mouseY < contentBottom) hovered = output;
        return hovered;
    }

    private RecipeHolder<?> findRecipe(String value) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return null;
        ResourceLocation id = ResourceLocation.tryParse(value);
        return id == null ? null : minecraft.level.getRecipeManager().byKey(id).map(RecipeHolder::of).orElse(null);
    }

    private int measureStructure(TechnologyStructure structure, int contentWidth) {
        int height = 19;
        for (List<String> layer : structure.layers()) height += 15 + layer.size() * 11;
        for (Map.Entry<String, String> entry : structure.mapping().entrySet()) {
            Component line = structureMappingLabel(entry.getKey(), entry.getValue());
            height += Math.max(1, font.split(line, Math.max(24, contentWidth - 20)).size()) * 10;
        }
        return height + 4;
    }

    private int renderStructure(GuiGraphics graphics, TechnologyStructure structure, int x, int y,
                                int contentWidth, int contentTop, int contentBottom,
                                int mouseX, int mouseY) {
        int startY = y;
        Component name = Component.literal(Minecraft.getInstance().getLanguageManager().getSelected().startsWith("en_")
                ? structure.nameEn() : structure.name());
        graphics.drawString(font, name, x + 3, y + 2, LINK, false);
        y += 17;
        int rowWidth = structure.layers().get(0).get(0).length();
        for (int layerIndex = 0; layerIndex < structure.layers().size(); layerIndex++) {
            List<String> rows = structure.layers().get(layerIndex);
            graphics.drawString(font, text("structure.layer", layerIndex + 1), x + 3, y, MUTED, false);
            y += 12;
            for (String row : rows) {
                int rowX = x + 4;
                for (int column = 0; column < rowWidth; column++) {
                    char symbol = row.charAt(column);
                    int cellX = rowX + column * 11;
                    graphics.fill(cellX, y, cellX + 10, y + 10, symbol == ' ' ? 0x55303434 : 0xFF303638);
                    String label = symbol == ' ' ? "·" : Character.toString(symbol);
                    graphics.drawString(font, label, cellX + 2, y + 1, symbol == ' ' ? MUTED : TEXT, false);
                }
                y += 11;
            }
            y += 4;
        }
        for (Map.Entry<String, String> entry : structure.mapping().entrySet()) {
            Component label = structureMappingLabel(entry.getKey(), entry.getValue());
            List<FormattedCharSequence> lines = font.split(label, Math.max(24, contentWidth - 20));
            for (FormattedCharSequence line : lines) {
                if (y >= contentTop && y + 9 <= contentBottom) graphics.drawString(font, line, x + 8, y, MUTED, false);
                y += 10;
            }
        }
        return Math.max(1, y - startY + 4);
    }

    private Component structureMappingLabel(String symbol, String itemId) {
        String blockId = itemId.replaceFirst("\\[.*$", "");
        ResourceLocation id = ResourceLocation.tryParse(blockId);
        Component itemName = id == null ? Component.literal(itemId)
                : Component.translatable(BuiltInRegistries.ITEM.get(id).getDescriptionId());
        return Component.literal(symbol + " = ").append(itemName);
    }

    private void renderNodeHover(GuiGraphics graphics, int mouseX, int mouseY) {
        for (NodeRect rect : nodeHitboxes) {
            if (contains(rect.x(), rect.y(), rect.width(), rect.height(), mouseX, mouseY)
                    && lastGraphCanvas != null && mouseY >= lastGraphCanvas.y() + 22
                    && contains(lastGraphCanvas.x(), lastGraphCanvas.y(), lastGraphCanvas.width(),
                            lastGraphCanvas.height(), mouseX, mouseY)) {
                TechnologyNode node = rect.node();
                List<FormattedCharSequence> tooltipLines = new ArrayList<>();
                for (Component line : List.of(Component.literal(node.name()), statusLabel(node.status()))) {
                    tooltipLines.addAll(font.split(line, Math.max(80, Math.min(240, width - 16))));
                }
                graphics.renderTooltip(font, tooltipLines, mouseX, mouseY);
                return;
            }
        }
    }

    private void renderScrollbar(GuiGraphics graphics, int x, int y, int viewport, int content,
                                 int scroll, int color) {
        if (viewport <= 0 || content <= viewport) {
            return;
        }
        int trackHeight = viewport;
        int thumbHeight = Math.max(18, viewport * viewport / content);
        int travel = Math.max(0, trackHeight - thumbHeight);
        int maxScroll = content - viewport;
        int thumbY = y + (maxScroll == 0 ? 0 : travel * scroll / maxScroll);
        graphics.fill(x, y, x + 2, y + trackHeight, 0xAA454A49);
        graphics.fill(x, thumbY, x + 2, thumbY + thumbHeight, color);
    }

    private void renderHorizontalScrollbar(GuiGraphics graphics, Panel canvas, int contentWidth, int scroll) {
        if (canvas.width() <= 0 || contentWidth <= canvas.width()) {
            return;
        }
        int trackWidth = canvas.width();
        int thumbWidth = Math.max(24, trackWidth * trackWidth / contentWidth);
        int travel = trackWidth - thumbWidth;
        int maxScroll = contentWidth - trackWidth;
        int thumbX = canvas.x() + (maxScroll == 0 ? 0 : travel * scroll / maxScroll);
        graphics.fill(canvas.x(), canvas.y() + canvas.height() - 2,
                canvas.x() + canvas.width(), canvas.y() + canvas.height(), 0xAA454A49);
        graphics.fill(thumbX, canvas.y() + canvas.height() - 2,
                thumbX + thumbWidth, canvas.y() + canvas.height(), 0xFF806C58);
    }

    private void drawSmallButton(GuiGraphics graphics, int x, int y, String label) {
        graphics.fill(x, y, x + 21, y + 20, 0xFF363B3B);
        graphics.fill(x, y, x + 21, y + 1, 0xFF62594D);
        graphics.drawString(font, label, x + 7, y + 5, TEXT, false);
    }

    private void cycleEra(int direction) {
        int slots = orderedEras.size() + 1;
        int selectedSlot = eraFilterIndex + 1;
        eraFilterIndex = Math.floorMod(selectedSlot + direction, slots) - 1;
        graphScrollX = 0;
        graphScrollY = 0;
        selectFirstVisibleNode();
    }

    private void cycleBranch(int direction) {
        branchIndex = Math.floorMod(branchIndex + direction, data.branches().size() + 1);
        graphScrollX = 0;
        graphScrollY = 0;
        selectFirstVisibleNode();
    }

    private void selectFirstVisibleNode() {
        String branch = selectedBranch();
        selectedNodeId = data.nodes().stream()
                .filter(node -> branch == null || branch.equals(node.branch()))
                .filter(node -> eraFilterIndex < 0 || orderedEras.get(eraFilterIndex).equals(eraOf(node)))
                .map(TechnologyNode::id).findFirst().orElse(null);
        detailScroll = 0;
    }

    private String selectedBranch() {
        return branchIndex == 0 ? null : data.branches().get(branchIndex - 1);
    }

    private Component branchLabel(String branch) {
        if (branch.equals("all")) {
            return text("branch.all");
        }
        return Component.translatable(GUI + "branch." + branch);
    }

    private Component eraLabel(String era) {
        return Component.translatable(GUI + "era." + era);
    }

    private String eraOf(TechnologyNode node) {
        // TechnologyNode retains its legacy display-group accessor; TechnologyTreeData fills it from the source era.
        return node.stage();
    }

    private Component statusLabel(String status) {
        return Component.translatable(GUI + "status." + status);
    }

    private Component text(String key, Object... args) {
        return Component.translatable(GUI + key, args);
    }

    private int statusColor(String status) {
        return switch (status) {
            case "implemented" -> GREEN;
            case "in_progress" -> AMBER;
            default -> MUTED;
        };
    }

    private String clip(String value, int maxWidth) {
        if (maxWidth <= 0 || font.width(value) <= maxWidth) {
            return maxWidth <= 0 ? "" : value;
        }
        String ellipsis = "…";
        return font.plainSubstrByWidth(value, Math.max(0, maxWidth - font.width(ellipsis))) + ellipsis;
    }

    private int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private boolean contains(int x, int y, int boxWidth, int boxHeight, double mouseX, double mouseY) {
        return mouseX >= x && mouseX < x + boxWidth && mouseY >= y && mouseY < y + boxHeight;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_1) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (contains(width - 112, 5, 76, 24, mouseX, mouseY)) {
            Minecraft.getInstance().setScreen(new ElementReferenceScreen(this));
            return true;
        }
        if (contains(width - 32, 5, 28, 26, mouseX, mouseY)) {
            onClose();
            return true;
        }
        if (!data.isAvailable()) {
            return true;
        }
        if (lastBranchPanel != null && contains(lastBranchPanel.x(), lastBranchPanel.y(),
                lastBranchPanel.width(), lastBranchPanel.height(), mouseX, mouseY)
                && lastBranchPanel.width() > 0) {
            int listTop = lastBranchPanel.y() + 31;
            int rowHeight = BRANCH_ROW_HEIGHT;
            int listBottom = lastBranchPanel.y() + lastBranchPanel.height() - 5;
            int row = (int) ((mouseY - listTop + branchScroll) / rowHeight);
            if (mouseY >= listTop && mouseY < listBottom && row >= 0 && row <= data.branches().size()) {
                branchIndex = row;
                graphScrollX = 0;
                graphScrollY = 0;
                selectFirstVisibleNode();
                return true;
            }
        }
        if (lastGraphPanel != null && compactLayout && contains(lastGraphPanel.x(), lastGraphPanel.y(),
                lastGraphPanel.width(), 27, mouseX, mouseY)) {
            cycleBranch(mouseX < lastGraphPanel.x() + 34 ? -1 : 1);
            return true;
        }
        int eraControlsY = lastGraphPanel == null ? 0 : lastGraphPanel.y() + (compactLayout ? 28 : 0);
        int eraControlsHeight = compactLayout ? 25 : 29;
        if (lastGraphPanel != null && contains(lastGraphPanel.x(), eraControlsY,
                lastGraphPanel.width(), eraControlsHeight, mouseX, mouseY)) {
            cycleEra(mouseX < lastGraphPanel.x() + 34 ? -1 : 1);
            return true;
        }
        if (lastDetailPanel != null && contains(lastDetailPanel.x(), lastDetailPanel.y(),
                lastDetailPanel.width(), lastDetailPanel.height(), mouseX, mouseY)) {
            for (LinkHitbox hitbox : linkHitboxes) {
                if (contains(hitbox.x(), hitbox.y(), hitbox.width(), hitbox.height(), mouseX, mouseY)) {
                    navigateTo(hitbox.nodeId());
                    return true;
                }
            }
        }
        if (lastGraphCanvas != null && mouseY >= lastGraphCanvas.y() + 22 && contains(lastGraphCanvas.x(), lastGraphCanvas.y(),
                lastGraphCanvas.width(), lastGraphCanvas.height(), mouseX, mouseY)) {
            for (NodeRect rect : nodeHitboxes) {
                if (contains(rect.x(), rect.y(), rect.width(), rect.height(), mouseX, mouseY)) {
                    selectedNodeId = rect.node().id();
                    detailScroll = 0;
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        if (lastBranchPanel != null && contains(lastBranchPanel.x(), lastBranchPanel.y(),
                lastBranchPanel.width(), lastBranchPanel.height(), mouseX, mouseY)) {
            int visibleHeight = Math.max(0, lastBranchPanel.height() - 36);
            int maxScroll = Math.max(0, (data.branches().size() + 1) * BRANCH_ROW_HEIGHT - visibleHeight);
            branchScroll = clamp(branchScroll - (int) Math.round(scrollY * BRANCH_ROW_HEIGHT), 0, maxScroll);
            return true;
        }
        if (lastGraphCanvas != null && contains(lastGraphCanvas.x(), lastGraphCanvas.y(),
                lastGraphCanvas.width(), lastGraphCanvas.height(), mouseX, mouseY)) {
            if (hasShiftDown()) {
                graphScrollX = Math.max(0, graphScrollX - (int) Math.round(scrollY * 42));
            } else {
                graphScrollY = Math.max(0, graphScrollY - (int) Math.round(scrollY * 42));
            }
            return true;
        }
        if (lastDetailPanel != null && contains(lastDetailPanel.x(), lastDetailPanel.y(),
                lastDetailPanel.width(), lastDetailPanel.height(), mouseX, mouseY)) {
            detailScroll = clamp(detailScroll - (int) Math.round(scrollY * 34), 0, detailMaxScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollY);
    }

    private void navigateTo(String nodeId) {
        TechnologyNode node = data.nodesById().get(nodeId);
        if (node == null) {
            return;
        }
        branchIndex = data.branches().indexOf(node.branch()) + 1;
        eraFilterIndex = orderedEras.indexOf(eraOf(node));
        selectedNodeId = node.id();
        graphScrollX = 0;
        graphScrollY = 0;
        detailScroll = 0;
        if (lastBranchPanel != null && !compactLayout) {
            int top = branchIndex * BRANCH_ROW_HEIGHT;
            int viewport = lastBranchPanel.height() - 36;
            branchScroll = clamp(branchScroll, Math.max(0, top + BRANCH_ROW_HEIGHT - viewport), top);
        }
        int viewport = lastGraphCanvas == null ? 200 : lastGraphCanvas.height();
        int margin = Math.max(0, (viewport - 26 - NODE_CARD_HEIGHT) / 2);
        graphScrollY = Math.max(0, rowIndexInEra(node) * NODE_ROW_HEIGHT - margin);
    }

    private int rowIndexInEra(TechnologyNode target) {
        String branch = selectedBranch();
        int index = 0;
        for (TechnologyNode node : data.nodes()) {
            if ((branch == null || branch.equals(node.branch())) && eraOf(target).equals(eraOf(node))) {
                if (node.id().equals(target.id())) {
                    return index;
                }
                index++;
            }
        }
        return 0;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT) {
            cycleEra(-1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_RIGHT) {
            cycleEra(1);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(returnScreen);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private record Panel(int x, int y, int width, int height) {
    }

    private record Layout(Panel branches, Panel graph, Panel details, boolean compact) {
    }

    private record GraphContents(List<String> eras, Map<String, List<TechnologyNode>> nodesByEra) {
    }

    private record NodeRect(TechnologyNode node, int x, int y, int width, int height) {
    }

    private record LinkHitbox(int x, int y, int width, int height, String nodeId) {
    }

    private record DetailEntry(Component text, int color, String linkId, boolean heading,
                               boolean divider, int gapBefore, String recipeId,
                               TechnologyStructure structure) {
        private DetailEntry(Component text, int color, String linkId, boolean heading,
                            boolean divider, int gapBefore) {
            this(text, color, linkId, heading, divider, gapBefore, null, null);
        }

        private static DetailEntry section(Component text) {
            return new DetailEntry(text, COPPER, null, true, false, 6);
        }

        private static DetailEntry body(Component text) {
            return new DetailEntry(text, MUTED, null, false, false, 0);
        }

        private static DetailEntry separator() {
            return new DetailEntry(Component.empty(), MUTED, null, false, true, 5);
        }

        private static DetailEntry recipe(String recipeId) {
            return new DetailEntry(Component.empty(), TEXT, null, false, false, 0, recipeId, null);
        }

        private static DetailEntry structure(TechnologyStructure structure) {
            return new DetailEntry(Component.empty(), MUTED, null, false, false, 0, null, structure);
        }
    }
}
