package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.engineering.FormingTools;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.mineralprocessing.JawCrusherBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.tinbeneficiation.GravitySeparationBenchBlockEntity;
import org.astratech.content.tinbeneficiation.TinBeneficiationContent;
import org.astratech.content.tinbeneficiation.TinBeneficiationMaterials;
import org.astratech.content.tinbronze.MetallurgicalRetortBlockEntity;
import org.astratech.content.tinbronze.TinBronzeContent;
import org.astratech.content.tinbronze.TinBronzeProcess;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.ModContent;

/** One real ore drop is handed through the actual inventories all the way to a working bronze drive. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class TinBronzeChainGameTests {
    private static final TicketType<BlockPos> CHAIN_TICKET = TicketType.create("astratech_tin_bronze_chain", BlockPos::compareTo);

    private TinBronzeChainGameTests() { }

    @GameTest(template = "empty", batch = "tin_bronze_chain", timeoutTicks = 1150)
    public static void onePhysicalOreBatchBecomesBronzeShaftAndPowersAnActualPress(GameTestHelper helper) {
        BlockPos origin = helper.absolutePos(new BlockPos(3, 160, 3));
        var level = helper.getLevel();
        List<ChunkPos> tickets = new ArrayList<>();
        for (int x = (origin.getX() - 2) >> 4; x <= (origin.getX() + 31) >> 4; x++) {
            for (int z = origin.getZ() >> 4; z <= (origin.getZ() + 4) >> 4; z++) {
                ChunkPos chunk = new ChunkPos(x, z);
                level.getChunkSource().addRegionTicket(CHAIN_TICKET, chunk, 2, origin, true);
                tickets.add(chunk);
                level.getChunk(x, z);
            }
        }
        BlockPos mine = origin.above(8);
        level.setBlock(mine, TinBeneficiationContent.CASSITERITE_ORE.get().defaultBlockState(), 2);
        var drops = net.minecraft.world.level.block.Block.getDrops(level.getBlockState(mine), level, mine, null, null, new ItemStack(Items.IRON_PICKAXE));
        helper.assertTrue(drops.size() == 1 && drops.get(0).getCount() == 1, "The chain begins with exactly one physical mined ore drop");
        level.setBlock(mine, Blocks.AIR.defaultBlockState(), 2);
        BlockPos crusherPos = origin;
        Direction front = Direction.NORTH;
        for (int x = -2; x <= 2; x++) for (int z = 0; z <= 4; z++) {
            level.setBlock(crusherPos.offset(x, -1, z), Blocks.COBBLESTONE.defaultBlockState(), 2);
        }
        String[][] layers = {{"FFFFF", "F...F", "FJ.JF", "F.S.F", "FfCcF"},
                {"FFFFF", "FF.FF", "F.D.F", "F...F", "F...F"}, {".....", ".FhF.", ".....", ".....", "....."}};
        for (int up = 0; up < 3; up++) for (int row = 0; row < 5; row++) for (int col = 0; col < 5; col++) {
            var block = switch (layers[up][row].charAt(col)) {
                case 'F' -> MineralProcessingContent.CRUSHER_FRAME.get();
                case 'J' -> MineralProcessingContent.CRUSHER_JAW.get();
                case 'S' -> MineralProcessingContent.SIZING_SCREEN.get();
                case 'D' -> MineralProcessingContent.CRUSHER_DRIVE.get();
                case 'h' -> MineralProcessingContent.FEED_HOPPER.get();
                case 'f' -> MineralProcessingContent.FINE_CHUTE.get();
                case 'c' -> MineralProcessingContent.COARSE_CHUTE.get();
                case 'C' -> MineralProcessingContent.HAND_JAW_CRUSHER.get();
                default -> Blocks.AIR;
            };
            var state = block.defaultBlockState();
            if (block == MineralProcessingContent.CRUSHER_JAW.get()) state = state.setValue(
                    org.astratech.content.mineralprocessing.CrusherJawBlock.FACING,
                    col < 2 ? front.getClockWise() : front.getCounterClockWise());
            if (block == MineralProcessingContent.HAND_JAW_CRUSHER.get()) state = state.setValue(JawCrusherBlock.FACING, front);
            level.setBlock(crusherPos.offset(col - 2, up, 4 - row), state, 2);
        }
        var crusher = (JawCrusherBlockEntity) level.getBlockEntity(crusherPos);
        helper.assertTrue(crusher != null && crusher.structureInspection().formed(), "The production crusher fixture must form");
        Player operator = helper.makeMockPlayer();
        operator.setPos(crusherPos.getX() + 0.5, crusherPos.getY(), crusherPos.getZ() - 1.5);
        operator.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, FormingTools.FORMING_CRANK.toStack());
        crusher.insertFromPlayer(operator, drops.get(0));
        for (int crank = 0; crank < 25; crank++) crusher.stroke(operator);
        ItemStack crushed = crusher.automationInventory().extractItem(JawCrusherBlockEntity.OUTPUT_START, 1, false);
        helper.assertTrue(ItemStack.matches(crushed, TinBeneficiationMaterials.crushedPacket())
                        && crusher.automationInventory().getStackInSlot(0).isEmpty(), "The real crusher commits exactly the mined batch as crushed mixture");
        BlockPos benchPos = origin.east(8);
        level.setBlock(benchPos, TinBeneficiationContent.BENCH.get().defaultBlockState(), 2);
        var bench = (GravitySeparationBenchBlockEntity) level.getBlockEntity(benchPos);
        helper.assertTrue(bench.items().insertItem(0, crushed, false).isEmpty(), "Hand the physical crushed packet to the bench");
        operator.setPos(benchPos.getX() + 0.5, benchPos.getY(), benchPos.getZ() - 1.5);
        for (int stroke = 0; stroke < 16; stroke++) helper.runAfterDelay(1 + stroke * 4, () -> bench.stroke(operator));
        helper.runAfterDelay(65, () -> reduce(helper, origin, bench, operator, tickets));
    }

    private static void reduce(GameTestHelper helper, BlockPos origin, GravitySeparationBenchBlockEntity bench,
                               Player player, List<ChunkPos> tickets) {
        var level = helper.getLevel();
        ItemStack concentrate = bench.items().extractItem(1, 1, false);
        helper.assertTrue(ItemStack.matches(concentrate, TinBeneficiationMaterials.concentratePacket())
                        && ItemStack.matches(bench.items().getStackInSlot(2), TinBeneficiationMaterials.tailingsPacket()),
                "Sixteen actual strokes recover only the approved concentrate and retain all tailings");
        BlockPos pos = origin.east(14);
        for (int up = -1; up <= 1; up++) for (int depth = 0; depth <= 2; depth++) for (int right = -1; right <= 1; right++) {
            var block = up == 0 && depth == 0 && right == 0 ? TinBronzeContent.METALLURGICAL_RETORT.get()
                    : up == 0 && depth == 1 && right == 0 ? Blocks.AIR
                    : up == 1 && depth == 1 && right == 0 ? ChemistryContent.LIME_KILN_GAS_HOOD.get() : ModContent.KILN_BRICKS.get();
            level.setBlock(pos.offset(right, up, depth), block.defaultBlockState(), 2);
        }
        var retort = (MetallurgicalRetortBlockEntity) level.getBlockEntity(pos);
        helper.assertTrue(retort.inspection().formed() && retort.items().insertItem(0, concentrate, false).isEmpty()
                        && retort.items().insertItem(1, new ItemStack(Items.CHARCOAL), false).isEmpty(), "The real retort accepts this concentrate and one reviewed charcoal");
        charge(retort);
        helper.runAfterDelay(410, () -> {
            ItemStack tin = retort.items().extractItem(2, 1, false);
            helper.assertTrue(tin.is(TinBronzeContent.TIN_INGOT.get()) && retort.energyStorage().getEnergyStored() == 0,
                    "Actual 6400 FE reduction produces the physical industrial tin ingot");
            List<ItemStack> tails = new ArrayList<>();
            for (int slot = 3; slot < 8; slot++) {
                ItemStack tail = retort.items().extractItem(slot, 64, false);
                if (!tail.isEmpty()) tails.add(tail);
            }
            helper.assertTrue(tails.size() == 4, "Tin tail, captured CO, unreacted carbon and ash remain physical recoverable packets");
            helper.assertTrue(retort.items().insertItem(0, new ItemStack(Items.COPPER_INGOT), false).isEmpty()
                            && retort.items().insertItem(1, tin, false).isEmpty(), "Hand the produced tin ingot and canonical copper into the actual second charge");
            var alloy = TinBronzeProcess.prepare(retort.items().getStackInSlot(0), retort.items().getStackInSlot(1));
            helper.assertTrue(alloy != null && alloy.mode() == TinBronzeProcess.Mode.ALLOYING_CASTING
                            && alloy.products().get(0).is(TinBronzeContent.BRONZE_ROD_BLANK.get())
                            && alloy.products().get(0).getCount() == 4
                            && java.util.stream.IntStream.range(2, 8).allMatch(slot -> retort.items().getStackInSlot(slot).isEmpty()),
                    "The second physical charge resolves to four blanks plus the bronze heel, with every output empty before work; " + retortState(retort));
            charge(retort);
            helper.runAfterDelay(390, () -> helper.assertTrue(retort.progress() == 390
                            && retort.energyStorage().getEnergyStored() == 160,
                    "The second live charge must hold paid progress before atomic output; " + retortState(retort)));
            int[] castingTransfers = {0};
            helper.runAfterDelay(405, () -> {
                helper.assertTrue(++castingTransfers[0] == 1,
                        "The scheduled casting transfer must execute once; invocations=" + castingTransfers[0]);
                String before = retortState(retort);
                ItemStack blanks = retort.items().extractItem(2, 4, false);
                helper.assertTrue(blanks.is(TinBronzeContent.BRONZE_ROD_BLANK.get()) && blanks.getCount() == 4,
                        "Extract four cast blanks from their committed output slot; before=" + before
                                + "; extracted=" + blanks + "; after=" + retortState(retort));
                shape(helper, origin, retort, player, blanks, tickets);
            });
        });
    }

    private static void shape(GameTestHelper helper, BlockPos origin, MetallurgicalRetortBlockEntity retort,
                              Player player, ItemStack blanks, List<ChunkPos> tickets) {
        helper.assertTrue(blanks.is(TinBronzeContent.BRONZE_ROD_BLANK.get()) && blanks.getCount() == 4
                        && MaterialStackPacking.readCanonicalStack(retort.items().getStackInSlot(3)).totalMicrograms() == 112_000_000_000L,
                "The actual second thermal batch casts four real blanks and preserves its bronze heel; blank=" + blanks
                        + "; state=" + retort.result() + "; progress=" + retort.progress() + "; FE=" + retort.energyStorage().getEnergyStored()
                        + "; feed=" + retort.items().getStackInSlot(0) + "; reagent=" + retort.items().getStackInSlot(1)
                        + "; outputs=" + retortState(retort));
        BlockPos pressPos = origin.east(20);
        helper.getLevel().setBlock(pressPos, FormingContent.MANUAL_FORMING_PRESS.get().defaultBlockState(), 2);
        var press = (FormingBlockEntity) helper.getLevel().getBlockEntity(pressPos);
        helper.assertTrue(press.automationInventory().insertItem(0, blanks, false).isEmpty(), "All four physical cast blanks enter the actual press");
        player.setPos(pressPos.getX() + 0.5, pressPos.getY(), pressPos.getZ() - 1.5);
        player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, ItemStack.EMPTY);
        FormingMenu menu = (FormingMenu) press.createMenu(1, player.getInventory(), player);
        player.containerMenu = menu;
        for (int index = 0; index < menu.recipes().size(); index++) if (menu.recipes().get(index).id().equals(id("forming/bronze_rod"))) {
            helper.assertTrue(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + index), "Select the registered bronze forming route");
        }
        // This phase starts inside a scheduled task. Adding thirty more tasks can rehash
        // GameTestInfo's active task-map iterator and replay the casting transfer.
        var sequence = helper.startSequence();
        for (int stroke = 0; stroke < 30; stroke++) sequence.thenExecuteAfter(stroke == 0 ? 1 : 4, () -> {
            helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE), "A real manual forming action advances the physical bronze blank");
        });
        sequence.thenExecuteAfter(8, () -> drive(helper, origin, press, player, tickets));
    }

    private static void drive(GameTestHelper helper, BlockPos origin, FormingBlockEntity press, Player player,
                              List<ChunkPos> tickets) {
        ItemStack rods = press.automationInventory().extractItem(1, 3, false);
        helper.assertTrue(rods.getCount() == 3 && rods.is(TinBronzeContent.BRONZE_ROD.get()), "Thirty real actions form the three consumed bronze rods");
        CraftingInput grid = CraftingInput.of(3, 3, List.of(ItemStack.EMPTY, rods.copyWithCount(1), ItemStack.EMPTY,
                new ItemStack(Items.IRON_INGOT), rods.copyWithCount(1), new ItemStack(Items.IRON_INGOT), ItemStack.EMPTY, rods.copyWithCount(1), ItemStack.EMPTY));
        var recipe = helper.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, helper.getLevel()).orElseThrow();
        ItemStack shaft = recipe.assemble(grid, helper.getLevel().registryAccess());
        helper.assertTrue(shaft.is(NativePowerContent.BRONZE_NATIVE_SHAFT.asItem()) && MaterialProfiles.require(shaft).totalMicrograms() == 2_502_000_000_000L,
                "The actual crafting lookup makes one 2502 kg shaft from these formed rods and two iron ingots");
        // Complete the physical recipe consumption before the resulting body is installed.
        rods.shrink(3);
        BlockPos handPos = origin.east(26);
        helper.getLevel().setBlock(handPos, NativePowerContent.HAND_DRIVE.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST), 2);
        helper.getLevel().setBlock(handPos.east(), ((net.minecraft.world.item.BlockItem) shaft.getItem()).getBlock().defaultBlockState()
                .setValue(NativePowerBlock.FACING, Direction.EAST), 2);
        shaft.shrink(1);
        helper.getLevel().setBlock(handPos.east(2), NativePowerContent.MECHANICAL_GENERATOR.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST), 2);
        helper.getLevel().setBlock(handPos.east(3), FormingContent.MANUAL_FORMING_PRESS.get().defaultBlockState(), 2);
        var hand = (NativePowerBlockEntity) helper.getLevel().getBlockEntity(handPos);
        var consumer = (FormingBlockEntity) helper.getLevel().getBlockEntity(handPos.east(3));
        consumer.automationInventory().insertItem(0, new ItemStack(Items.COPPER_INGOT), false);
        player.setPos(handPos.getX() + 0.5, handPos.getY(), handPos.getZ() + 0.5);
        // Select via a separate nearby operator; the hand-drive player remains at the source.
        Player pressOperator = helper.makeMockPlayer();
        pressOperator.setPos(consumer.getBlockPos().getX() + 0.5, consumer.getBlockPos().getY(), consumer.getBlockPos().getZ() - 1.5);
        var menu = (FormingMenu) consumer.createMenu(2, pressOperator.getInventory(), pressOperator);
        pressOperator.containerMenu = menu;
        for (int i = 0; i < menu.recipes().size(); i++) if (menu.recipes().get(i).id().equals(id("forming/copper_plate"))) {
            helper.assertTrue(menu.clickMenuButton(pressOperator, FormingMenu.SELECT_RECIPE_BASE + i), "Select the downstream copper plate route");
        }
        for (int action = 0; action < 9; action++) helper.runAfterDelay(1 + action * 8, () -> helper.assertTrue(hand.crank(player), "Real hand work funds the generator through the newly crafted bronze shaft"));
        helper.runAfterDelay(100, () -> {
            helper.assertTrue(consumer.automationInventory().getStackInSlot(1).getCount() == 2
                            && consumer.automationInventory().getStackInSlot(0).isEmpty(), "The complete ore-to-bronze path ends with a real FE-driven copper plate batch");
            for (ChunkPos chunk : tickets) helper.getLevel().getChunkSource()
                    .removeRegionTicket(CHAIN_TICKET, chunk, 2, origin, true);
            tickets.clear();
            helper.succeed();
        });
    }

    private static void charge(MetallurgicalRetortBlockEntity retort) {
        int remaining = 6400;
        while (remaining > 0) remaining -= retort.energyStorage().receiveEnergy(remaining, false);
    }

    private static String retortState(MetallurgicalRetortBlockEntity retort) {
        List<String> slots = new ArrayList<>();
        for (int slot = 0; slot < MetallurgicalRetortBlockEntity.SLOTS; slot++) {
            slots.add(slot + "=" + retort.items().getStackInSlot(slot));
        }
        return "result=" + retort.result() + "; progress=" + retort.progress() + "; FE="
                + retort.energyStorage().getEnergyStored() + "; slots=" + slots;
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("astratech", path); }
}
