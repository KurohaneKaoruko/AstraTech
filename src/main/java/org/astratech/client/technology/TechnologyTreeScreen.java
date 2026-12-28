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
import net.minecraft.world.item.crafting.CampfireCookingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import org.astratech.content.forming.FormingRecipe;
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
    private int firstRecipe = -1, firstStructure = -1;
    private final List<DetailJump> jumps = new ArrayList<>();
    private String selectedNodeId;
    private Panel lastBranchPanel;
    private Panel lastGraphPanel;
    private Panel lastDetailPanel;
    private Panel lastGraphCanvas;
    private boolean compactLayout;
    private double graphZoom = 1.0;
    private boolean draggingGraph;
    private boolean focusGraph = true;
    private int graphMaxX, graphMaxY;
    private TechnologyGraphLayout.Result graphLayout;
    private net.minecraft.client.gui.components.EditBox searchBox;
    private String searchQuery = "";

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

    @Override protected void init() {
        super.init();
        int x = width / 3;
        int boxWidth = Math.max(40, Math.min(180, width - 124 - x));
        searchBox = new net.minecraft.client.gui.components.EditBox(font, x, 7, boxWidth, 18, text("search"));
        searchBox.setHint(text("search"));
        searchBox.setMaxLength(80);
        searchBox.setValue(searchQuery);
        searchBox.setResponder(query -> {
            searchQuery = query.strip().toLowerCase(java.util.Locale.ROOT);
            if (!searchQuery.isEmpty()) {
                branchIndex = 0;
                eraFilterIndex = -1;
                data.nodes().stream().filter(this::matchesSearch).findFirst().ifPresent(node -> selectedNodeId = node.id());
            }
            focusGraph = true;
        });
        addWidget(searchBox);
    }

    private boolean matchesSearch(TechnologyNode node) {
        return searchQuery.isEmpty() || (node.name() + " " + node.nameEn() + " " + node.id())
                .toLowerCase(java.util.Locale.ROOT).contains(searchQuery);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xFF111416);
        renderHeader(graphics);
        if (searchBox != null) searchBox.render(graphics, mouseX, mouseY, partialTick);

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
        graphics.drawString(font, clip(title.getString(), Math.max(0, width / 3 - 24)), 14, 9, TEXT, false);

        if (height >= 260 && orderedEras.size() == 4) {
            int slot = (width - 24) / 4;
            for (int i = 0; i < 4; i++) {
                int x = 12 + i * slot;
                boolean selected = eraFilterIndex == i;
                graphics.fill(x, 28, x + slot - 3, 46, selected ? 0xFF57402F : 0xFF283138);
                graphics.fill(x, 44, x + slot - 3, 46, selected ? COPPER : 0xFF46555C);
                String label = (i + 1) + "  " + text("route." + orderedEras.get(i)).getString();
                graphics.drawCenteredString(font, clip(label, slot - 7), x + (slot - 3) / 2, 32, selected ? COPPER : TEXT);
            }
        } else if (height >= 260) {
            graphics.drawString(font, clip(text("subtitle").getString(), width - 28), 14, 30, MUTED, false);
        }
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

        List<TechnologyNode> visible = visibleNodes();
        graphLayout = TechnologyGraphLayout.arrange(visible);
        int cardWidth = (int) Math.round(154 * graphZoom);
        int cardHeight = (int) Math.round(NODE_CARD_HEIGHT * graphZoom);
        int cellWidth = (int) Math.round(194 * graphZoom);
        int cellHeight = (int) Math.round(78 * graphZoom);
        int contentWidth = 24 + graphLayout.columns() * cellWidth;
        int contentHeight = 24 + graphLayout.rows() * cellHeight;
        graphMaxX = Math.max(0, contentWidth - canvasWidth);
        graphMaxY = Math.max(0, contentHeight - canvasHeight);
        if (focusGraph && selectedNodeId != null) {
            var selected = graphLayout.cells().get(selectedNodeId);
            if (selected != null) {
                graphScrollX = selected.column() * cellWidth - (canvasWidth - cardWidth) / 2;
                graphScrollY = selected.row() * cellHeight - (canvasHeight - cardHeight) / 2;
            }
            focusGraph = false;
        }
        graphScrollX = clamp(graphScrollX, 0, graphMaxX);
        graphScrollY = clamp(graphScrollY, 0, graphMaxY);
        nodeHitboxes.clear();
        Map<String, NodeRect> rects = new LinkedHashMap<>();
        for (var node : visible) {
            var cell = graphLayout.cells().get(node.id());
            var rect = new NodeRect(node, canvas.x() + 12 + cell.column() * cellWidth - graphScrollX,
                    canvas.y() + 24 + cell.row() * cellHeight - graphScrollY, cardWidth, cardHeight);
            rects.put(node.id(), rect);
            nodeHitboxes.add(rect);
        }
        graphics.enableScissor(canvas.x(), canvas.y(), canvas.x() + canvas.width(), canvas.y() + canvas.height());
        int grid = Math.max(8, (int) Math.round(16 * graphZoom));
        for (int x = canvas.x() - graphScrollX % grid; x < canvas.x() + canvas.width(); x += grid)
            for (int y = canvas.y() - graphScrollY % grid; y < canvas.y() + canvas.height(); y += grid)
                graphics.fill(x, y, x + 1, y + 1, 0xFF293133);
        renderEdges(graphics, rects);
        for (NodeRect rect : nodeHitboxes) {
            if (rect.x() + rect.width() >= canvas.x() && rect.x() < canvas.x() + canvas.width()
                    && rect.y() + rect.height() >= canvas.y() && rect.y() < canvas.y() + canvas.height())
                renderNodeCard(graphics, rect);
        }
        graphics.disableScissor();
        graphics.fill(canvas.x(), canvas.y(), canvas.x() + canvas.width(), canvas.y() + 17, 0xE61B2022);
        graphics.drawString(font, text("graph_controls", (int) Math.round(graphZoom * 100)),
                canvas.x() + 5, canvas.y() + 4, MUTED, false);
        renderScrollbar(graphics, panel.x() + panel.width() - 5, canvas.y(), canvas.height(),
                contentHeight, graphScrollY, 0xFF806C58);
        renderHorizontalScrollbar(graphics, canvas, contentWidth, graphScrollX);
    }

    private List<TechnologyNode> visibleNodes() {
        java.util.Set<String> visible = new java.util.LinkedHashSet<>();
        String branch = selectedBranch();
        for (var node : data.nodes()) if (matchesSearch(node) && (branch == null || branch.equals(node.branch()))
                && (eraFilterIndex < 0 || orderedEras.get(eraFilterIndex).equals(eraOf(node)))) visible.add(node.id());
        List<String> pending = new ArrayList<>(visible);
        for (int index = 0; index < pending.size(); index++) {
            var node = data.nodesById().get(pending.get(index));
            if (node == null) continue;
            for (String parent : TechnologyGraphLayout.parents(node))
                if (data.nodesById().containsKey(parent) && visible.add(parent)) pending.add(parent);
        }
        return data.nodes().stream().filter(node -> visible.contains(node.id())).toList();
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
        int middleX = endX - Math.max(8, (int) Math.round(16 * graphZoom));
        fillLine(graphics, startX, startY, middleX, startY, color);
        fillLine(graphics, middleX, startY, middleX, endY, color);
        fillLine(graphics, middleX, endY, endX, endY, color);
        graphics.fill(endX - 3, endY - 2, endX, endY + 3, color);
    }

    private void fillLine(GuiGraphics graphics, int x1, int y1, int x2, int y2, int color) {
        int left = Math.min(x1, x2);
        int top = Math.min(y1, y2);
        int right = Math.max(x1, x2) + 1;
        int bottom = Math.max(y1, y2) + 1;
        graphics.fill(left, top, right, bottom, color);
    }

    private void renderNodeCard(GuiGraphics graphics, NodeRect screenRect) {
        graphics.pose().pushPose();
        graphics.pose().translate(screenRect.x(), screenRect.y(), 0);
        graphics.pose().scale((float) graphZoom, (float) graphZoom, 1);
        NodeRect rect = new NodeRect(screenRect.node(), 0, 0, 154, NODE_CARD_HEIGHT);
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
        graphics.pose().popPose();
    }

    private void renderDetails(GuiGraphics graphics, Panel panel, int mouseX, int mouseY) {
        linkHitboxes.clear();
        jumps.clear();
        TechnologyNode node = selectedNodeId == null ? null : data.nodesById().get(selectedNodeId);
        if (node == null) {
            graphics.drawString(font, text("details_title"), panel.x() + 10, panel.y() + 9, COPPER, false);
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
        List<DetailEntry> entries = detailEntries(node, contentWidth);
        int totalHeight = measureDetails(entries, contentWidth);
        detailHeader(graphics, panel, mouseX, mouseY);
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
            if (entry.recipe() != null) {
                int cardHeight = entry.recipe().height();
                if (y < contentBottom && y + cardHeight > contentTop) {
                    ItemStack hovered = renderRecipeCard(graphics, entry.recipe(), contentX, y,
                            contentWidth, mouseX, mouseY, contentTop, contentBottom);
                    if (!hovered.isEmpty()) hoveredStack = hovered;
                }
                y += cardHeight + 3;
                continue;
            }
            if (entry.structure() != null) {
                y += layoutStructure(graphics, entry.structure(), contentX, y, contentWidth);
                continue;
            }
            List<FormattedCharSequence> lines = font.split(entry.text(), contentWidth);
            int lineHeight = LINE;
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

    private List<DetailEntry> detailEntries(TechnologyNode node, int contentWidth) {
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
            for (String recipeId : node.recipeIds()) entries.add(DetailEntry.recipe(recipeCard(recipeId, contentWidth)));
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
        firstRecipe = firstStructure = -1;
        for (DetailEntry entry : entries) {
            height += entry.gapBefore();
            if (entry.divider()) {
                height += 10;
            } else if (entry.recipe() != null) {
                if (firstRecipe < 0) firstRecipe = height;
                height += entry.recipe().height() + 3;
            } else if (entry.structure() != null) {
                if (firstStructure < 0) firstStructure = height;
                height += layoutStructure(null, entry.structure(), 0, 0, contentWidth);
            } else {
                height += font.split(entry.text(), contentWidth).size() * LINE + (entry.heading() ? 3 : 2);
            }
        }
        return height;
    }

    private void detailHeader(GuiGraphics graphics, Panel panel, int mouseX, int mouseY) {
        int right = panel.x() + panel.width() - 8;
        if (firstStructure >= 0) right = detailJump(graphics, right, panel.y() + 5, "jump.structure", firstStructure, mouseX, mouseY);
        if (firstRecipe >= 0) right = detailJump(graphics, right, panel.y() + 5, "jump.recipe", firstRecipe, mouseX, mouseY);
        graphics.drawString(font, clip(text("details_title").getString(), right - panel.x() - 10),
                panel.x() + 10, panel.y() + 9, COPPER, false);
    }

    private int detailJump(GuiGraphics graphics, int right, int top, String key, int offset, int mouseX, int mouseY) {
        Component label = text(key);
        int w = font.width(label) + 10;
        int x = right - w;
        jumps.add(new DetailJump(x, top, w, offset));
        graphics.fill(x, top, right, top + 17, contains(x, top, w, 17, mouseX, mouseY) ? 0xFF415356 : 0xFF303A3C);
        graphics.drawString(font, label, x + 5, top + 4, LINK, false);
        return x - 4;
    }

    private static final int SLOT = 20;
    private static final int LINE = 10;

    /** The measured card also supplies the cells to draw, including every empty recipe slot. */
    private record RecipeCard(List<FormattedCharSequence> title, List<FormattedCharSequence> method,
                              List<Ingredient> cells, int columns, int inputCount, ItemStack output) {
        int rows() { return (cells.size() + columns - 1) / columns; }
        int gridOffset() { return 6 + (title.size() + method.size()) * LINE; }
        int height() { return gridOffset() + rows() * SLOT + 5; }
    }

    private RecipeCard recipeCard(String recipeId, int contentWidth) {
        var holder = findRecipe(recipeId);
        int wrap = Math.max(24, contentWidth - 10);
        if (holder == null) {
            return new RecipeCard(List.of(), font.split(text("recipe.unavailable"), wrap),
                    List.of(), 1, 1, ItemStack.EMPTY);
        }
        var recipe = holder.value();
        var inputs = recipe.getIngredients();
        var output = recipe.getResultItem(Minecraft.getInstance().level.registryAccess());
        List<Ingredient> cells = new ArrayList<>();
        int columns;
        int count = 1;
        Component method;
        if (recipe instanceof ShapedRecipe shaped) {
            int w = shaped.getRecipeWidth(), h = shaped.getRecipeHeight();
            columns = Math.max(2, Math.max(w, h));
            // Anchor smaller patterns at the top left of the smallest vanilla grid that fits.
            for (int row = 0; row < columns; row++) {
                for (int col = 0; col < columns; col++) {
                    cells.add(row < h && col < w ? inputs.get(row * w + col) : Ingredient.EMPTY);
                }
            }
            method = text(columns == 2 ? "recipe.inventory" : "recipe.table");
        } else if (recipe instanceof ShapelessRecipe) {
            columns = inputs.size() <= 4 ? 2 : 3;
            cells.addAll(inputs);
            while (cells.size() < columns * columns) cells.add(Ingredient.EMPTY);
            method = text("recipe.shapeless", columns, columns);
        } else {
            cells.addAll(inputs);
            columns = Math.max(1, Math.min(3, cells.size()));
            if (recipe instanceof FormingRecipe forming) {
                count = forming.inputCount();
                method = text("recipe.forming", forming.strokes());
            } else if (recipe instanceof CampfireCookingRecipe cooking) {
                method = text("recipe.campfire", cooking.getCookingTime());
            } else if (recipe instanceof StonecutterRecipe) {
                method = Component.translatable("block.minecraft.stonecutter");
            } else {
                method = text("section.inputs");
            }
        }
        return new RecipeCard(font.split(output.getHoverName(), wrap), font.split(method, wrap),
                cells, columns, count, output);
    }

    private ItemStack renderRecipeCard(GuiGraphics graphics, RecipeCard card, int x, int y,
                                       int contentWidth, int mouseX, int mouseY, int contentTop, int contentBottom) {
        int bottom = y + card.height();
        graphics.fill(x, y, x + contentWidth, bottom, 0xFF14191B);
        graphics.fill(x, y, x + contentWidth, y + 1, 0xFF48443E);
        int lineY = y + 4;
        for (var line : card.title()) {
            graphics.drawString(font, line, x + 5, lineY, TEXT, false);
            lineY += LINE;
        }
        for (var line : card.method()) {
            graphics.drawString(font, line, x + 5, lineY, LINK, false);
            lineY += LINE;
        }
        if (card.cells().isEmpty()) return ItemStack.EMPTY;
        int gridY = y + card.gridOffset();
        int gridWidth = card.columns() * SLOT;
        int gridX = x + (contentWidth - gridWidth - 24 - SLOT) / 2;
        int centerY = gridY + card.rows() * SLOT / 2;
        boolean inside = mouseY >= contentTop && mouseY < contentBottom;
        ItemStack hovered = ItemStack.EMPTY;
        // Advance all alternatives together, so a row of logs shows one coherent example.
        long variant = Minecraft.getInstance().level.getGameTime() / 40L;
        for (int i = 0; i < card.cells().size(); i++) {
            int sx = gridX + i % card.columns() * SLOT;
            int sy = gridY + i / card.columns() * SLOT;
            if (sy + SLOT <= contentTop || sy >= contentBottom) continue;
            Ingredient ingredient = card.cells().get(i);
            ItemStack[] items = ingredient.getItems();
            ItemStack stack = items.length == 0 ? ItemStack.EMPTY : items[Math.floorMod(variant, items.length)];
            if (!stack.isEmpty() && card.inputCount() != 1) stack = stack.copyWithCount(card.inputCount());
            renderSlot(graphics, stack, sx, sy, false);
            if (stack.isEmpty() && !ingredient.isEmpty()) graphics.drawString(font, "?", sx + 7, sy + 6, RED, false);
            if (inside && contains(sx, sy, SLOT, SLOT, mouseX, mouseY)) hovered = stack;
        }
        int arrow = gridX + gridWidth + 5;
        graphics.fill(arrow, centerY - 1, arrow + 12, centerY + 1, COPPER);
        for (int i = 0; i < 4; i++) {
            graphics.fill(arrow + 9 + i, centerY - 4 + i, arrow + 11 + i, centerY + 4 - i, COPPER);
        }
        int resultX = gridX + gridWidth + 24;
        int resultY = centerY - SLOT / 2;
        renderSlot(graphics, card.output(), resultX, resultY, true);
        if (inside && contains(resultX, resultY, SLOT, SLOT, mouseX, mouseY)) hovered = card.output();
        return hovered;
    }

    private void renderSlot(GuiGraphics graphics, ItemStack stack, int x, int y, boolean output) {
        graphics.fill(x, y, x + SLOT - 1, y + SLOT - 1, output ? 0xFFBC905F : 0xFF495356);
        graphics.fill(x + 1, y + 1, x + SLOT - 2, y + SLOT - 2, output ? 0xFF3F342A : 0xFF252D30);
        if (!stack.isEmpty()) {
            graphics.renderItem(stack, x + 2, y + 2);
            graphics.renderItemDecorations(font, stack, x + 2, y + 2);
        }
    }

    private RecipeHolder<?> findRecipe(String value) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return null;
        ResourceLocation id = ResourceLocation.tryParse(value);
        return id == null ? null : minecraft.level.getRecipeManager().byKey(id).map(RecipeHolder::of).orElse(null);
    }

    /** Traverse exactly the same rows to measure and render, including wrapped titles and legends. */
    private int layoutStructure(GuiGraphics graphics, TechnologyStructure structure, int x, int y, int contentWidth) {
        int startY = y;
        boolean oriented = structure.mapping().values().stream().anyMatch(id -> id.contains("facing="));
        boolean gaps = structure.layers().stream().flatMap(List::stream).anyMatch(row -> row.indexOf(' ') >= 0);
        Component name = Component.literal(Minecraft.getInstance().getLanguageManager().getSelected().startsWith("en_")
                ? structure.nameEn() : structure.name());
        y = structureText(graphics, name, x + 3, y + 2, contentWidth - 6, LINK) + 3;
        if (oriented) y = structureText(graphics, text("structure.orientation"), x + 3, y, contentWidth - 6, MUTED) + 3;
        if (gaps) y = structureText(graphics, text("structure.gap"), x + 3, y, contentWidth - 6, MUTED) + 3;
        for (int layerIndex = 0; layerIndex < structure.layers().size(); layerIndex++) {
            List<String> rows = structure.layers().get(layerIndex);
            if (graphics != null) graphics.drawString(font, text("structure.layer", layerIndex + 1), x + 3, y, COPPER, false);
            y += 12;
            for (String row : rows) {
                if (graphics != null) {
                    for (int column = 0; column < row.length(); column++) {
                        char symbol = row.charAt(column);
                        int cellX = x + 4 + column * 14;
                        String id = structure.mapping().get(Character.toString(symbol));
                        boolean air = "minecraft:air".equals(id);
                        int color = air ? 0xFF203337 : symbol == '0' ? 0xFF59412B : 0xFF303638;
                        graphics.fill(cellX, y, cellX + 13, y + 13, symbol == ' ' ? 0x5516191A : color);
                        if (symbol != ' ') {
                            String label = Character.toString(symbol);
                            graphics.drawString(font, label, cellX + (13 - font.width(label)) / 2, y + 2, air ? LINK : TEXT, false);
                        }
                    }
                }
                y += 14;
            }
            y += 5;
        }
        for (var entry : structure.mapping().entrySet()) {
            Component label = structureMappingLabel(entry.getKey(), entry.getValue());
            y = structureText(graphics, label, x + 4, y, contentWidth - 8,
                    "minecraft:air".equals(entry.getValue()) ? LINK : MUTED) + 2;
        }
        return y - startY + 4;
    }

    private int structureText(GuiGraphics graphics, Component text, int x, int y, int width, int color) {
        for (var line : font.split(text, Math.max(24, width))) {
            if (graphics != null) graphics.drawString(font, line, x, y, color, false);
            y += LINE;
        }
        return y;
    }

    private Component structureMappingLabel(String symbol, String encoded) {
        int bracket = encoded.indexOf('[');
        String blockId = bracket < 0 ? encoded : encoded.substring(0, bracket);
        ResourceLocation id = ResourceLocation.tryParse(blockId);
        Component name = id == null ? Component.literal(blockId)
                : BuiltInRegistries.BLOCK.getOptional(id).<Component>map(block -> block.getName())
                        .orElseGet(() -> Component.literal(blockId));
        if ("minecraft:air".equals(blockId)) name = text("structure.air");
        var line = Component.literal(symbol + " = ").append(name);
        if (bracket >= 0 && encoded.endsWith("]")) {
            for (String field : encoded.substring(bracket + 1, encoded.length() - 1).split(",")) {
                String key = switch (field) {
                    case "facing=north" -> "north";
                    case "facing=south" -> "south";
                    case "facing=east" -> "east";
                    case "facing=west" -> "west";
                    case "lit=true" -> "lit";
                    default -> null;
                };
                line.append(" · ").append(key == null ? Component.literal(field) : text("structure." + key));
            }
        }
        return line;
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
        focusGraph = true;
    }

    private void cycleBranch(int direction) {
        branchIndex = Math.floorMod(branchIndex + direction, data.branches().size() + 1);
        graphScrollX = 0;
        graphScrollY = 0;
        selectFirstVisibleNode();
        focusGraph = true;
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
        if ((button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE || button == GLFW.GLFW_MOUSE_BUTTON_RIGHT)
                && lastGraphCanvas != null && contains(lastGraphCanvas.x(), lastGraphCanvas.y(),
                lastGraphCanvas.width(), lastGraphCanvas.height(), mouseX, mouseY)) {
            draggingGraph = true;
            return true;
        }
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
        if (height >= 260 && orderedEras.size() == 4) {
            int slot = (width - 24) / 4;
            for (int i = 0; i < 4; i++) {
                if (!contains(12 + i * slot, 28, slot - 3, 18, mouseX, mouseY)) continue;
                eraFilterIndex = eraFilterIndex == i ? -1 : i;
                branchIndex = branchScroll = graphScrollX = graphScrollY = 0;
                selectFirstVisibleNode();
        focusGraph = true;
                return true;
            }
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
        focusGraph = true;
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
            for (DetailJump jump : jumps) {
                if (contains(jump.x(), jump.y(), jump.width(), 17, mouseX, mouseY)) {
                    detailScroll = clamp(jump.offset(), 0, detailMaxScroll);
                    return true;
                }
            }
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
            draggingGraph = true;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (!draggingGraph) return super.mouseDragged(x, y, button, dx, dy);
        graphScrollX = clamp(graphScrollX - (int) Math.round(dx), 0, graphMaxX);
        graphScrollY = clamp(graphScrollY - (int) Math.round(dy), 0, graphMaxY);
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (draggingGraph) { draggingGraph = false; return true; }
        return super.mouseReleased(x, y, button);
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
            if (hasControlDown()) {
                double previous = graphZoom;
                graphZoom = Math.max(0.5, Math.min(1.5, graphZoom + (scrollY > 0 ? 0.1 : -0.1)));
                double ratio = graphZoom / previous;
                graphScrollX = (int) Math.round((graphScrollX + mouseX - lastGraphCanvas.x()) * ratio - (mouseX - lastGraphCanvas.x()));
                graphScrollY = (int) Math.round((graphScrollY + mouseY - lastGraphCanvas.y()) * ratio - (mouseY - lastGraphCanvas.y()));
            } else if (hasShiftDown()) {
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
        branchIndex = 0;
        focusGraph = true;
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
        focusGraph = true;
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
        if (searchBox != null && searchBox.isFocused() && keyCode != GLFW.GLFW_KEY_ESCAPE) {
            if (keyCode == GLFW.GLFW_KEY_ENTER) { searchBox.setFocused(false); focusGraph = true; return true; }
            if (searchBox.keyPressed(keyCode, scanCode, modifiers)) return true;
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (keyCode == GLFW.GLFW_KEY_HOME) { focusGraph = true; return true; }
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

    private record DetailJump(int x, int y, int width, int offset) { }

    private record LinkHitbox(int x, int y, int width, int height, String nodeId) {
    }

    private record DetailEntry(Component text, int color, String linkId, boolean heading,
                               boolean divider, int gapBefore, RecipeCard recipe,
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

        private static DetailEntry recipe(RecipeCard recipe) {
            return new DetailEntry(Component.empty(), TEXT, null, false, false, 0, recipe, null);
        }

        private static DetailEntry structure(TechnologyStructure structure) {
            return new DetailEntry(Component.empty(), MUTED, null, false, false, 0, null, structure);
        }
    }
}
