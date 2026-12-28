package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.standardization.StandardizationBlock;
import org.astratech.content.standardization.StandardizationBlockEntity;
import org.astratech.content.standardization.StandardizationContent;
import org.astratech.material.MaterialCanisterItem;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialItems;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MaterialCanisterGameTests {
    private static final long G = StandardMaterials.GRAM_MICROGRAMS;
    private static final long KG = StandardMaterials.KILOGRAM_MICROGRAMS;
    private static final InteractionHand MAIN = InteractionHand.MAIN_HAND;
    private static final InteractionHand OFF = InteractionHand.OFF_HAND;
    private static final BlockPos BENCH = new BlockPos(4, 2, 3);
    private static final int OUTPUT = StandardizationBlockEntity.INPUT_SLOTS;

    private MaterialCanisterGameTests() { }

    @GameTest(template = "empty")
    public static void bothHandsKeepExactLotsAcrossStorageAndTwoWithdrawals(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            ServerPlayer player = players.create();
            for (String id : List.of("iron", "gold", "silicon", "copper")) {
                MaterialLot lot = sampled(id);
                for (InteractionHand hand : InteractionHand.values()) {
                    InteractionHand other = hand == MAIN ? OFF : MAIN;
                    player.setItemInHand(hand, shell());
                    ItemStack legacy = StandardMaterials.gram(lot).copyWithCount(43);
                    MaterialStackData.remove(legacy, MaterialComponents.STANDARD_PARTICLE_COUNT);
                    player.setItemInHand(other, legacy);
                    use(h, player, hand, false);
                    h.assertTrue(player.getItemInHand(other).isEmpty(), "All 43 legacy grams enter the canister");
                    player.setItemInHand(other, StandardMaterials.kilogram(lot).copyWithCount(2));
                    use(h, player, hand, false);
                    ItemStack filled = player.getItemInHand(hand);
                    MaterialLedger expected = MaterialLedger.of(lot, 2 * KG + 43 * G);
                    h.assertTrue(player.getItemInHand(other).isEmpty() && MaterialCanisterItem.contents(filled).orElseThrow().equals(expected)
                                    && MaterialProfiles.require(filled).equals(MaterialProfiles.require(shell()).plus(expected.elementalComposition()))
                                    && MaterialProfiles.require(filled).totalMicrograms() == 99 * KG + 43 * G
                                    && MaterialProfiles.refiningLedger(filled).isEmpty(),
                            "Both hands preserve the sampled " + id + " lot and separate the 97 kg tare from its net mass");
                    player.setItemInHand(hand, roundTrip(h, filled));
                    use(h, player, hand, true);
                    h.assertTrue(ItemStack.matches(player.getItemInHand(other), StandardMaterials.kilogram(lot).copyWithCount(2))
                                    && MaterialCanisterItem.contents(player.getItemInHand(hand)).orElseThrow().equals(MaterialLedger.of(lot, 43 * G)),
                            "Withdraw whole kilograms before the exact gram tail");
                    reject(h, player, hand, true);
                    player.setItemInHand(other, ItemStack.EMPTY);
                    use(h, player, hand, true);
                    h.assertTrue(ItemStack.matches(player.getItemInHand(other), StandardMaterials.gram(lot).copyWithCount(43))
                                    && ItemStack.matches(player.getItemInHand(hand), shell()),
                            "The last withdrawal returns the unmodified, reusable shell");
                    player.setItemInHand(other, ItemStack.EMPTY);
                    reject(h, player, hand, true);
                }
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void partialFillStopsAtCapacityAndRefusesDifferentLotsAndModifiedUnits(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            ServerPlayer player = players.create();
            MaterialLot lot = sampled("copper");
            player.setItemInHand(MAIN, shell());
            player.setItemInHand(OFF, StandardMaterials.kilogram(lot).copyWithCount(62));
            use(h, player, MAIN, false);
            ItemStack named = StandardMaterials.gram(lot);
            TestStackData.setCustomName(named, Component.literal("reserved"));
            ItemStack wrongParticles = StandardMaterials.gram(lot);
            MaterialStackData.set(wrongParticles, MaterialComponents.STANDARD_PARTICLE_COUNT,
                    MaterialStackData.get(StandardMaterials.kilogram(lot), MaterialComponents.STANDARD_PARTICLE_COUNT));
            for (ItemStack invalid : List.of(named, wrongParticles, StandardMaterials.gram(lot.identity()),
                    StandardMaterials.gram(MaterialDefinitions.pureElement("iron")),
                    StandardMaterials.gram(MaterialDefinitions.pureElement("oxygen")), new ItemStack(Items.COPPER_INGOT))) {
                player.setItemInHand(OFF, invalid);
                reject(h, player, MAIN, false);
            }
            player.setItemInHand(OFF, StandardMaterials.kilogram(lot).copyWithCount(5));
            use(h, player, MAIN, false);
            h.assertTrue(ItemStack.matches(player.getOffhandItem(), StandardMaterials.kilogram(lot).copyWithCount(3))
                            && MaterialCanisterItem.contents(player.getMainHandItem()).orElseThrow().equals(MaterialLedger.of(lot, 64 * KG)),
                    "Only two of five units fit and exactly three stay in hand");
            reject(h, player, MAIN, false);
            player.setItemInHand(OFF, ItemStack.EMPTY);
            use(h, player, MAIN, true);
            h.assertTrue(ItemStack.matches(player.getMainHandItem(), shell())
                            && ItemStack.matches(player.getOffhandItem(), StandardMaterials.kilogram(lot).copyWithCount(64)),
                    "The full load comes back in a single legal stack");
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void malformedLoadsCannotBeUnpackedOrRefined(GameTestHelper h) {
        place(h);
        IItemHandler inventory = capability(h);
        MaterialLot lot = sampled("iron");
        MaterialLedger load = MaterialLedger.of(lot, KG);
        ItemStack wrongGross = packed(load);
        MaterialStackData.set(wrongGross, MaterialComponents.COMPOSITION, MaterialProfiles.require(shell()));
        ItemStack missing = packed(load);
        MaterialStackData.remove(missing, MaterialComponents.CONTAINED_MATERIAL);
        ItemStack extra = packed(load);
        TestStackData.setCustomName(extra, Component.literal("retained"));
        ItemStack foreign = StandardMaterials.gram(lot);
        MaterialStackData.set(foreign, MaterialComponents.CONTAINED_MATERIAL, load);
        h.assertTrue(!inventory.isItemValid(0, shell()) && StandardMaterials.lot(foreign).isEmpty()
                        && MaterialProfiles.refiningLedger(foreign).isEmpty() && !inventory.isItemValid(0, foreign),
                "Empty shells and foreign container components cannot masquerade as feed");
        try (var players = new GameTestPlayers(h)) {
            ServerPlayer player = players.create();
            for (ItemStack bad : List.of(wrongGross, missing, extra, packed(MaterialLedger.of(lot, 65 * KG)),
                    packed(MaterialLedger.of(MaterialLot.fixed(lot.identity()), G + 1)),
                    packed(load.plus(MaterialLedger.of(sampled("gold"), KG))), packed(MaterialLedger.of(sampled("oxygen"), KG)))) {
                player.setItemInHand(MAIN, bad.copy());
                reject(h, player, MAIN, true);
                h.assertTrue(MaterialProfiles.find(bad).isEmpty() && !inventory.isItemValid(0, bad)
                                && ItemStack.matches(bad, inventory.insertItem(0, bad.copy(), false)) && inventory.getStackInSlot(0).isEmpty(),
                        "Invalid loads remain intact in hand and cannot enter the machine");
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void rearShaftWaitsForShellSpaceAndSharesManualCooldown(GameTestHelper h) {
        StandardizationBlockEntity machine = place(h);
        IItemHandler inventory = capability(h);
        MaterialLedger payload = MaterialLedger.of(sampled("copper"), 2 * KG + 43 * G);
        ItemStack filled = packed(payload);
        // 2160 kg of gold occupies 34 of the 36 real output slots. The two material stacks fit, the shell does not.
        h.assertTrue(inventory.insertItem(0, new ItemStack(Items.GOLD_INGOT), false).isEmpty(), "Load gold");
        machine.applyExternalWorkBudget(1);
        h.assertTrue(inventory.insertItem(0, filled.copy(), false).isEmpty() && inventory.insertItem(1, filled.copy(), false).isEmpty(),
                "Two filled canisters occupy separate slots");
        h.runAfterDelay(4, () -> {
            h.setBlock(BENCH.west(2), NativePowerContent.HAND_DRIVE.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
            h.setBlock(BENCH.west(), NativePowerContent.NATIVE_SHAFT.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
            NativePowerBlockEntity drive = org.astratech.gametest.TestStackData.getBlockEntity(h, BENCH.west(2));
            try (var players = new GameTestPlayers(h)) {
                ServerPlayer player = nearby(h, players);
                h.assertTrue(drive.crank(player) && drive.storedWork() == 4, "Real hand drive supplies four work units");
                var registries = h.getLevel().registryAccess();
                var blocked = machine.saveWithFullMetadata();
                h.assertTrue(NativePowerNetwork.offer(drive, 4, true).accepted() == 0 && NativePowerNetwork.offer(drive, 4, false).accepted() == 0
                                && drive.storedWork() == 4 && blocked.equals(machine.saveWithFullMetadata()),
                        "No room for the shell means no payment, feed loss, cooldown or partial product");
                ItemStack gold = inventory.extractItem(OUTPUT, 64, false);
                h.assertTrue(gold.getCount() == 64, "Free exactly one stack");
                h.setBlock(BENCH, machine.getBlockState().setValue(StandardizationBlock.FACING, Direction.WEST));
                h.assertTrue(NativePowerNetwork.offer(drive, 4, false).status() == NativePowerNetwork.Status.WRONG_DIRECTION
                                && drive.storedWork() == 4, "A reversed bench cannot drain the drive");
                h.setBlock(BENCH, machine.getBlockState().setValue(StandardizationBlock.FACING, Direction.EAST));
                var before = machine.saveWithFullMetadata();
                h.assertTrue(machine.receiveWork(1, Direction.UP, false) == 0 && NativePowerNetwork.offer(drive, 4, true).accepted() == 1
                                && drive.storedWork() == 4 && before.equals(machine.saveWithFullMetadata()),
                        "Preview one whole operation on the rear face without mutating any persisted state");
                h.assertTrue(NativePowerNetwork.offer(drive, 4, false).accepted() == 1 && drive.storedWork() == 3
                                && inventory.getStackInSlot(0).isEmpty() && ItemStack.matches(filled, inventory.getStackInSlot(1)),
                        "An immediate retry pays for precisely one canister");
                MaterialLedger recovered = MaterialStackPacking.readCanonicalStack(gold);
                int shells = 0;
                for (int slot = OUTPUT; slot < inventory.getSlots(); slot++) {
                    ItemStack product = inventory.extractItem(slot, 64, false);
                    if (ItemStack.matches(product, shell())) shells++;
                    else recovered = recovered.plus(MaterialStackPacking.readCanonicalStack(product));
                }
                h.assertTrue(shells == 1 && recovered.equals(payload.plus(MaterialStackPacking.readCanonicalStack(new ItemStack(Items.GOLD_INGOT)))),
                        "Retain the complete previous output, both sampled copper units and exactly one shell");
                click(h, player);
                h.assertTrue(machine.status() == StandardizationBlockEntity.Status.RATE_LIMITED && NativePowerNetwork.offer(drive, 4, false).accepted() == 0
                                && drive.storedWork() == 3 && ItemStack.matches(filled, inventory.getStackInSlot(1)),
                        "Neither manual nor powered callbacks may repeat the operation this tick");
            }
            h.runAfterDelay(3, () -> h.assertTrue(drive.storedWork() == 3 && ItemStack.matches(filled, inventory.getStackInSlot(1)),
                    "The drive must wait all four ticks"));
            h.runAfterDelay(5, () -> {
                h.assertTrue(drive.storedWork() == 2 && inventory.getStackInSlot(1).isEmpty(),
                        "The live shaft resumes without a second manual action");
                h.succeed();
            });
        });
    }

    @GameTest(template = "empty")
    public static void playerInsertionUnpackingReloadAndDismantlingRecoverEveryItemOnce(GameTestHelper h) {
        StandardizationBlockEntity original = place(h);
        IItemHandler old = capability(h);
        MaterialLot lot = sampled("silicon");
        ItemStack filled = packed(MaterialLedger.of(lot, 5 * KG));
        try (var players = new GameTestPlayers(h)) {
            ServerPlayer player = nearby(h, players);
            player.setItemInHand(MAIN, filled.copy());
            click(h, player);
            h.assertTrue(player.getMainHandItem().isEmpty() && ItemStack.matches(filled, old.getStackInSlot(0)), "Right-click inserts a full canister");
            click(h, player);
            h.assertTrue(original.status() == StandardizationBlockEntity.Status.READY && old.getStackInSlot(0).isEmpty(),
                    "Empty main hand dispatches to the actual machine operation");
            h.assertTrue(old.insertItem(0, filled.copy(), false).isEmpty(), "Queue a second batch for reload");
            var registries = h.getLevel().registryAccess();
            var saved = original.saveWithFullMetadata();
            var restored = (StandardizationBlockEntity) BlockEntity.loadStatic(original.getBlockPos(), original.getBlockState(), saved);
            h.getLevel().removeBlockEntity(original.getBlockPos());
            h.getLevel().setBlockEntity(restored);
            IItemHandler live = capability(h);
            h.assertTrue(!old.isItemValid(0, filled) && old.extractItem(OUTPUT, 64, false).isEmpty()
                            && ItemStack.matches(filled, old.insertItem(0, filled.copy(), false)) && !original.operational()
                            && restored.receiveWork(4, Direction.WEST, false) == 0 && ItemStack.matches(filled, live.getStackInSlot(0)),
                    "Reload preserves cooldown and pending input while revoking old automation references");
            player.setShiftKeyDown(true);
            click(h, player);
            h.assertTrue(player.getInventory().countItem(shell().getItem()) == 1
                            && player.getInventory().contains(StandardMaterials.kilogram(lot))
                            && player.getInventory().countItem(StandardMaterials.kilogram(lot).getItem()) == 5,
                    "Sneak-use collects the first five kilograms and one empty shell");
            h.setBlock(BENCH, Blocks.AIR);
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(original.getBlockPos()).inflate(0.5));
            h.assertTrue(drops.size() == 1 && ItemStack.matches(drops.get(0).getItem(), filled)
                            && !live.isItemValid(0, filled) && ItemStack.matches(filled, live.insertItem(0, filled.copy(), false))
                            && restored.receiveWork(1, Direction.WEST, false) == 0,
                    "Dismantling drops the queued canister once and closes the retained handler");
        }
        h.succeed();
    }

    private static ItemStack shell() { return MaterialItems.MATERIAL_CANISTER.toStack(); }

    private static MaterialLot sampled(String id) {
        var identity = MaterialDefinitions.pureElement(id);
        return new MaterialLot(identity, MaterialLedger.of(MaterialLot.fixed(identity), G));
    }

    private static ItemStack packed(MaterialLedger load) {
        ItemStack result = shell();
        MaterialStackData.set(result, MaterialComponents.CONTAINED_MATERIAL, load);
        MaterialStackData.set(result, MaterialComponents.COMPOSITION, MaterialProfiles.require(shell()).plus(load.elementalComposition()));
        return result;
    }

    private static ItemStack roundTrip(GameTestHelper h, ItemStack stack) {
        var registries = h.getLevel().registryAccess();
        var ops = net.minecraft.resources.RegistryOps.create(NbtOps.INSTANCE, registries);
        ItemStack loaded = ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, stack).result().orElseThrow()).result().orElseThrow();
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeItem(loaded);
            ItemStack received = buffer.readItem();
            h.assertTrue(ItemStack.matches(stack, loaded) && ItemStack.matches(stack, received) && buffer.readableBytes() == 0,
                    "NBT and network serialization preserve both the gross composition and the exact load");
            return received;
        } finally {
            buffer.release();
        }
    }

    private static void use(GameTestHelper h, ServerPlayer player, InteractionHand hand, boolean sneaking) {
        player.setShiftKeyDown(sneaking);
        h.assertTrue(player.gameMode.useItem(player, h.getLevel(), player.getItemInHand(hand), hand).consumesAction(),
                "The server accepts the requested canister transfer in " + hand);
    }

    private static void reject(GameTestHelper h, ServerPlayer player, InteractionHand hand, boolean sneaking) {
        ItemStack main = player.getMainHandItem().copy();
        ItemStack off = player.getOffhandItem().copy();
        player.setShiftKeyDown(sneaking);
        h.assertTrue(player.gameMode.useItem(player, h.getLevel(), player.getItemInHand(hand), hand) == InteractionResult.FAIL
                        && ItemStack.matches(main, player.getMainHandItem()) && ItemStack.matches(off, player.getOffhandItem()),
                "Rejected transfer preserves both hand stacks and their components");
    }

    private static StandardizationBlockEntity place(GameTestHelper h) {
        h.setBlock(BENCH, StandardizationContent.STANDARDIZATION_MACHINE.get().defaultBlockState().setValue(StandardizationBlock.FACING, Direction.EAST));
        return org.astratech.gametest.TestStackData.getBlockEntity(h, BENCH);
    }

    private static IItemHandler capability(GameTestHelper h) {
        var inventory = org.astratech.gametest.TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, h.absolutePos(BENCH), Direction.UP);
        h.assertTrue(inventory != null, "The placed bench publishes its item handler");
        return inventory;
    }

    private static ServerPlayer nearby(GameTestHelper h, GameTestPlayers players) {
        ServerPlayer player = players.create();
        player.setPos(h.absolutePos(BENCH.south()).getCenter());
        return player;
    }

    private static void click(GameTestHelper h, ServerPlayer player) {
        BlockPos pos = h.absolutePos(BENCH);
        var hit = new BlockHitResult(pos.getCenter(), Direction.SOUTH, pos, false);
        h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), MAIN, hit).consumesAction(),
                "The placed block handles the player's right-click");
    }
}
