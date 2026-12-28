package org.astratech.gametest;

import com.mojang.logging.LogUtils;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.AstraTech;
import org.astratech.content.electrochemistry.GasBatchPackets;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.electrochemistry.WetGasBatchPackets;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.content.steel.SteelRetortBlock;
import org.astratech.content.steel.SteelRetortBlockEntity;
import org.astratech.content.stockroom.PacketBundleItem;
import org.astratech.content.stockroom.PacketBundleRecipe;
import org.astratech.content.stockroom.StockroomContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialDisplay;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialRecipeAudit;
import org.astratech.material.MaterialStackData;
import org.astratech.material.StandardMaterials;
import org.astratech.platform.forge.recipe.CraftingInput;
import org.astratech.registry.ModContent;

@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PacketBundleGameTests {
    private static final String BATCH = "packet_bundle";
    private static final ResourceLocation ID = ResourceLocation.parse("astratech:packet_bundle");
    private static final MaterialIdentity CARBON = MaterialDefinitions.pureElement("carbon");

    private PacketBundleGameTests() { }

    @GameTest(template = "empty", batch = BATCH)
    public static void handGridAndRapidClicksPreserveTheLastLoosePacket(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            var menu = player.inventoryMenu;
            var packet = water(37L);
            menu.getSlot(1).set(packet.copy());
            h.assertTrue(!menu.getSlot(0).hasItem(), "No result for one loose packet");
            menu.getSlot(4).set(packet.copy());
            var pair = take(h, player, 0);
            check(h, pair, packet, 2);
            menu.getSlot(2).set(pair);
            menu.getSlot(3).set(packet.copy());
            var triple = take(h, player, 0);
            check(h, triple, packet, 3);
            menu.getSlot(3).set(triple);
            menu.clicked(0, 0, ClickType.PICKUP, player);
            var first = menu.getCarried();
            check(h, first, packet, 1);
            var balance = menu.getSlot(3).getItem();
            check(h, balance, packet, 2);
            menu.clicked(0, 0, ClickType.PICKUP, player);
            menu.clicked(0, 1, ClickType.PICKUP, player);
            h.assertTrue(menu.getCarried() == first && menu.getSlot(3).getItem() == balance,
                    "A full cursor cannot consume another output");
            check(h, first, packet, 1);
            menu.setCarried(ItemStack.EMPTY);
            check(h, take(h, player, 0), packet, 1);
            h.assertTrue(!menu.getSlot(0).hasItem() && balance.isEmpty() && triple.isEmpty(),
                    "Consumed input objects cannot be reused to obtain a fourth packet");
            menu.clicked(0, 0, ClickType.PICKUP, player);
            h.assertTrue(menu.getCarried().isEmpty(), "Clicking the empty output cannot duplicate a packet");
            check(h, take(h, player, 3), packet, 1);
            clear(h, player, 4);
        }
        pass(h, "hand");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void realWorkbenchJoinsSixtyFourAndRefusesOneMore(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            var site = new BlockPos(3, 2, 3);
            h.setBlock(site, Blocks.CRAFTING_TABLE);
            var near = h.absolutePos(site.south()).getCenter();
            player.teleportTo(near.x, near.y, near.z);
            var menu = new CraftingMenu(1, player.getInventory(), ContainerLevelAccess.create(h.getLevel(), h.absolutePos(site)));
            player.containerMenu = menu;
            h.assertTrue(menu.stillValid(player), "Survival workbench must be in reach");
            var packet = ImpurityMaterials.create(lot(CARBON, 1L));
            var nines = new ArrayList<ItemStack>();
            for (int i = 0; i < 7; i++) {
                for (int slot = 1; slot <= 9; slot++) menu.getSlot(slot).set(packet.copy());
                var nine = take(h, player, 0);
                check(h, nine, packet, 9);
                nines.add(nine);
                clear(h, player, 9);
            }
            for (int i = 0; i < nines.size(); i++) menu.getSlot(1 + i).set(nines.get(i));
            menu.getSlot(9).set(packet.copy());
            var full = take(h, player, 0);
            check(h, full, packet, 64);
            menu.getSlot(9).set(full);
            menu.getSlot(1).set(packet.copy());
            menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
            h.assertTrue(!menu.getSlot(0).hasItem() && player.getInventory().isEmpty(), "The 65th packet cannot fit");
            check(h, menu.getSlot(9).getItem(), packet, 64);
            check(h, take(h, player, 1), packet, 1);
            for (int n : new int[]{36, 27}) {
                menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
                h.assertTrue(player.getInventory().countItem(packet.getItem()) == n, "Only free inventory slots are filled");
                for (int i = 0; i < 36; i++) if (!player.getInventory().getItem(i).isEmpty()) {
                    check(h, player.getInventory().removeItemNoUpdate(i), packet, 1);
                }
                check(h, menu.getSlot(9).getItem(), packet, n == 36 ? 28 : 1);
            }
            check(h, take(h, player, 9), packet, 1);
            clear(h, player, 9);
            player.closeContainer();
        }
        pass(h, "workbench");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void shiftClickRespectsFullStorageAndPartialSpace(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            var inv = player.getInventory();
            var menu = player.inventoryMenu;
            var packet = water(1_000_003L);
            for (int i = 0; i < 36; i++) inv.setItem(i, new ItemStack(Items.DIRT, 64));
            for (int i = 1; i <= 4; i++) menu.getSlot(i).set(packet.copy());
            menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
            for (int i = 1; i <= 4; i++) check(h, menu.getSlot(i).getItem(), packet, 1);
            check(h, menu.getSlot(0).getItem(), packet, 4);
            var full = take(h, player, 0);
            menu.getSlot(2).set(full);
            menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
            check(h, menu.getSlot(2).getItem(), packet, 4);
            h.assertTrue(inv.countItem(Items.DIRT) == 36 * 64 && inv.countItem(packet.getItem()) == 0,
                    "No fallback drop or overwrite on a full shift-click");
            inv.removeItemNoUpdate(8);
            inv.removeItemNoUpdate(29);
            menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
            check(h, menu.getSlot(2).getItem(), packet, 2);
            h.assertTrue(inv.countItem(Items.DIRT) == 34 * 64 && inv.countItem(packet.getItem()) == 2,
                    "Stop on the first failed transfer");
            check(h, inv.removeItemNoUpdate(8), packet, 1);
            check(h, inv.removeItemNoUpdate(29), packet, 1);
            check(h, take(h, player, 0), packet, 1);
            check(h, take(h, player, 2), packet, 1);
            h.assertTrue(h.getLevel().getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(1.5),
                    entity -> entity.getItem().is(packet.getItem()) || entity.getItem().is(StockroomContent.PACKET_BUNDLE.get())).isEmpty(),
                    "Nothing escaped storage");
            inv.clearContent();
            clear(h, player, 4);
        }
        pass(h, "full");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void rejectUnrelatedItemsSealsLegacyAndDifferentLots(GameTestHelper h) {
        var packet = water(37);
        var dry = GasBatchPackets.createFromMass(GasBatchPackets.Species.HYDROGEN,
                GasBatchPackets.Species.HYDROGEN.microgramsPerMole(), GasBatchPackets.ELECTROLYSIS);
        var wet = WetGasBatchPackets.create(GasBatchPackets.Species.HYDROGEN,
                lot(GasBatchPackets.Species.HYDROGEN.identity(), 2_000L),
                lot(MaterialCatalog.WATER, WetGasBatchPackets.WATER_PER_GAS_DOSE));
        var warm = ThermalWaterPackets.createWarmWater(lot(MaterialCatalog.WATER, ThermalWaterPackets.COOLANT_MICROGRAMS));
        var renamed = packet.copy().setHoverName(Component.literal("mine"));
        var legacy = TestStackData.transmuteCopy(packet, ModContent.IMPURITY.get());
        for (var stack : List.of(new ItemStack(Items.WATER_BUCKET), new ItemStack(Items.IRON_INGOT),
                new ItemStack(Items.IRON_ORE), new ItemStack(SteelContent.HEMATITE_ORE_ITEM.get()),
                new ItemStack(Items.RAW_COPPER), StandardMaterials.gram(CARBON), StandardMaterials.kilogram(CARBON),
                ImpurityMaterials.emptyPacket(), legacy, packet.copyWithCount(2), renamed,
                MaterialDisplay.processExamples().get(0), warm, dry, wet, new ItemStack(packet.getItem()),
                new ItemStack(StockroomContent.PACKET_BUNDLE.get()))) {
            reject(h, stack, stack.copy());
            reject(h, packet, stack);
        }
        reject(h, packet);
        reject(h, packet, water(38L));
        reject(h, packet, ImpurityMaterials.create(lot(CARBON, 37)));
        // Equal element vector, equal mass, equal carrier. Only the actual source lot key differs.
        var fixed = ImpurityMaterials.create(lot(CARBON, 41L));
        var other = ImpurityMaterials.create(MaterialLedger.of(new MaterialLot(CARBON, lot(CARBON, 41L)), 41L));
        h.assertTrue(fixed.is(other.getItem()) && MaterialProfiles.require(fixed).equals(MaterialProfiles.require(other))
                && !ImpurityMaterials.requireContents(fixed).equals(ImpurityMaterials.requireContents(other)), "Lot fixture");
        reject(h, fixed, other);
        reject(h, bundle(h, fixed), other);
        reject(h, bundle(h, fixed), bundle(h, other));
        var huge = ImpurityMaterials.create(lot(CARBON, Long.MAX_VALUE / 2L + 1L));
        reject(h, huge, huge.copy());
        var preserved = recipe(h).assemble(grid(2, other, other.copy()), h.getLevel().registryAccess());
        check(h, preserved, other, 2);
        check(h, recipe(h).assemble(grid(2, preserved), h.getLevel().registryAccess()), other, 1);
        pass(h, "contracts");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void rejectNestedMetadataTamperingAndForeignCarriers(GameTestHelper h) {
        var packet = water(37L);
        var valid = bundle(h, packet);
        var carrier = new ItemStack(Items.STICK);
        carrier.setTag(valid.getTag().copy());
        reject(h, carrier);
        var marked = packet.copy();
        MaterialStackData.setCustomData(marked, new CompoundTag());
        reject(h, marked, marked.copy());
        var hidden = packet.copy();
        hidden.getTag().getList(MaterialComponents.IMPURITY_CONTENTS.name(), Tag.TAG_COMPOUND).getCompound(0)
                .putString("producer", "reserved");
        h.assertTrue(!saved(hidden).equals(saved(packet)), "Changed a nested ledger field");
        reject(h, hidden, hidden.copy());
        var changes = List.<Consumer<CompoundTag>>of(
                tag -> tag.putLong("Units", 2L), tag -> tag.putInt("Units", 0), tag -> tag.putInt("Units", 1),
                tag -> tag.putInt("Units", 3), tag -> tag.putInt("Units", 65), tag -> tag.putInt("Units", -1),
                tag -> tag.putLong("TotalMicrograms", 73L), tag -> tag.putInt("TotalMicrograms", 74),
                tag -> tag.remove("Packet"), tag -> tag.put("Packet", saved(valid)), tag -> tag.put("Packet", saved(hidden)),
                tag -> tag.put("Packet", saved(new ItemStack(Items.IRON_INGOT))),
                tag -> tag.getCompound("Packet").putByte("Count", (byte) 2),
                tag -> tag.getCompound("Packet").putInt("Count", 1),
                tag -> tag.getCompound("Packet").putString("id", "astratech:batch_carbon"),
                tag -> tag.getCompound("Packet").putString("id", "missing:invalid"),
                tag -> tag.getCompound("Packet").putString("id", "astratech:impurity"),
                tag -> tag.getCompound("Packet").put("ForgeCaps", new CompoundTag()),
                tag -> tag.getCompound("Packet").getCompound("tag").putInt("RepairCost", 1),
                tag -> tag.put("astratech:custom_data", new CompoundTag()),
                tag -> tag.put("display", new CompoundTag()), tag -> tag.put("astratech:composition", new CompoundTag()));
        for (var change : changes) {
            var broken = valid.copy();
            change.accept(broken.getTag());
            h.assertTrue(PacketBundleItem.contents(broken).isEmpty() && MaterialProfiles.find(broken).isEmpty()
                    && MaterialProfiles.lot(broken).isEmpty(), "Damaged bundle has no usable mass or refining ledger");
            reject(h, broken);
            reject(h, valid, broken);
        }
        reject(h, valid.copyWithCount(2));
        reject(h, valid.copyWithCount(2), packet);
        check(h, valid, packet, 2);
        pass(h, "malformed");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void recipeNetworkSaveReloadAndChangedGridAreIndependent(GameTestHelper h) {
        var packet = ImpurityMaterials.create(lot(CARBON, 11L).plus(lot(MaterialCatalog.WATER, 37L)));
        var recipe = recipe(h);
        var registry = h.getLevel().registryAccess();
        MaterialRecipeAudit.auditRecipe(recipe, registry);
        var packed = bundle(h, packet);
        var loaded = ItemStack.of(saved(packed));
        check(h, loaded, packet, 2);
        var data = new FriendlyByteBuf(Unpooled.buffer());
        try {
            StockroomContent.RECIPE.get().toNetwork(data, recipe);
            data.writeItem(loaded);
            var fromNetwork = StockroomContent.RECIPE.get().fromNetwork(ID, data);
            var received = data.readItem();
            check(h, received, packet, 2);
            h.assertTrue(data.readableBytes() == 0 && fromNetwork != null && fromNetwork.isSpecial()
                    && fromNetwork.getResultItem(registry).isEmpty() && fromNetwork.getId().equals(ID), "Dynamic recipe sync");
            var input = grid(3, ItemStack.EMPTY, received);
            check(h, fromNetwork.assemble(input, registry), packet, 1);
            check(h, fromNetwork.getRemainingItems(input).get(1), packet, 1);
            var before = saved(received);
            fromNetwork.assemble(input, registry).getOrCreateTag().putInt("unrelated", 1);
            fromNetwork.getRemainingItems(input).get(1).setCount(0);
            var contents = PacketBundleItem.contents(received).orElseThrow();
            contents.packet().getOrCreateTag().putInt("unrelated", 1);
            h.assertTrue(before.equals(saved(received)) && saved(contents.packet()).equals(saved(packet)),
                    "A mutated preview or extracted copy cannot alter the source");
            input.setItem(1, ItemStack.EMPTY);
            h.assertTrue(!fromNetwork.matches(input, h.getLevel()) && fromNetwork.assemble(input, registry).isEmpty()
                    && fromNetwork.getRemainingItems(input).stream().allMatch(ItemStack::isEmpty), "No cached output after removal");
            input.setItem(1, packet.copy());
            input.setItem(4, packet.copy());
            h.assertTrue(fromNetwork.matches(input, h.getLevel()), "Fresh craft after replacement");
            input.setItem(1, water(37L));
            h.assertTrue(!fromNetwork.matches(input, h.getLevel()) && fromNetwork.assemble(input, registry).isEmpty()
                    && fromNetwork.getRemainingItems(input).stream().allMatch(ItemStack::isEmpty), "Stale result invalidated");
        } finally { data.release(); }
        h.assertTrue(!recipe.canCraftInDimensions(1, 1) && !recipe.canCraftInDimensions(2, 3)
                && !recipe.canCraftInDimensions(4, 4) && !recipe.matches(grid(1, packed), h.getLevel()), "Only real crafting grids");
        h.assertTrue(MaterialProfiles.isDynamicMaterialContainer(loaded) && !MaterialProfiles.isRefiningAllowed(loaded)
                && MaterialProfiles.lot(loaded).isEmpty() && MaterialProfiles.refiningLedger(loaded).isEmpty()
                && MaterialProfiles.require(loaded).equals(MaterialProfiles.require(packet).times(2))
                && ImpurityMaterials.contents(loaded).isEmpty() && !loaded.getCapability(ForgeCapabilities.ITEM_HANDLER).isPresent(),
                "Storage can be weighed, without a feed or inventory capability");
        try {
            MaterialStackPacking.readCanonicalStack(loaded);
            h.fail("A closed bundle cannot be consumed as a canonical machine feed");
        } catch (IllegalArgumentException expected) {
            check(h, loaded, packet, 2);
        }
        pass(h, "network");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anvilAndGrindstoneCannotReuseAnEarlierOutput(GameTestHelper h) {
        var packet = water(37L);
        var packed = bundle(h, packet);
        h.assertTrue(!packed.isEnchantable() && !packed.isBookEnchantable(new ItemStack(Items.ENCHANTED_BOOK))
                && !packed.canApplyAtEnchantingTable(Enchantments.UNBREAKING), "No routes to a tagged but unusable bundle");
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            var anvil = new AnvilMenu(3, player.getInventory());
            player.containerMenu = anvil;
            anvil.getSlot(0).set(new ItemStack(Items.STICK));
            anvil.setItemName("test");
            h.assertTrue(anvil.getSlot(2).hasItem() && anvil.getCost() > 0, "Vanilla rename still works");
            anvil.getSlot(1).set(packed);
            h.assertTrue(!anvil.getSlot(2).hasItem() && anvil.getCost() == 0, "Right input clears stale output");
            packed = take(h, player, 1);
            check(h, packed, packet, 2);
            h.assertTrue(anvil.getSlot(2).hasItem(), "Removing the right input restores the vanilla preview");
            anvil.getSlot(0).set(packed);
            anvil.setItemName("renamed");
            anvil.clicked(2, 0, ClickType.PICKUP, player);
            h.assertTrue(!anvil.getSlot(2).hasItem() && anvil.getCost() == 0 && anvil.getCarried().isEmpty(),
                    "The bundle cannot be renamed, nor traded for the previous result");
            packed = take(h, player, 0);
            check(h, packed, packet, 2);
            player.closeContainer();
            var grinder = new GrindstoneMenu(4, player.getInventory());
            player.containerMenu = grinder;
            var tool = new ItemStack(Items.IRON_PICKAXE);
            tool.enchant(Enchantments.UNBREAKING, 1);
            grinder.getSlot(0).set(tool);
            h.assertTrue(grinder.getSlot(2).hasItem() && !grinder.getSlot(1).mayPlace(packed), "Vanilla grindstone filter");
            grinder.getSlot(1).set(packed);
            h.assertTrue(!grinder.getSlot(2).hasItem(), "Forced placement also clears stale grindstone output");
            grinder.getSlot(0).set(packed.copy());
            h.assertTrue(!grinder.getSlot(2).hasItem(), "No double bundle result");
            check(h, take(h, player, 0), packet, 2);
            check(h, take(h, player, 1), packet, 2);
            player.closeContainer();
        }
        pass(h, "anvil");
    }

    /** Called after four real ore reductions and four carburizing heats, before the payable ninth heat. */
    static List<ItemStack> roundTripSteel(GameTestHelper h, SteelRetortBlockEntity retort, List<ItemStack> offcuts) {
        var port = retort.getCapability(ForgeCapabilities.ITEM_HANDLER, retort.getBlockState().getValue(SteelRetortBlock.FACING))
                .orElseThrow(IllegalStateException::new);
        var restored = new ArrayList<ItemStack>();
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            var menu = player.inventoryMenu;
            var snapshot = offcuts.get(0).copy();
            h.assertTrue(offcuts.size() == 4 && ImpurityMaterials.requireContents(snapshot)
                    .equals(MaterialLedger.of(SteelMaterials.steelLot(), 254_032_258_000L)), "Four real offcuts required");
            for (int i = 1; i <= 4; i++) menu.getSlot(i).set(offcuts.remove(0));
            var packed = take(h, player, 0);
            check(h, packed, snapshot, 4);
            clear(h, player, 4);
            var machine = retort.saveWithFullMetadata().getCompound("SteelState");
            var before = saved(packed);
            for (int slot = 0; slot < 2; slot++) {
                h.assertTrue(!port.isItemValid(slot, packed) && before.equals(saved(port.insertItem(slot, packed, true)))
                        && before.equals(saved(port.insertItem(slot, packed, false))) && before.equals(saved(packed))
                        && machine.equals(retort.saveWithFullMetadata().getCompound("SteelState")), "Reject a closed bundle intact");
            }
            menu.getSlot(4).set(packed);
            for (int slot : new int[]{0, 0, 0, 4}) {
                var actual = take(h, player, slot);
                check(h, actual, snapshot, 1);
                restored.add(actual);
            }
            clear(h, player, 4);
        }
        LogUtils.getLogger().info("STOCKROOM_STEEL restored=4 total_ug=1016129032000 ports=2");
        return restored;
    }

    private static PacketBundleRecipe recipe(GameTestHelper h) {
        return (PacketBundleRecipe) h.getLevel().getRecipeManager().byKey(ID).orElseThrow();
    }

    private static MaterialLedger lot(MaterialIdentity id, long micrograms) {
        return MaterialLedger.of(MaterialDefinitions.lot(id, micrograms), micrograms);
    }

    private static ItemStack water(long ug) { return ImpurityMaterials.create(lot(MaterialCatalog.WATER, ug)); }

    private static CompoundTag saved(ItemStack stack) { return stack.save(new CompoundTag()); }

    private static CraftingInput grid(int width, ItemStack... items) {
        var cells = new ArrayList<>(Collections.nCopies(width * width, ItemStack.EMPTY));
        for (int i = 0; i < items.length; i++) cells.set(i, items[i]);
        return CraftingInput.of(width, width, cells);
    }

    private static ItemStack bundle(GameTestHelper h, ItemStack packet) {
        var input = grid(2, packet.copy(), packet.copy());
        var found = h.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, h.getLevel()).orElseThrow();
        h.assertTrue(found == recipe(h) && found.getRemainingItems(input).stream().allMatch(ItemStack::isEmpty),
                "Unique dynamic packet recipe without extra products");
        var result = found.assemble(input, h.getLevel().registryAccess());
        check(h, result, packet, 2);
        return result;
    }

    private static void reject(GameTestHelper h, ItemStack... stacks) {
        var recipe = recipe(h);
        var input = grid(2, stacks);
        var before = input.getItems().stream().map(PacketBundleGameTests::saved).toList();
        h.assertTrue(!recipe.matches(input, h.getLevel()) && recipe.assemble(input, h.getLevel().registryAccess()).isEmpty()
                        && recipe.getRemainingItems(input).stream().allMatch(ItemStack::isEmpty)
                        && before.equals(input.getItems().stream().map(PacketBundleGameTests::saved).toList()),
                "Invalid inputs must stay intact and produce nothing: " + before);
    }

    private static void check(GameTestHelper h, ItemStack stack, ItemStack packet, int n) {
        h.assertTrue(stack.getCount() == 1 && stack.getMaxStackSize() == 1, "Exactly one legal item per occupied cell");
        if (n == 1) {
            h.assertTrue(ItemStack.matches(stack, packet) && saved(stack).equals(saved(packet)), "Return the exact original packet");
        } else {
            var actual = PacketBundleItem.contents(stack).orElseThrow();
            h.assertTrue(actual.units() == n && actual.total().equals(ImpurityMaterials.requireContents(packet).times(n))
                            && saved(actual.packet()).equals(saved(packet)) && !stack.hasCraftingRemainingItem(),
                    "Expected " + n + " original packets");
        }
    }

    private static ItemStack take(GameTestHelper h, ServerPlayer player, int slot) {
        var menu = player.containerMenu;
        h.assertTrue(menu.getCarried().isEmpty() && menu.getSlot(slot).hasItem(), "Ready to take slot " + slot);
        menu.clicked(slot, 0, ClickType.PICKUP, player);
        var result = menu.getCarried();
        menu.setCarried(ItemStack.EMPTY);
        h.assertTrue(!result.isEmpty(), "Actual pickup from slot " + slot);
        return result;
    }

    private static void clear(GameTestHelper h, ServerPlayer player, int cells) {
        var menu = player.containerMenu;
        h.assertTrue(player.getInventory().isEmpty() && menu.getCarried().isEmpty(), "No pending or extra outputs");
        for (int i = 0; i <= cells; i++) h.assertTrue(!menu.getSlot(i).hasItem(), "No output or remainder in cell " + i);
    }

    private static void pass(GameTestHelper h, String name) {
        LogUtils.getLogger().info("STOCKROOM_TEST_PASS case={}", name);
        h.succeed();
    }
}
