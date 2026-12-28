package org.astratech.gametest;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.engineering.FormingTools;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.integration.create.CreatePowerInterop;

/**
 * Conversion-policy contracts and an independent native-work regression.
 *
 * <p>The policy tests do not instantiate a Create network or emulate its API. Their marker is
 * deliberately CONTRACT_ONLY and is not evidence of Create runtime interoperability.</p>
 */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class PowerInteropGameTests {
    private static final BlockPos PRESS_POS = new BlockPos(3, 1, 3);
    private static final ResourceLocation COPPER_PLATE_RECIPE =
            ResourceLocation.fromNamespaceAndPath("astratech", "forming/copper_plate");

    private PowerInteropGameTests() {
    }

    @GameTest(template = "empty")
    public static void powerToStressPlanHonorsBothPerTickBudgets(GameTestHelper helper) {
        if (!requireCreateForContract(helper, "power_to_stress_limits")) {
            return;
        }

        var config = CreatePowerInterop.Config.powerToStress(2.0, 6, 9.0);
        var transfer = CreatePowerInterop.plan(config, 20, 100.0);
        helper.assertTrue(transfer.direction() == CreatePowerInterop.Direction.POWER_TO_CREATE_STRESS
                        && transfer.energy() == 4 && transfer.stress() == 8.0,
                "The stress ceiling must reduce the FE debit to a whole-energy amount within both limits");
        helper.assertTrue(transfer.energy() <= config.maxEnergyPerTick()
                        && transfer.stress() <= config.maxStressPerTick()
                        && transfer.stress() == transfer.energy() * config.stressPerEnergy(),
                "Power-to-stress planning must preserve its configured ratio without exceeding budgets");

        var energyLimited = CreatePowerInterop.plan(
                CreatePowerInterop.Config.powerToStress(2.0, 3, 100.0), 20, 100.0);
        helper.assertTrue(energyLimited.energy() == 3 && energyLimited.stress() == 6.0,
                "The FE input limit must cap the corresponding stress offer");
        logContractOnlyPass("power_to_stress_limits");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void stressToPowerPlanHonorsStressEnergyAndRoundingBudgets(GameTestHelper helper) {
        if (!requireCreateForContract(helper, "stress_to_power_limits")) {
            return;
        }

        var config = CreatePowerInterop.Config.stressToPower(2.0, 10, 15.0);
        var transfer = CreatePowerInterop.plan(config, 10, 100.0);
        helper.assertTrue(transfer.direction() == CreatePowerInterop.Direction.CREATE_STRESS_TO_POWER
                        && transfer.energy() == 7 && transfer.stress() == 14.0,
                "The stress budget must produce only whole FE and round the consumed work down");
        helper.assertTrue(transfer.energy() <= config.maxEnergyPerTick()
                        && transfer.stress() <= config.maxStressPerTick()
                        && transfer.stress() == transfer.energy() * config.stressPerEnergy(),
                "Stress-to-power planning must respect both configured per-tick limits");

        var energyLimited = CreatePowerInterop.plan(
                CreatePowerInterop.Config.stressToPower(2.0, 3, 100.0), 20, 20.0);
        helper.assertTrue(energyLimited.energy() == 3 && energyLimited.stress() == 6.0,
                "The energy output limit must cap work sampled from the kinetic side");
        logContractOnlyPass("stress_to_power_limits");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void emptyBudgetsPauseAndIdenticalPlansRemainRetryable(GameTestHelper helper) {
        if (!requireCreateForContract(helper, "empty_budget_retry_policy")) {
            return;
        }

        var powerToStress = CreatePowerInterop.Config.powerToStress(2.0, 8, 16.0);
        var noPower = CreatePowerInterop.plan(powerToStress, 0, 100.0);
        helper.assertTrue(noPower.isEmpty() && noPower.energy() == 0 && noPower.stress() == 0.0,
                "No available FE must plan no power-to-stress transfer");
        var resumedPower = CreatePowerInterop.plan(powerToStress, 4, 100.0);
        var retriedPower = CreatePowerInterop.plan(powerToStress, 4, 100.0);
        helper.assertTrue(resumedPower.energy() == 4 && resumedPower.stress() == 8.0
                        && resumedPower.equals(retriedPower),
                "Repeating the same caller-supplied budget must return the same plan without hidden planner state");

        var stressToPower = CreatePowerInterop.Config.stressToPower(2.0, 8, 16.0);
        var fullOutput = CreatePowerInterop.plan(stressToPower, 0, 16.0);
        helper.assertTrue(fullOutput.isEmpty(),
                "Zero available output capacity must plan no stress-to-power transfer");
        var noWork = CreatePowerInterop.plan(stressToPower, 8, 0.0);
        helper.assertTrue(noWork.isEmpty(),
                "Zero available kinetic work must plan no stress-to-power transfer");
        var resumedPowerOutput = CreatePowerInterop.plan(stressToPower, 4, 16.0);
        var retriedPowerOutput = CreatePowerInterop.plan(stressToPower, 4, 16.0);
        helper.assertTrue(resumedPowerOutput.energy() == 4 && resumedPowerOutput.stress() == 8.0
                        && resumedPowerOutput.equals(retriedPowerOutput),
                "The same caller-supplied output budget must be retryable with a deterministic plan");

        logContractOnlyPass("empty_budget_retry_policy");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 64)
    public static void nativeManualFormingStillCompletesWithoutAnyPowerAdapter(GameTestHelper helper) {
        helper.setBlock(PRESS_POS.below(), Blocks.STONE);
        helper.setBlock(PRESS_POS, FormingContent.MANUAL_FORMING_PRESS.get());
        FormingBlockEntity press = org.astratech.gametest.TestStackData.getBlockEntity(helper, PRESS_POS);
        helper.assertTrue(press != null, "The native manual press must still create its registered block entity");
        helper.assertTrue(press.automationInventory().insertItem(
                        FormingBlockEntity.INPUT, new ItemStack(Items.COPPER_INGOT), false).isEmpty(),
                "The native manual recipe must accept its ordinary copper input");

        Player player = helper.makeMockPlayer();
        BlockPos absolutePress = press.getBlockPos();
        player.setPos(absolutePress.getX() + 0.5, absolutePress.getY() + 1, absolutePress.getZ() + 0.5);
        FormingMenu menu = (FormingMenu) press.createMenu(1, player.getInventory(), player);
        player.containerMenu = menu;
        var recipes = menu.recipes();
        int recipeIndex = -1;
        for (int index = 0; index < recipes.size(); index++) {
            if (recipes.get(index).id().equals(COPPER_PLATE_RECIPE)) {
                recipeIndex = index;
                break;
            }
        }
        helper.assertTrue(recipeIndex >= 0
                        && menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + recipeIndex),
                "The real loaded copper-plate recipe must remain selectable on the native press");
        player.setItemSlot(EquipmentSlot.OFFHAND, FormingTools.FORMING_CRANK.toStack());

        helper.runAfterDelay(10, () -> helper.assertTrue(press.progress() == 0,
                "A native press must not self-drive merely because world ticks pass"));
        for (int stroke = 0; stroke < 10; stroke++) {
            int delay = 12 + stroke * FormingBlockEntity.STROKE_INTERVAL;
            helper.runAfterDelay(delay, () -> helper.assertTrue(
                    menu.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                    "An explicit native manual/crank stroke must be accepted"));
        }
        helper.runAfterDelay(54, () -> {
            ItemStack input = press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT);
            ItemStack output = press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT);
            helper.assertTrue(input.isEmpty() && output.is(
                            BuiltInRegistries.ITEM.get(ResourceLocation.parse("astratech:copper_plate")))
                            && output.getCount() == 2 && press.progress() == 0,
                    "The existing native hand-cranked route must consume one ingot and commit two plates once");
            LogUtils.getLogger().info(
                    "ASTRATECH_POWER_INTEROP_NATIVE_REGRESSION_PASS: manual_forming_without_power - "
                            + "native press waited without work and completed only after explicit crank strokes; "
                            + "this is not a Create integration result");
            helper.succeed();
        });
    }

    private static boolean requireCreateForContract(GameTestHelper helper, String test) {
        if (CreatePowerInterop.isCreateLoaded()) {
            return true;
        }
        LogUtils.getLogger().info(
                "ASTRATECH_POWER_INTEROP_SKIP: {} - Create is absent; optional conversion contract not evaluated",
                test);
        // Optional GameTests terminate via succeed(); the explicit SKIP marker is the result, not a PASS.
        helper.succeed();
        return false;
    }

    private static void logContractOnlyPass(String test) {
        // This can validate the standalone planning contract only. No Create API/network is exercised here.
        LogUtils.getLogger().info(
                "ASTRATECH_POWER_INTEROP_CONTRACT_ONLY_PASS: {} - planner policy assertions only; "
                        + "no Create network, energy capability, or live conversion was exercised",
                test);
    }
}
