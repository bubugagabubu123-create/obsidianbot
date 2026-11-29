package pl.obsidianbot;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.NetherPortalBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;

public final class BotController {

    public enum State {
        IDLE, TO_PORTAL, WAIT_NETHER, LEAVE_PORTAL, MINE, COLLECT,
        HOME_CMD, HOME_GUI, HOME_WAIT, TO_CHEST, OPEN_CHEST, DEPOSIT
    }

    private static final BotController INSTANCE = new BotController();

    public static BotController get() {
        return INSTANCE;
    }

    public String homeCommand = "home";
    public BlockPos chestPos = null;

    public State state = State.IDLE;
    public String status = "Zatrzymany";
    public int cycles = 0;
    public int deposited = 0;

    private final Random rnd = new Random();
    private int timer = 0;
    private BlockPos portalTarget = null;
    private Vec3d stepOutTarget = null;
    private final Set<BlockPos> mineQueue = new LinkedHashSet<>();
    private final Map<BlockPos, Integer> attempts = new HashMap<>();
    private final Set<Integer> ignoredItems = new HashSet<>();
    private BlockPos currentMine = null;
    private int currentItemId = -1;
    private int mineTimer = 0;
    private Vec3d homeStartPos = null;
    private World homeStartWorld = null;
    private Vec3d lastPos = null;
    private int stuck = 0;
    private int unstickTicks = 0;
    private int unstickDir = 1;
    private double bestDist = Double.MAX_VALUE;
    private int progressTimer = 0;
    private boolean gaveUp = false;
    private int homeFails = 0;
    private int chestTries = 0;
    private BlockPos chestTarget = null;
    private int lastDepositSlot = -1;
    private int sameSlotClicks = 0;
    private int clickCooldown = 0;

    private BotController() {
    }

    public boolean isRunning() {
        return state != State.IDLE;
    }

    public void start() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) {
            return;
        }
        cycles = 0;
        deposited = 0;
        portalTarget = null;
        chestTarget = null;
        currentMine = null;
        mineQueue.clear();
        attempts.clear();
        ignoredItems.clear();
        homeFails = 0;
        chestTries = 0;
        gaveUp = false;
        mc.options.pauseOnLostFocus = false;
        if (mc.world.getRegistryKey() == World.NETHER) {
            go(State.WAIT_NETHER, "Start w netherze");
        } else {
            go(State.TO_PORTAL, "Ide do portalu");
        }
        chat("Start.");
    }

    public void stop(String reason) {
        MinecraftClient mc = MinecraftClient.getInstance();
        releaseKeys();
        if (mc.interactionManager != null) {
            mc.interactionManager.cancelBlockBreaking();
        }
        boolean was = isRunning();
        state = State.IDLE;
        status = "Zatrzymany: " + reason;
        if (was) {
            chat("Stop: " + reason);
        }
    }

    public void tick(MinecraftClient mc) {
        if (state == State.IDLE) {
            return;
        }
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        if (p == null || w == null || mc.interactionManager == null) {
            releaseKeys();
            return;
        }

        mc.options.pauseOnLostFocus = false;
        if (mc.currentScreen instanceof GameMenuScreen && !mc.isWindowFocused()) {
            mc.setScreen(null);
        }

        if (p.getHealth() < 6.0f) {
            stop("niskie HP");
            return;
        }
        timer++;

        switch (state) {
            case TO_PORTAL -> tickToPortal(p, w);
            case WAIT_NETHER -> tickWaitNether(p, w);
            case LEAVE_PORTAL -> tickLeavePortal(p);
            case MINE -> tickMine(mc, p, w);
            case COLLECT -> tickCollect(p, w);
            case HOME_CMD -> tickHomeCmd(p);
            case HOME_GUI -> tickHomeGui(mc, p);
            case HOME_WAIT -> tickHomeWait(mc, p, w);
            case TO_CHEST -> tickToChest(p, w);
            case OPEN_CHEST -> tickOpenChest(mc, p);
            case DEPOSIT -> tickDeposit(mc, p);
            default -> {
            }
        }
    }

    private void tickToPortal(ClientPlayerEntity p, ClientWorld w) {
        if (w.getRegistryKey() == World.NETHER) {
            go(State.WAIT_NETHER, "W netherze, czekam na chunki");
            return;
        }
        if (portalTarget == null || !w.getBlockState(portalTarget).isOf(Blocks.NETHER_PORTAL)) {
            releaseKeys();
            if (timer % 40 != 1) {
                return;
            }
            portalTarget = findNearest(w, p.getPos(), 48, 16, s -> s.isOf(Blocks.NETHER_PORTAL));
            if (portalTarget == null) {
                status = "Nie widze portalu w poblizu - szukam dalej...";
                return;
            }
            resetProgress();
        }
        status = "Ide do portalu";
        walkTo(p, Vec3d.ofBottomCenter(portalTarget), 0.3);
        if (gaveUp || timer > 2400) {
            gaveUp = false;
            portalTarget = null;
            timer = 0;
        }
    }

    private void tickWaitNether(ClientPlayerEntity p, ClientWorld w) {
        releaseKeys();
        if (timer < 40) {
            return;
        }
        mineQueue.clear();
        attempts.clear();
        BlockPos nearestPortal = findNearest(w, p.getPos(), 8, 4, s -> s.isOf(Blocks.NETHER_PORTAL));
        if (nearestPortal == null) {
            if (timer > 140) {
                chat("Nie widze portalu w netherze - wracam /home.");
                go(State.HOME_CMD, "Brak portalu, /home");
            }
            return;
        }

        List<BlockPos> portals = new ArrayList<>();
        for (BlockPos pos : BlockPos.iterate(nearestPortal.add(-8, -6, -8), nearestPortal.add(8, 6, 8))) {
            if (w.getBlockState(pos).isOf(Blocks.NETHER_PORTAL)) {
                portals.add(pos.toImmutable());
            }
        }
        double sx = 0;
        double sz = 0;
        int minY = Integer.MAX_VALUE;
        for (BlockPos pos : portals) {
            sx += pos.getX();
            sz += pos.getZ();
            minY = Math.min(minY, pos.getY());
            for (Direction d : Direction.values()) {
                BlockPos n = pos.offset(d);
                if (w.getBlockState(n).isOf(Blocks.OBSIDIAN)) {
                    mineQueue.add(n.toImmutable());
                }
            }
        }

        double cx = sx / portals.size() + 0.5;
        double cz = sz / portals.size() + 0.5;
        Direction.Axis axis = w.getBlockState(nearestPortal).get(NetherPortalBlock.AXIS);
        Direction normal = axis == Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
        stepOutTarget = null;
        for (int off : new int[]{2, -2, 3, -3}) {
            BlockPos feet = BlockPos.ofFloored(cx + normal.getOffsetX() * off, minY, cz + normal.getOffsetZ() * off);
            if (isFree(w, feet) && isFree(w, feet.up()) && !isFree(w, feet.down())) {
                stepOutTarget = Vec3d.ofBottomCenter(feet);
                break;
            }
        }
        if (mineQueue.isEmpty()) {
            go(State.HOME_CMD, "Brak obsydianu w ramie, /home");
            return;
        }
        chat("Wykryto " + mineQueue.size() + " blokow ramy portalu.");
        resetProgress();
        go(State.LEAVE_PORTAL, "Schodze z portalu");
    }

    private void tickLeavePortal(ClientPlayerEntity p) {
        if (stepOutTarget == null) {
            go(State.MINE, "Kopie rame portalu");
            return;
        }
        boolean arrived = walkTo(p, stepOutTarget, 0.4);
        if (arrived || gaveUp || timer > 200) {
            gaveUp = false;
            releaseKeys();
            go(State.MINE, "Kopie rame portalu");
        }
    }

    private void tickMine(MinecraftClient mc, ClientPlayerEntity p, ClientWorld w) {
        mineQueue.removeIf(pos -> !w.getBlockState(pos).isOf(Blocks.OBSIDIAN));
        if (mineQueue.isEmpty()) {
            mc.interactionManager.cancelBlockBreaking();
            releaseKeys();
            go(State.COLLECT, "Zbieram obsydian");
            return;
        }
        Vec3d eye = p.getEyePos();
        BlockPos target = null;
        double best = Double.MAX_VALUE;
        for (BlockPos pos : mineQueue) {
            double score = Vec3d.ofCenter(pos).squaredDistanceTo(eye) + attempts.getOrDefault(pos, 0) * 100.0;
            if (score < best) {
                best = score;
                target = pos;
            }
        }
        if (!target.equals(currentMine)) {
            currentMine = target;
            mineTimer = 0;
            resetProgress();
        }
        mineTimer++;
        if (mineTimer > 2400) {
            deferTarget(mc, target);
            return;
        }
        Vec3d c = Vec3d.ofCenter(target);
        double d = eye.distanceTo(c);
        selectBestPickaxe(p, w.getBlockState(target));
        status = "Kopie obsydian (zostalo " + mineQueue.size() + ")";
        if (d > 4.3) {
            walkTo(p, c, 1.0);
            if (gaveUp) {
                gaveUp = false;
                deferTarget(mc, target);
            }
            return;
        }
        releaseKeys();
        lookAt(p, c, 45f);
        Direction face = Direction.getFacing(eye.x - c.x, eye.y - c.y, eye.z - c.z);
        mc.interactionManager.updateBlockBreakingProgress(target, face);
        p.swingHand(Hand.MAIN_HAND);
    }

    private void deferTarget(MinecraftClient mc, BlockPos target) {
        int a = attempts.merge(target, 1, Integer::sum);
        mineQueue.remove(target);
        if (a < 3) {
            mineQueue.add(target);
        }
        currentMine = null;
        mc.interactionManager.cancelBlockBreaking();
        releaseKeys();
    }

    private void tickCollect(ClientPlayerEntity p, ClientWorld w) {
        if (timer < 15) {
            return;
        }
        List<ItemEntity> items = w.getEntitiesByClass(ItemEntity.class, p.getBoundingBox().expand(14),
                e -> e.getStack().isOf(Items.OBSIDIAN)
                        && !ignoredItems.contains(e.getId())
                        && w.getFluidState(e.getBlockPos()).isEmpty());
        if (items.isEmpty() || timer > 900) {
            releaseKeys();
            go(State.HOME_CMD, "Wpisuje /" + homeCommand);
            return;
        }
        ItemEntity nearest = items.get(0);
        for (ItemEntity e : items) {
            if (e.squaredDistanceTo(p) < nearest.squaredDistanceTo(p)) {
                nearest = e;
            }
        }
        if (nearest.getId() != currentItemId) {
            currentItemId = nearest.getId();
            resetProgress();
        }
        status = "Zbieram obsydian z ziemi (" + items.size() + ")";
        walkTo(p, nearest.getPos(), 0.5);
        if (gaveUp) {
            gaveUp = false;
            ignoredItems.add(nearest.getId());
        }
    }

    private void tickHomeCmd(ClientPlayerEntity p) {
        releaseKeys();
        if (timer < 5) {
            return;
        }
        String cmd = homeCommand.startsWith("/") ? homeCommand.substring(1) : homeCommand;
        p.networkHandler.sendChatCommand(cmd);
        go(State.HOME_GUI, "Czekam na menu /" + cmd);
    }

    private void tickHomeGui(MinecraftClient mc, ClientPlayerEntity p) {
        if (mc.currentScreen instanceof HandledScreen<?>) {
            if (timer < 6) {
                return;
            }
            ScreenHandler h = p.currentScreenHandler;
            for (int i = 0; i < h.slots.size(); i++) {
                Slot s = h.slots.get(i);
                if (s.inventory != p.getInventory() && s.getStack().isOf(Items.OBSIDIAN)) {
                    mc.interactionManager.clickSlot(h.syncId, i, 0, SlotActionType.PICKUP, p);
                    chat("Kliknieto obsydian w menu (slot " + i + ").");
                    beginHomeWait(mc, p);
                    return;
                }
            }
            if (timer > 60) {
                p.closeHandledScreen();
                chat("W menu nie ma obsydianu - czekam na teleport bez klikania.");
                beginHomeWait(mc, p);
            }
            return;
        }
        if (timer > 60) {
            beginHomeWait(mc, p);
        }
    }

    private void beginHomeWait(MinecraftClient mc, ClientPlayerEntity p) {
        homeStartPos = p.getPos();
        homeStartWorld = mc.world;
        go(State.HOME_WAIT, "Stoje w miejscu - czekam na teleport (5 s)");
    }

    private void tickHomeWait(MinecraftClient mc, ClientPlayerEntity p, ClientWorld w) {
        releaseKeys();
        if (mc.currentScreen instanceof HandledScreen<?> && timer > 10) {
            p.closeHandledScreen();
        }
        boolean teleported = w != homeStartWorld || p.getPos().distanceTo(homeStartPos) > 6.0;
        if (teleported) {
            homeFails = 0;
            go(State.TO_CHEST, "Teleport udany, ide do skrzynki");
            return;
        }
        if (timer > 20 * 20) {
            homeFails++;
            if (homeFails >= 5) {
                stop("/home nie dziala (5 prob pod rzad)");
                return;
            }
            chat("/home nie przeteleportowalo - ponawiam (proba " + (homeFails + 1) + "/5).");
            go(State.HOME_CMD, "Ponawiam /home");
        }
    }

    private void tickToChest(ClientPlayerEntity p, ClientWorld w) {
        if (timer < 20) {
            return;
        }
        if (chestTarget == null) {
            chestTarget = resolveChest(w, p);
            if (chestTarget == null) {
                stop("nie znalazlem skrzynki (ustaw ja w GUI)");
                return;
            }
            resetProgress();
        }
        Vec3d c = Vec3d.ofCenter(chestTarget);
        if (p.getEyePos().distanceTo(c) <= 3.8) {
            releaseKeys();
            go(State.OPEN_CHEST, "Otwieram skrzynke");
            return;
        }
        walkTo(p, c, 1.8);
       if (gaveUp || timer > 1200) {
            gaveUp = false;
            chestFail("nie moge dojsc do skrzynki");
        }
    }

    private void chestFail(String why) {
        chestTries++;
        chestTarget = null;
        if (chestTries >= 3) {
            stop(why + " (3 proby)");
        } else {
            chat(why + " - probuje ponownie.");
            go(State.TO_CHEST, "Ponawiam droge do skrzynki");
        }
    }

    private void tickOpenChest(MinecraftClient mc, ClientPlayerEntity p) {
        if (mc.currentScreen instanceof GenericContainerScreen) {
            lastDepositSlot = -1;
            sameSlotClicks = 0;
            clickCooldown = 0;
            go(State.DEPOSIT, "Odkladam obsydian");
            return;
        }
        if (chestTarget == null) {
            go(State.TO_CHEST, "Szukam skrzynki");
            return;
        }
        Vec3d c = Vec3d.ofCenter(chestTarget);
        lookAt(p, c, 60f);
        if (timer % 20 == 5) {
            Direction face = Direction.getFacing(p.getEyePos().x - c.x, p.getEyePos().y - c.y, p.getEyePos().z - c.z);
            mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(c, face, chestTarget, false));
            p.swingHand(Hand.MAIN_HAND);
        }
        if (timer > 200) {
            chestFail("skrzynka sie nie otwiera");
        }
    }

    private void tickDeposit(MinecraftClient mc, ClientPlayerEntity p) {
        if (!(mc.currentScreen instanceof GenericContainerScreen screen)) {
            chestFail("skrzynka zamknieta w trakcie odkladania");
            return;
        }
        if (clickCooldown-- > 0) {
            return;
        }
        GenericContainerScreenHandler h = screen.getScreenHandler();
        int containerSize = h.getRows() * 9;
        for (int i = containerSize; i < h.slots.size(); i++) {
            ItemStack st = h.slots.get(i).getStack();
            if (st.isOf(Items.OBSIDIAN)) {
                if (i == lastDepositSlot) {
                    sameSlotClicks++;
                } else {
                    lastDepositSlot = i;
                    sameSlotClicks = 1;
                }
                if (sameSlotClicks > 4) {
                    p.closeHandledScreen();
                    stop("skrzynka pelna");
                    return;
                }
                deposited += st.getCount();
                mc.interactionManager.clickSlot(h.syncId, i, 0, SlotActionType.QUICK_MOVE, p);
                clickCooldown = 4;
                return;
            }
        }
        p.closeHandledScreen();
        cycles++;
        portalTarget = null;
        chestTarget = null;
        currentMine = null;
        chestTries = 0;
        ignoredItems.clear();
        attempts.clear();
        chat("Cykl " + cycles + " gotowy. Lacznie odlozono ok. " + deposited + " obsydianu.");
        go(State.TO_PORTAL, "Kolejny cykl: ide do portalu");
    }

    private void go(State s, String st) {
        state = s;
        status = st;
        timer = 0;
        stuck = 0;
        unstickTicks = 0;
        lastPos = null;
        gaveUp = false;
        resetProgress();
    }

    private void resetProgress() {
        bestDist = Double.MAX_VALUE;
        progressTimer = 0;
        stuck = 0;
        unstickTicks = 0;
    }

    private void chat(String msg) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p != null) {
            p.sendMessage(Text.literal("[ObsidianBot] " + msg), false);
        }
    }

    private void releaseKeys() {
        GameOptions o = MinecraftClient.getInstance().options;
        o.forwardKey.setPressed(false);
        o.jumpKey.setPressed(false);
        o.attackKey.setPressed(false);
    }

    private boolean isFree(ClientWorld w, BlockPos pos) {
        BlockState s = w.getBlockState(pos);
        return s.getCollisionShape(w, pos).isEmpty() && s.getFluidState().isEmpty();
    }

    private boolean isContainer(BlockState s) {
        Block b = s.getBlock();
        return b instanceof ChestBlock || s.isOf(Blocks.BARREL);
    }

    private BlockPos resolveChest(ClientWorld w, ClientPlayerEntity p) {
        if (chestPos != null && isContainer(w.getBlockState(chestPos))) {
            return chestPos;
        }
        return findNearest(w, p.getPos(), 24, 8, this::isContainer);
    }

    private BlockPos findNearest(ClientWorld w, Vec3d from, int rh, int rv, Predicate<BlockState> f) {
        BlockPos origin = BlockPos.ofFloored(from);
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.iterate(origin.add(-rh, -rv, -rh), origin.add(rh, rv, rh))) {
            if (!f.test(w.getBlockState(pos))) {
                continue;
            }
            double d = Vec3d.ofCenter(pos).squaredDistanceTo(from);
            if (d < bd) {
                bd = d;
                best = pos.toImmutable();
            }
        }
        return best;
    }

    private void selectBestPickaxe(ClientPlayerEntity p, BlockState state) {
        int bestSlot = p.getInventory().selectedSlot;
        float bestSpeed = -1f;
        for (int i = 0; i < 9; i++) {
            ItemStack st = p.getInventory().getStack(i);
            if (st.isEmpty() || st.getMaxDamage() - st.getDamage() <= 2 && st.getMaxDamage() > 0) {
                continue;
            }
            float sp = st.getMiningSpeedMultiplier(state);
            if (sp > bestSpeed) {
                bestSpeed = sp;
                bestSlot = i;
            }
        }
        p.getInventory().selectedSlot = bestSlot;
    }

    private boolean walkTo(ClientPlayerEntity p, Vec3d target, double stopDist) {
        GameOptions o = MinecraftClient.getInstance().options;
        double dx = target.x - p.getX();
        double dz = target.z - p.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist <= stopDist) {
            releaseKeys();
            return true;
        }

        if (dist < bestDist - 0.25) {
            bestDist = dist;
            progressTimer = 0;
        } else {
            progressTimer++;
        }
        if (progressTimer > 300) {
            progressTimer = 0;
            bestDist = Double.MAX_VALUE;
            gaveUp = true;
            releaseKeys();
            return false;
        }

        if (unstickTicks > 0) {
            unstickTicks--;
            p.setYaw(p.getYaw() + unstickDir * 10f);
            o.forwardKey.setPressed(true);
            o.jumpKey.setPressed(p.isOnGround());
            return false;
        }

        float yaw = (float) (MathHelper.atan2(dz, dx) * 180.0 / Math.PI) - 90.0f;
        p.setYaw(approach(p.getYaw(), yaw, 35f));
        p.setPitch(approach(p.getPitch(), 0f, 20f));
        boolean aligned = Math.abs(MathHelper.wrapDegrees(yaw - p.getYaw())) < 25f;
        o.forwardKey.setPressed(aligned);
        o.jumpKey.setPressed(p.horizontalCollision && p.isOnGround());

        Vec3d pos = p.getPos();
        if (lastPos != null && pos.squaredDistanceTo(lastPos) < 0.0004) {
            stuck++;
        } else {
            stuck = 0;
        }
        lastPos = pos;
        if (stuck >= 30) {
            stuck = 0;
            unstickTicks = 15;
            unstickDir = rnd.nextBoolean() ? 1 : -1;
        }
        return false;
    }

    private void lookAt(ClientPlayerEntity p, Vec3d target, float maxStep) {
        Vec3d eye = p.getEyePos();
        double dx = target.x - eye.x;
        double dy = target.y - eye.y;
        double dz = target.z - eye.z;
        float yaw = (float) (MathHelper.atan2(dz, dx) * 180.0 / Math.PI) - 90.0f;
        float pitch = (float) -(MathHelper.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180.0 / Math.PI);
        p.setYaw(approach(p.getYaw(), yaw, maxStep));
        p.setPitch(approach(p.getPitch(), pitch, maxStep));
    }

    private static float approach(float current, float target, float maxStep) {
        float diff = MathHelper.wrapDegrees(target - current);
        return current + MathHelper.clamp(diff, -maxStep, maxStep);
    }
}
