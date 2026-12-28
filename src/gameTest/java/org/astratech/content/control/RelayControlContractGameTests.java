package org.astratech.content.control;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Boundary tests for the signal logic consumed by the actual buffer interlock. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class RelayControlContractGameTests {
    private RelayControlContractGameTests() { }

    @GameTest(template = "empty")
    public static void relayUsesHysteresisAndDebounce(GameTestHelper helper) {
        RelayControlContract.Controller controller = new RelayControlContract.Controller(
                new RelayControlContract.Thresholds(80L, 40L, 2));
        var first = controller.accept(RelayControlContract.Measurement.valid(1L, 80L));
        helper.assertTrue(first.accepted() && !first.transitioned()
                        && controller.state() == RelayControlContract.State.OPEN,
                "The first high sample must only start debounce");
        var second = controller.accept(RelayControlContract.Measurement.valid(2L, 81L));
        helper.assertTrue(second.transitioned() && controller.state() == RelayControlContract.State.CLOSED,
                "Two consecutive high samples must close the relay");
        var band = controller.accept(RelayControlContract.Measurement.valid(3L, 60L));
        helper.assertTrue(!band.transitioned() && controller.state() == RelayControlContract.State.CLOSED,
                "The dead band must hold the closed state");
        var low1 = controller.accept(RelayControlContract.Measurement.valid(4L, 40L));
        helper.assertTrue(!low1.transitioned() && controller.state() == RelayControlContract.State.CLOSED,
                "The first low sample must only start opening debounce");
        var low2 = controller.accept(RelayControlContract.Measurement.valid(5L, 39L));
        helper.assertTrue(low2.transitioned() && controller.state() == RelayControlContract.State.OPEN,
                "Two consecutive low samples must open the relay");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void skippedTicksRestartPendingDebounce(GameTestHelper helper) {
        RelayControlContract.Controller controller = new RelayControlContract.Controller(
                new RelayControlContract.Thresholds(50L, 20L, 2));
        controller.accept(RelayControlContract.Measurement.valid(1L, 60L));
        var gap = controller.accept(RelayControlContract.Measurement.valid(3L, 60L));
        helper.assertTrue(!gap.transitioned() && controller.state() == RelayControlContract.State.OPEN,
                "A skipped game tick must restart, not complete, the pending transition");
        var next = controller.accept(RelayControlContract.Measurement.valid(4L, 60L));
        helper.assertTrue(next.transitioned() && controller.state() == RelayControlContract.State.CLOSED,
                "Two consecutive samples after the gap must satisfy debounce");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void staleAndInvalidSamplesCannotActuate(GameTestHelper helper) {
        RelayControlContract.Controller controller = new RelayControlContract.Controller(
                new RelayControlContract.Thresholds(10L, 5L, 1));
        helper.assertTrue(controller.accept(RelayControlContract.Measurement.valid(10L, 10L)).transitioned(),
                "Baseline high sample must close the relay");
        var invalid = controller.accept(RelayControlContract.Measurement.invalid(11L));
        helper.assertTrue(!invalid.accepted() && !invalid.transitioned()
                        && controller.state() == RelayControlContract.State.CLOSED,
                "Invalid samples must reset pending work without changing the latched state");
        var stale = controller.accept(RelayControlContract.Measurement.valid(11L, 0L));
        helper.assertTrue(!stale.accepted() && !stale.transitioned()
                        && controller.state() == RelayControlContract.State.CLOSED,
                "A repeated tick must not apply a stale low sample");
        helper.succeed();
    }
}
