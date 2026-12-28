package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.waterpower.WaterPowerContent;
import org.astratech.content.waterpower.WaterWheelBlock;
import org.astratech.content.waterpower.WaterWheelBlockEntity;
import org.astratech.content.waterpower.WaterWheelFlow;
import org.astratech.material.MassShapedRecipe;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Production BEs, loaded recipes, scheduled vanilla water ticks and actual FE consumers. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class WaterWheelGameTests {
    private static final BlockPos HUB = new BlockPos(5, 4, 6);

    private WaterWheelGameTests() { }

    @GameTest(template = "empty")
    public static void loadedAssemblyPreservesEveryIntegerMicrogramWithoutRefiningIdentity(GameTestHelper helper) {
        var recipe = helper.getLevel().getRecipeManager().byKey(id("water_wheel")).orElseThrow();
        helper.assertTrue(recipe instanceof MassShapedRecipe, "The survival assembly uses the loaded mass_shaped serializer");
        List<ItemStack> stacks = new ArrayList<>();
        MaterialComposition inputMass = MaterialComposition.ZERO;
        for (char part : "PPPISIPPP".toCharArray()) {
            ItemStack stack = switch (part) {
                case 'P' -> new ItemStack(Items.OAK_PLANKS);
                case 'I' -> new ItemStack(Items.IRON_INGOT);
                default -> new ItemStack(NativePowerContent.NATIVE_SHAFT.get());
            };
            stacks.add(stack);
            inputMass = inputMass.plus(MaterialProfiles.require(stack));
        }
        CraftingInput input = CraftingInput.of(3, 3, stacks);
        MassShapedRecipe shaped = (MassShapedRecipe) recipe;
        helper.assertTrue(shaped.matches(input, helper.getLevel()), "Six oak planks, two iron ingots and the existing shaft match");
        ItemStack result = shaped.assemble(input, helper.getLevel().registryAccess());
        helper.assertTrue(result.is(WaterPowerContent.WATER_WHEEL.get().asItem()) && result.getCount() == 1
                        && MaterialProfiles.require(result).equals(inputMass) && MaterialProfiles.refiningLot(result).isEmpty(),
                "All 5298 kg and the oak proxy's exact H/O remainders remain structural accounting only");
        stacks.set(0, new ItemStack(Items.BAMBOO_PLANKS));
        helper.assertTrue(!shaped.matches(CraftingInput.of(3, 3, stacks), helper.getLevel()),
                "An uncalibrated wood route is not admitted by a broad plank tag");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void allHorizontalOrientationsFeedTheSameRealShaftAndGenerator(GameTestHelper helper) {
        int index = 0;
        for (Direction axis : Direction.Plane.HORIZONTAL) {
            BlockPos hub = HUB.offset(index++, 0, 0);
            WaterWheelBlockEntity wheel = hydraulicFixture(helper, hub, axis);
            nativeMachine(helper, hub.relative(axis), NativePowerContent.NATIVE_SHAFT.get(), axis);
            NativePowerBlockEntity generator = nativeMachine(helper, hub.relative(axis, 2), NativePowerContent.MECHANICAL_GENERATOR.get(), axis);
            NativePowerBlockEntity buffer = nativeMachine(helper, hub.relative(axis, 3), NativePowerContent.POWER_BUFFER.get(), axis);
            helper.assertTrue(wheel.flowStatus() == WaterWheelFlow.Status.READY,
                    "The same local head/flow transform works for " + axis);
            helper.assertTrue(NativePowerNetwork.offer(wheel, 1000, false).accepted() == 1,
                    "One natural-head opportunity supplies exactly one real mechanical unit for " + axis);
            nativeTick(helper, generator);
            helper.assertTrue(buffer.storedEnergy() == 12 && generator.storedWork() == 0,
                    "The existing generator alone converts that actual work into twelve FE for " + axis);
        }
        helper.assertTrue(!WaterWheelBlock.FACING.getPossibleValues().contains(Direction.UP)
                        && !WaterWheelBlock.FACING.getPossibleValues().contains(Direction.DOWN),
                "The registered wheel block cannot acquire a vertical axis");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void previewsRepeatedOffersAndSameTickReloadShareOneEmission(GameTestHelper helper) {
        WaterWheelBlockEntity wheel = hydraulicFixture(helper, HUB, Direction.EAST);
        NativePowerBlockEntity shaft = nativeMachine(helper, HUB.east(), NativePowerContent.NATIVE_SHAFT.get(), Direction.EAST);
        NativePowerBlockEntity generator = nativeMachine(helper, HUB.east(2), NativePowerContent.MECHANICAL_GENERATOR.get(), Direction.EAST);
        NativePowerBlockEntity buffer = nativeMachine(helper, HUB.east(3), NativePowerContent.POWER_BUFFER.get(), Direction.EAST);
        List<BlockEntity> machines = List.of(wheel, shaft, generator, buffer);
        List<CompoundTag> before = machines.stream().map(machine -> save(helper, machine)).toList();
        List<BlockState> states = machines.stream().map(BlockEntity::getBlockState).toList();
        for (int attempt = 0; attempt < 8; attempt++) {
            helper.assertTrue(NativePowerNetwork.offer(wheel, 100, true).accepted() == 1,
                    "Preview sees one currently funded opportunity without reserving it");
        }
        for (int index = 0; index < machines.size(); index++) {
            helper.assertTrue(before.get(index).equals(save(helper, machines.get(index)))
                            && states.get(index).equals(machines.get(index).getBlockState()),
                    "Preview changes neither saved fields nor visible motion on machine " + index);
        }
        helper.assertTrue(NativePowerNetwork.offer(wheel, 100, false).accepted() == 1 && generator.storedWork() == 1,
                "The real receiver gains exactly one work unit when the source commits");
        WaterWheelBlockEntity restored = reload(helper, wheel, save(helper, wheel));
        for (int attempt = 0; attempt < 8; attempt++) {
            tick(helper, restored);
            helper.assertTrue(NativePowerNetwork.offer(restored, 100, false).accepted() == 0
                            && NativePowerNetwork.offer(wheel, 100, false).accepted() == 0,
                    "Repeated ticker/offer calls, a same-tick reload and the stale source cannot repeat the payment");
        }
        nativeTick(helper, generator);
        helper.assertTrue(buffer.storedEnergy() == 12 && generator.storedWork() == 0,
                "Only twelve FE reach the actual downstream buffer after all retries");
        helper.assertTrue(org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, restored.getBlockPos(), null) == null,
                "The wheel exposes no electrical bypass around the mechanical generator");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 280)
    public static void stableVanillaWaterPowersAnActualCopperPlateBatch(GameTestHelper helper) {
        WaterWheelBlockEntity wheel = hydraulicFixture(helper, HUB, Direction.EAST);
        // Let scheduled vanilla water ticks settle the channel before connecting any load.
        helper.runAfterDelay(45, () -> {
            helper.assertTrue(wheel.flowStatus() == WaterWheelFlow.Status.READY,
                    "The supplied open-water channel remains valid after real vanilla fluid ticks");
            helper.assertTrue(wheel.getBlockState().getValue(WaterWheelBlock.ROTATION) == 0,
                    "A live waterfall with no load accumulates no work and produces no paid motion");
            nativeMachine(helper, HUB.east(), NativePowerContent.NATIVE_SHAFT.get(), Direction.EAST);
            NativePowerBlockEntity generator = nativeMachine(helper, HUB.east(2), NativePowerContent.MECHANICAL_GENERATOR.get(), Direction.EAST);
            FormingBlockEntity press = press(helper, HUB.east(3));
            long setupTick = helper.getLevel().getGameTime();
            long[] lastObserved = {Long.MIN_VALUE};
            long[] firstSampleTick = {Long.MIN_VALUE};
            long[] firstObserved = {Long.MIN_VALUE};
            long[] lastSampleTick = {Long.MIN_VALUE};
            long[] maxSampleGap = {0};
            int[] emissions = {0};
            int[] samples = {0};
            Runnable observe = () -> {
                long now = helper.getLevel().getGameTime();
                if (firstSampleTick[0] == Long.MIN_VALUE) firstSampleTick[0] = now;
                if (lastSampleTick[0] != Long.MIN_VALUE) maxSampleGap[0] = Math.max(maxSampleGap[0], now - lastSampleTick[0]);
                lastSampleTick[0] = now;
                samples[0]++;
                long latest = save(helper, wheel).getCompound("WaterWheel").getLong("LastOutputTick");
                if (latest != Long.MIN_VALUE && latest != lastObserved[0]) {
                    emissions[0]++;
                    if (firstObserved[0] == Long.MIN_VALUE) firstObserved[0] = latest;
                    lastObserved[0] = latest;
                }
            };
            // Keep repeated sampling in one sequence event instead of populating GameTestInfo's callback map.
            helper.startSequence()
                    .thenWaitUntil(() -> helper.assertTrue(helper.getLevel().getGameTime() > setupTick,
                            "Begin sampling on the logical tick after connecting the real load"))
                    .thenExecuteFor(190, observe)
                    .thenExecute(() -> {
                        // thenExecuteFor spans 190 ticks inclusively; take the final adjacent sample here.
                        observe.run();
                        ItemStack product = press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT);
                        int pressFE = press.energyStorage().getEnergyStored();
                        int generatorFE = generator.storedEnergy();
                        int generatorWork = generator.storedWork();
                        int recoverable = 400 + pressFE + generatorFE
                                + generatorWork * NativePowerBlockEntity.GENERATOR_FE_PER_WORK;
                        int emittedFE = emissions[0] * NativePowerBlockEntity.GENERATOR_FE_PER_WORK;
                        String ledger = "samples=" + samples[0] + ", maxSampleGap=" + maxSampleGap[0]
                                + ", firstSampleTick=" + firstSampleTick[0] + ", lastSampleTick=" + lastSampleTick[0] + ", emissions=" + emissions[0]
                                + ", firstOutputTick=" + firstObserved[0] + ", lastOutputTick=" + lastObserved[0]
                                + ", paidFE=400, pressFE=" + pressFE + ", generatorFE=" + generatorFE
                                + ", generatorWork=" + generatorWork + ", recoverableFE=" + recoverable + ", emittedFE=" + emittedFE;
                        helper.assertTrue(samples[0] == 191 && maxSampleGap[0] == 1,
                                "Every scheduled observation runs at an adjacent logical tick: " + ledger);
                        helper.assertTrue(press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT).isEmpty()
                                        && product.is(BuiltInRegistries.ITEM.get(id("copper_plate"))) && product.getCount() == 2
                                        && !product.hasTag() && press.progress() == 0,
                                "Natural head through the actual shaft/generator completes one real 400-FE copper-plate batch: " + ledger);
                        helper.assertTrue(recoverable == emittedFE,
                                "Every observed accepted wheel emission appears exactly once as paid process work or remaining FE/work: " + ledger);
                        helper.assertTrue(emissions[0] >= 34 && emissions[0] <= 49 && wheel.flowStatus() == WaterWheelFlow.Status.READY,
                                "A slow, stable water route stays within one work per four ticks without offline or stalled credit: " + ledger);
                    }).thenSucceed();
        });
    }

    /** A source/channel fixture; production code observes real water states, never a mirrored flow model. */
    public static WaterWheelBlockEntity hydraulicFixture(GameTestHelper helper, BlockPos hub, Direction axis) {
        Direction upstream = axis.getCounterClockWise();
        for (int a = -1; a <= 3; a++) {
            for (int u = -2; u <= 5; u++) {
                for (int y = -3; y <= 3; y++) helper.setBlock(local(hub, axis, upstream, a, u, y), Blocks.AIR);
            }
        }
        for (int u = -2; u <= 5; u++) {
            for (int a = -1; a <= 1; a++) helper.setBlock(local(hub, axis, upstream, a, u, -2), Blocks.STONE);
        }
        for (int u = 1; u <= 2; u++) {
            for (int y = -1; y <= 2; y++) {
                helper.setBlock(local(hub, axis, upstream, -1, u, y), Blocks.STONE);
                helper.setBlock(local(hub, axis, upstream, 1, u, y), Blocks.STONE);
            }
        }
        helper.setBlock(local(hub, axis, upstream, 0, 0, 2), Blocks.STONE);
        helper.setBlock(local(hub, axis, upstream, 0, 3, 2), Blocks.STONE);
        helper.setBlock(local(hub, axis, upstream, 0, 2, 1), Blocks.STONE);
        helper.setBlock(local(hub, axis, upstream, 0, 2, 0), Blocks.STONE);
        helper.setBlock(hub, WaterPowerContent.WATER_WHEEL.get().defaultBlockState().setValue(WaterWheelBlock.FACING, axis));
        helper.setBlock(local(hub, axis, upstream, 0, 2, 2), Blocks.WATER);
        helper.setBlock(local(hub, axis, upstream, 0, 1, 2), water(1));
        for (int y = -1; y <= 1; y++) helper.setBlock(local(hub, axis, upstream, 0, 1, y), water(8));
        for (int u = 2; u <= 5; u++) helper.setBlock(local(hub, axis, upstream, 0, u, -1), water(u - 1));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, hub);
    }

    private static BlockPos local(BlockPos hub, Direction axis, Direction upstream, int a, int u, int y) {
        return hub.relative(axis, a).relative(upstream, u).offset(0, y, 0);
    }
    private static BlockState water(int level) { return Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, level); }
    private static NativePowerBlockEntity nativeMachine(GameTestHelper helper, BlockPos pos, Block block, Direction axis) {
        helper.setBlock(pos, block.defaultBlockState().setValue(NativePowerBlock.FACING, axis));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }
    private static FormingBlockEntity press(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, FormingContent.MANUAL_FORMING_PRESS.get());
        FormingBlockEntity press = org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
        helper.assertTrue(press.automationInventory().insertItem(FormingBlockEntity.INPUT,
                        new ItemStack(Items.COPPER_INGOT), false).isEmpty(), "The actual press receives one calibrated copper ingot");
        Player player = helper.makeMockPlayer();
        player.setPos(press.getBlockPos().getX() + 0.5, press.getBlockPos().getY() + 1, press.getBlockPos().getZ() + 0.5);
        FormingMenu menu = (FormingMenu) press.createMenu(1, player.getInventory(), player);
        player.containerMenu = menu;
        for (int index = 0; index < menu.recipes().size(); index++) {
            if (menu.recipes().get(index).id().equals(id("forming/copper_plate"))) {
                helper.assertTrue(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + index), "The existing server menu selects the real plate recipe");
                return press;
            }
        }
        throw new IllegalStateException("Missing loaded copper-plate recipe");
    }
    private static CompoundTag save(GameTestHelper helper, BlockEntity machine) {
        return machine.saveWithFullMetadata();
    }
    private static WaterWheelBlockEntity reload(GameTestHelper helper, WaterWheelBlockEntity original, CompoundTag saved) {
        BlockEntity loaded = BlockEntity.loadStatic(original.getBlockPos(), original.getBlockState(), saved);
        helper.assertTrue(loaded instanceof WaterWheelBlockEntity, "The real registered water-wheel BE deserializes");
        helper.getLevel().removeBlockEntity(original.getBlockPos());
        helper.getLevel().setBlockEntity(loaded);
        return (WaterWheelBlockEntity) loaded;
    }
    private static void tick(GameTestHelper helper, WaterWheelBlockEntity wheel) {
        WaterWheelBlockEntity.serverTick(helper.getLevel(), wheel.getBlockPos(), wheel.getBlockState(), wheel);
    }
    private static void nativeTick(GameTestHelper helper, NativePowerBlockEntity machine) {
        NativePowerBlockEntity.serverTick(helper.getLevel(), machine.getBlockPos(), machine.getBlockState(), machine);
    }
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("astratech", path); }
}
