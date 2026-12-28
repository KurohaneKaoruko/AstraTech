package org.astratech.content.orbital;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.astratech.platform.forge.menu.ForgeMenuOpening;

/** A ground-station instrument. The client sends a button and never sends a position, stack or charge. */
public final class OrbitalMenu extends AbstractContainerMenu {
    public static final String UI = "dyson.astratech.panel.";
    public static final int FIT = 3, REMOVE = 6;
    private static final int FLEET = 0, FREE = 2, EQUATOR = 4, STAGE = 10, PLANE = 11, MODE = 12,
            MOUNTED = 13, AVAILABLE = 14, ENERGY = 15, RECEIVED = 16, SENT = 17, DRAW = 18, WORK = 19,
            REMOTE = 20, DAY = 23, NIGHT = 25, CAPACITY = 27, LOCAL = 29, REVISION = 30, COUNT = 31;
    private static final DysonSwarm.Plane[] PLANES = DysonSwarm.Plane.values();
    private static final DysonSwarm.Stage[] STAGES = DysonSwarm.Stage.values();
    private static final RectennaEntity.Guidance[] MODES = RectennaEntity.Guidance.values();
    private final SimpleContainerData data = new SimpleContainerData(COUNT);
    private final Inventory inventory;
    private final Level world;
    private final BlockPos position;
    private final RectennaEntity receiver;
    private final long lease;
    private int mirrorSlot = -1;
    private ItemStack sampledDish = ItemStack.EMPTY;
    private long observedRevision;

    public static void open(Player player, RectennaEntity receiver) {
        if (!receiver.panelAccess(player, receiver.panelGeneration())) return;
        var provider = new SimpleMenuProvider((id, bag, owner) -> new OrbitalMenu(id, bag, receiver),
                Component.translatable(UI + "title"));
        ForgeMenuOpening.open(player, provider, out -> out.writeBlockPos(receiver.getBlockPos()));
    }
    public OrbitalMenu(int id, Inventory inventory, FriendlyByteBuf buffer) {
        this(id, inventory, buffer.readBlockPos(), null);
    }
    OrbitalMenu(int id, Inventory inventory, RectennaEntity receiver) {
        this(id, inventory, receiver.getBlockPos(), receiver);
    }
    private OrbitalMenu(int id, Inventory inventory, BlockPos position, RectennaEntity receiver) {
        super(OrbitalContent.MENU.get(), id);
        this.inventory = inventory;
        this.world = inventory.player.level();
        this.position = position.immutable();
        this.receiver = receiver;
        this.lease = receiver == null ? -1 : receiver.panelGeneration();
        addDataSlots(data);
        sample();
    }
    @Override public boolean stillValid(Player player) {
        return player == inventory.player && player.level() == world && player.isAlive() && !player.isSpectator()
                && world.hasChunkAt(position) && world.getBlockState(position).is(OrbitalContent.RECTENNA.get())
                && player.distanceToSqr(position.getCenter()) <= 64
                && (world.isClientSide || receiver != null && receiver.panelAccess(player, lease));
    }
    // There are no inventory slots on this panel. Even synthetic inventory clicks cannot transfer items.
    @Override public void clicked(int slot, int button, ClickType type, Player player) { }
    @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
    @Override public void broadcastChanges() { sample(); super.broadcastChanges(); }
    @Override public void broadcastFullState() { sample(); super.broadcastFullState(); }
    private boolean isDish(int index) {
        if (index < 0 || index >= 36) return false;
        ItemStack item = inventory.getItem(index);
        return item.is(OrbitalContent.COLLECTOR_DISH.get()) && OrbitalFabrication.isDish(item);
    }
    private int firstDish() {
        for (int i = 0; i < 36; i++) if (isDish(i)) return i;
        return -1;
    }
    private void sample() {
        if (receiver == null || !(world instanceof ServerLevel level) || !stillValid(inventory.player)) return;
        var ledger = OrbitalLedger.get(level);
        var view = ledger.swarm();
        wide(FLEET, view.deployed());
        wide(FREE, view.free());
        for (var axis : PLANES) {
            wide(EQUATOR + 2 * axis.ordinal(), view.count(axis));
            data.set(REMOTE + axis.ordinal(), view.steps(axis) + 1);
        }
        data.set(STAGE, view.stage().ordinal());
        data.set(PLANE, receiver.plane().ordinal());
        data.set(MODE, receiver.guidanceStatus().ordinal());
        boolean mounted = receiver.instrumentFitted();
        mirrorSlot = mounted ? -1 : firstDish();
        if (mirrorSlot < 0) sampledDish = ItemStack.EMPTY;
        else if (!ItemStack.matches(sampledDish, inventory.getItem(mirrorSlot)))
            sampledDish = inventory.getItem(mirrorSlot).copy();
        data.set(MOUNTED, mounted ? 1 : 0);
        data.set(AVAILABLE, mirrorSlot >= 0 ? 1 : 0);
        data.set(ENERGY, receiver.storedEnergy());
        data.set(RECEIVED, receiver.panelReceived());
        data.set(SENT, receiver.panelSent());
        data.set(DRAW, receiver.panelDraw());
        data.set(WORK, receiver.guidanceSteps() + 1);
        wide(DAY, view.dayFE());
        wide(NIGHT, view.nightFE());
        wide(CAPACITY, ledger.capacity(level));
        data.set(LOCAL, receiver.panelStatus());
        observedRevision = receiver.panelRevision();
        data.set(REVISION, (int) (observedRevision & 7));
    }
    // Menu properties may cross an ordinary signed-short transport. Fleet size and power can exceed 32767.
    private void wide(int key, int value) { data.set(key, value & 65535); data.set(key + 1, value >>> 16); }
    private int wide(int key) { return (data.get(key) & 65535) | (data.get(key + 1) & 32767) << 16; }
    public int fleet() { return wide(FLEET); }
    public int free() { return wide(FREE); }
    public int count(int axis) { return wide(EQUATOR + 2 * axis); }
    public int sets() { return Math.min(count(0), Math.min(count(1), count(2))); }
    public int layers() { return sets() / 4; }
    public int pending(int axis) { return data.get(REMOTE + axis) - 1; }
    public int selected() { return data.get(PLANE); }
    public DysonSwarm.Stage stage() { return STAGES[data.get(STAGE)]; }
    public RectennaEntity.Guidance state() { return MODES[data.get(MODE)]; }
    public Component localStatus() { return RectennaEntity.panelDiagnosis(data.get(LOCAL)); }
    public boolean mounted() { return data.get(MOUNTED) != 0; }
    public boolean available() { return data.get(AVAILABLE) != 0; }
    public int energy() { return data.get(ENERGY); }
    public int received() { return data.get(RECEIVED); }
    public int sent() { return data.get(SENT); }
    public int guidanceDraw() { return data.get(DRAW); }
    public int steps() { return mounted() ? data.get(WORK) - 1 : pending(selected()); }
    public int paid() { return DysonSwarm.paid(Math.max(0, steps())); }
    public int day() { return wide(DAY); }
    public int night() { return wide(NIGHT); }
    public int capacity() { return wide(CAPACITY); }
    public int buttonId(int command) { return data.get(REVISION) * 10 + command; }
    public boolean canMount() { return !mounted() && available() && state() == RectennaEntity.Guidance.READY; }
    @Override public boolean clickMenuButton(Player player, int button) {
        if (receiver == null || player != inventory.player || player.containerMenu != this || !stillValid(player)
                || !player.mayBuild() || button < 0 || button >= 80 || button / 10 != data.get(REVISION)
                || observedRevision != receiver.panelRevision() || !getCarried().isEmpty()) return false;
        int command = button % 10;
        boolean result;
        if (command < PLANES.length) {
            if (receiver.instrumentFitted() || selected() == command) return false;
            result = receiver.selectPlane(player, PLANES[command]);
        } else if (command == FIT + selected()) {
            if (!canMount() || receiver.plane().ordinal() != selected() || !isDish(mirrorSlot)
                    || !ItemStack.matches(sampledDish, inventory.getItem(mirrorSlot)) || firstDish() != mirrorSlot
                    || receiver.guidanceStatus() != RectennaEntity.Guidance.READY) return false;
            result = receiver.installTrackingSlot(player, mirrorSlot);
        } else if (command == REMOVE + selected()) {
            if (!mounted() || receiver.plane().ordinal() != selected()) return false;
            result = receiver.removeTracking(player);
        } else return false;
        if (result) {
            player.inventoryMenu.broadcastChanges();
            broadcastChanges();
        }
        return result;
    }
}
