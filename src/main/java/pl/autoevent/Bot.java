package pl.autoevent;

import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Glowna logika bota: /start -> szukaj moba -> Baritone -> aura -> (po smierci) enderchest. */
final class Bot {
    private Bot() {}

    enum Phase { IDLE, HUNT, TO_CHEST, OPEN, TRANSFER }

    // ustawienia
    private static boolean hostileOnly = false;  // /autoevent mobs hostile|all (domyslnie potwory + zwierzeta)
    private static boolean autoEat = true;       // /auto eat on|off
    private static boolean autoDeposit = true;   // /odkladanie on|off (odkladanie po smierci)

    // stan
    private static boolean running;              // /start aktywny
    private static boolean depositPending;       // trzeba odlozyc prezenty
    private static boolean botWasActive;         // bot byl aktywny w chwili smierci
    private static boolean usingThunderAura;
    private static boolean dead;
    private static boolean noTargetMsg;
    private static boolean stopped;              // stoimy przy mobie i bijemy
    private static Phase phase = Phase.IDLE;
    private static long tick;
    private static int deadTicks, respawnWait, phaseTicks, chaseTicks, stuck, lastExcess, clicks;
    private static long lastGoalTick;
    private static Entity target;
    private static Vec3d lastPos;                // watchdog zacinania (sniegi, polblokow)
    private static int stuckCount, manualTicks;
    private static boolean manualActive;
    private static LivingEntity hitWatched;      // pilnowanie, czy aura faktycznie bije
    private static float lastHealth;
    private static long lastDamageTick;
    private static boolean forceHit;
    private static BlockPos lastGoal, chestPos;
    private static Map<Item, Integer> baseline;  // ekwipunek zapamietany przy pierwszym /start
    private static final Map<UUID, Long> ignored = new HashMap<>();

    // ------------------------------------------------------------------ komunikaty

    static void msg(String s) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null) mc.player.sendMessage(Text.literal("\u00a7b[Auto-Event]\u00a7r " + s), false);
    }

    // ------------------------------------------------------------------ komendy

    static void cmdStart() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null) return;
        if (!Ext.baritoneLoaded()) {
            msg("\u00a7cBrak Baritone! Wrzuc baritone-1.21.4 (fabric) do folderu mods.");
            return;
        }
        if (phase != Phase.IDLE && phase != Phase.HUNT) {
            msg("Trwa odkladanie do enderchesta - poczekaj albo uzyj /stop.");
            return;
        }
        if (running) {
            msg("Juz dziala. /stop zatrzymuje.");
            return;
        }
        Ext.safeBaritoneSettings();
        if (baseline == null) baseline = count(p);
        usingThunderAura = Ext.configureAura(hostileOnly);
        if (usingThunderAura) Ext.setAura(true);
        if (Ext.hasThunderAutoEat()) Ext.setThunderAutoEat(autoEat);

        running = true;
        phase = Phase.HUNT;
        target = null;
        stopped = false;
        lastGoal = null;
        noTargetMsg = false;
        msg("START - ide do najblizszego moba (gracze ignorowani). Aura: "
                + (usingThunderAura ? "ThunderHack" : "wbudowana (brak ThunderHack/Aura)")
                + ", auto eat: " + (autoEat ? "ON" : "OFF")
                + ", odkladanie po smierci: " + (autoDeposit ? "ON" : "OFF"));
    }

    static void cmdStop() {
        MinecraftClient mc = MinecraftClient.getInstance();
        boolean was = running || phase != Phase.IDLE;
        running = false;
        depositPending = false;
        botWasActive = false;
        phase = Phase.IDLE;
        target = null;
        chestPos = null;
        Ext.cancelPath();
        endManual(mc);
        if (usingThunderAura) Ext.setAura(false);
        Fallback.reset(mc);
        if (mc.player != null && mc.currentScreen instanceof GenericContainerScreen) mc.player.closeHandledScreen();
        msg(was ? "STOP." : "Bot i tak nie dzialal.");
    }

    static void cmdDeposit() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return;
        if (!Ext.baritoneLoaded()) {
            msg("\u00a7cBrak Baritone!");
            return;
        }
        if (phase == Phase.TO_CHEST || phase == Phase.OPEN || phase == Phase.TRANSFER) {
            msg("Juz odkladam.");
            return;
        }
        if (baseline == null) {
            msg("Najpierw uzyj /start - wtedy zapamietuje, co jest Twoim ekwipunkiem (reszta to prezenty).");
            return;
        }
        depositPending = true;
        msg("Odkladanie prezentow do enderchesta...");
    }

    static void cmdDepositMode(boolean on) {
        autoDeposit = on;
        if (!on) depositPending = false;
        msg("Odkladanie po smierci: " + (on ? "ON - po smierci bot odlozy zdobyte rzeczy do enderchesta"
                : "OFF - bot nic nie odklada"));
    }

    static void cmdAutoEat(boolean on) {
        autoEat = on;
        if (Ext.hasThunderAutoEat()) Ext.setThunderAutoEat(on);
        else if (!on) Fallback.stopEating(MinecraftClient.getInstance(), MinecraftClient.getInstance().player);
        msg("Auto eat: " + (on ? "ON" : "OFF"));
    }

    static void cmdMobs(boolean hostile) {
        hostileOnly = hostile;
        target = null;
        if (running && usingThunderAura) Ext.configureAura(hostileOnly);
        msg("Cele: " + (hostile ? "tylko wrogie moby" : "wszystkie moby (bez wiesniakow, golemow i oswojonych)"));
    }

    // ------------------------------------------------------------------ tick

    static void tick(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null || mc.interactionManager == null) {
            if (running || phase != Phase.IDLE || baseline != null || dead) fullReset(mc);
            return;
        }
        tick++;
        if (tick % 600 == 0) ignored.values().removeIf(v -> v <= tick);

        // ---- smierc
        if (p.isDead() || mc.currentScreen instanceof DeathScreen) {
            if (!dead) {
                dead = true;
                deadTicks = 0;
                botWasActive = running || phase != Phase.IDLE || depositPending;
                if (botWasActive) {
                    if (autoDeposit) depositPending = true;   // dopiero PO smierci odkladamy prezenty
                    phase = Phase.IDLE;
                    target = null;
                    Ext.cancelPath();
                    endManual(mc);
                    msg(autoDeposit ? "Bot zginal - po odrodzeniu odlozy zdobyte rzeczy do enderchesta."
                            : "Bot zginal - odkladanie jest OFF, po odrodzeniu wraca do polowania.");
                }
            }
            deadTicks++;
            if (botWasActive && deadTicks % 40 == 25) {
                p.requestRespawn();
                mc.setScreen(null);
            }
            return;
        }
        if (dead) {
            dead = false;
            respawnWait = 60;                   // chwila na zaladowanie swiata
        }
        if (respawnWait > 0) {
            respawnWait--;
            return;
        }

        // ---- start odkladania (po smierci lub z /odkladanie)
        if (depositPending && (phase == Phase.IDLE || phase == Phase.HUNT)) {
            beginDeposit(mc, p);
        } else if (running && phase == Phase.IDLE) {
            phase = Phase.HUNT;
        }

        switch (phase) {
            case HUNT -> hunt(mc, p);
            case TO_CHEST -> toChest(mc, p);
            case OPEN -> open(mc, p);
            case TRANSFER -> transfer(mc, p);
            default -> { }
        }
    }

    private static void fullReset(MinecraftClient mc) {
        running = false;
        depositPending = false;
        botWasActive = false;
        dead = false;
        phase = Phase.IDLE;
        target = null;
        chestPos = null;
        baseline = null;
        ignored.clear();
        endManual(mc);
        Fallback.reset(mc);
    }

    // ------------------------------------------------------------------ polowanie

    private static void hunt(MinecraftClient mc, ClientPlayerEntity p) {
        if (mc.currentScreen != null) return;
        if (!Ext.hasThunderAutoEat() && Fallback.eat(mc, p, autoEat)) return;
        if (usingThunderAura && tick % 20 == 0 && !Ext.auraEnabled()) Ext.setAura(true);

        if (target != null && !valid(target)) {
            target = null;
            stopped = false;
            lastGoal = null;
        }
        boolean engaged = target instanceof LivingEntity && hdist(p, target) <= 3.0;
        if (!engaged && tick % 10 == 0) {
            Entity n = pickTarget(mc, p);
            if (n != target) {
                target = n;
                stopped = false;
                lastGoal = null;
                chaseTicks = 0;
                stuckCount = 0;
                lastPos = null;
                endManual(mc);
            }
        }
        if (target == null) {
            if (tick % 20 == 0) Ext.cancelPath();
            Fallback.releaseJump(mc);
            endManual(mc);
            lastPos = null;
            stuckCount = 0;
            if (!noTargetMsg) {
                msg("Brak mobow w poblizu - czekam...");
                noTargetMsg = true;
            }
            return;
        }
        noTargetMsg = false;

        double hd = hdist(p, target);
        double dy = Math.abs(target.getY() - p.getY());

        if (target instanceof LivingEntity le) {
            if (!usingThunderAura) Fallback.combat(mc, p, le);
            if (hd <= 1.6 && dy < 2.5) {         // 1 kratka od moba -> stop i bijemy
                if (!stopped) {
                    Ext.cancelPath();
                    endManual(mc);
                    stopped = true;
                }
                chaseTicks = 0;
                stuckCount = 0;
                lastPos = null;
                assistHit(mc, p, le);
                return;
            }
            if (stopped && hd <= 2.8 && dy < 2.5) {          // zasieg aury / fallback
                if (!usingThunderAura) Fallback.combat(mc, p, le);
                assistHit(mc, p, le);
                return;
            }
            stopped = false;
        }

        chaseTicks++;
        int limit = target instanceof ItemEntity ? 160 : 600;
        if (chaseTicks > limit) {                // nie mozna dojsc - pomijamy na 30 s
            giveUpTarget(mc);
            return;
        }

        // reczne dojscie (gdy Baritone sie zacina, np. na sniegu / polblokach)
        if (manualTicks > 0) {
            manualTicks--;
            manualApproach(mc, p, target);
            if (manualTicks == 0) endManual(mc);
            return;
        }

        // watchdog: jesli prawie sie nie ruszamy przez ~1 s, eskalujemy
        if (tick % 10 == 0 && !p.isUsingItem()) {
            Vec3d pos = p.getPos();
            if (lastPos != null && pos.distanceTo(lastPos) < 0.2) {
                stuckCount++;
                boolean closeEnough = hd <= 16.0 && dy <= 3.0;
                if (stuckCount >= 6) {
                    giveUpTarget(mc);
                    return;
                } else if ((stuckCount == 2 || stuckCount == 4) && closeEnough) {
                    Ext.cancelPath();
                    manualTicks = stuckCount == 2 ? 25 : 35;
                    manualActive = true;
                    lastPos = pos;
                    return;
                } else if (stuckCount == 3 || stuckCount == 5) {
                    Ext.goNear(target.getBlockPos(), 2);
                    lastGoal = target.getBlockPos();
                    lastGoalTick = tick;
                }
            } else if (lastPos != null) {
                stuckCount = 0;
            }
            lastPos = pos;
        }

        BlockPos gp = target.getBlockPos();
        boolean moved = lastGoal == null || !gp.equals(lastGoal);
        if (lastGoal == null || (moved && tick - lastGoalTick >= 10) || tick - lastGoalTick >= 60) {
            // przedmioty: stajemy obok (snieg/polbloki dawalyby nieosiagalny cel w srodku bloku)
            Ext.goNear(gp, 1);
            lastGoal = gp;
            lastGoalTick = tick;
        }
    }

    /**
     * Pilnuje, czy moby faktycznie dostaja obrazenia. Jesli stoimy przy mobie ponad 1,5 s
     * i nic go nie rani (aura celuje, ale nie bije), bot zaczyna bic sam.
     */
    private static void assistHit(MinecraftClient mc, ClientPlayerEntity p, LivingEntity le) {
        if (le != hitWatched) {
            hitWatched = le;
            lastHealth = le.getHealth();
            lastDamageTick = tick;
            forceHit = false;
        }
        float h = le.getHealth();
        if (h < lastHealth - 0.01f || le.hurtTime > 0) lastDamageTick = tick;
        lastHealth = h;
        if (!forceHit && tick - lastDamageTick > 30) forceHit = true;
        if (!p.isUsingItem() && mc.currentScreen == null) {
            if (forceHit || !usingThunderAura) {
                Fallback.forceHit(mc, p, le);
            }
        }
    }

    private static void giveUpTarget(MinecraftClient mc) {
        if (target != null) ignored.put(target.getUuid(), tick + 600);
        target = null;
        stopped = false;
        lastGoal = null;
        stuckCount = 0;
        lastPos = null;
        endManual(mc);
        Ext.cancelPath();
    }

    /** Idz prosto w strone celu, skacz przy kolizji (przejscie przez warstwy sniegu, polbloki). */
    private static void manualApproach(MinecraftClient mc, ClientPlayerEntity p, Entity t) {
        double dx = t.getX() - p.getX();
        double dz = t.getZ() - p.getZ();
        p.setYaw((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
        mc.options.forwardKey.setPressed(true);
        mc.options.sprintKey.setPressed(true);
        mc.options.jumpKey.setPressed(p.isOnGround() && p.horizontalCollision);
        manualActive = true;
    }

    private static void endManual(MinecraftClient mc) {
        manualTicks = 0;
        if (!manualActive) return;
        manualActive = false;
        mc.options.forwardKey.setPressed(false);
        mc.options.sprintKey.setPressed(false);
        mc.options.jumpKey.setPressed(false);
    }

    private static double hdist(ClientPlayerEntity p, Entity e) {
        return Math.hypot(e.getX() - p.getX(), e.getZ() - p.getZ());
    }

    private static boolean isIgnored(Entity e) {
        Long until = ignored.get(e.getUuid());
        return until != null && until > tick;
    }

    private static boolean isTargetMob(Entity e) {
        if (!(e instanceof MobEntity) || !e.isAlive() || e.isRemoved()) return false;
        EntityType<?> t = e.getType();
        if (t == EntityType.VILLAGER || t == EntityType.WANDERING_TRADER
                || t == EntityType.IRON_GOLEM || t == EntityType.SNOW_GOLEM) return false;
        if (e instanceof TameableEntity te && te.isTamed()) return false;
        return !hostileOnly || e instanceof Monster;
    }

    private static boolean valid(Entity e) {
        if (e == null || e.isRemoved() || isIgnored(e)) return false;
        if (e instanceof ItemEntity) return true;
        return isTargetMob(e);
    }

    /** Najblizszy upuszczony przedmiot (do 8 blokow), a jak brak - najblizszy mob. Gracze sa pomijani. */
    private static Entity pickTarget(MinecraftClient mc, ClientPlayerEntity p) {
        Entity bestItem = null;
        Entity bestMob = null;
        double bi = 8.0 * 8.0;
        double bm = 64.0 * 64.0;
        for (Entity e : mc.world.getEntities()) {
            if (e == p || isIgnored(e)) continue;
            double d = p.squaredDistanceTo(e);
            if (e instanceof ItemEntity) {
                if (!e.isRemoved() && d < bi) { bi = d; bestItem = e; }
            } else if (isTargetMob(e) && d < bm) {
                bm = d;
                bestMob = e;
            }
        }
        return bestItem != null ? bestItem : bestMob;
    }

    // ------------------------------------------------------------------ odkladanie do enderchesta

    private static void beginDeposit(MinecraftClient mc, ClientPlayerEntity p) {
        depositPending = false;
        Phase resume = running ? Phase.HUNT : Phase.IDLE;
        if (baseline == null || totalExcess(p) <= 0) {
            msg("Nie mam nic do odlozenia.");
            phase = resume;
            return;
        }
        BlockPos chest = findEnderChest(mc, p);
        if (chest == null) {
            msg("\u00a7cNie widze enderchesta w promieniu 64 blokow.");
            phase = resume;
            return;
        }
        chestPos = chest;
        phase = Phase.TO_CHEST;
        phaseTicks = 0;
        target = null;
        stopped = false;
        lastGoal = null;
        if (usingThunderAura) Ext.setAura(false);
        Fallback.reset(mc);
        endManual(mc);
        Ext.cancelPath();
        msg("Ide do enderchesta (" + chest.getX() + " " + chest.getY() + " " + chest.getZ() + ").");
    }

    private static void endDeposit(String message) {
        MinecraftClient mc = MinecraftClient.getInstance();
        chestPos = null;
        phase = running ? Phase.HUNT : Phase.IDLE;
        target = null;
        stopped = false;
        lastGoal = null;
        Ext.cancelPath();
        if (running && usingThunderAura) Ext.setAura(true);
        if (mc.player != null && mc.currentScreen instanceof GenericContainerScreen) mc.player.closeHandledScreen();
        msg(message + (running ? " Wracam do polowania." : ""));
    }

    private static BlockPos findEnderChest(MinecraftClient mc, ClientPlayerEntity p) {
        BlockPos origin = p.getBlockPos();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.iterate(origin.add(-64, -24, -64), origin.add(64, 24, 64))) {
            if (mc.world.getBlockState(pos).isOf(Blocks.ENDER_CHEST)) {
                double d = pos.getSquaredDistance(origin);
                if (d < bestD) {
                    bestD = d;
                    best = pos.toImmutable();
                }
            }
        }
        return best;
    }

    private static void toChest(MinecraftClient mc, ClientPlayerEntity p) {
        phaseTicks++;
        if (!mc.world.getBlockState(chestPos).isOf(Blocks.ENDER_CHEST)) {
            endDeposit("\u00a7cEnderchest zniknal.");
            return;
        }
        double d = p.getEyePos().distanceTo(Vec3d.ofCenter(chestPos));
        if (d <= 4.0) {
            Ext.cancelPath();
            phase = Phase.OPEN;
            phaseTicks = 0;
            return;
        }
        if (phaseTicks % 20 == 1) Ext.goToBlock(chestPos);
        if (phaseTicks > 20 * 120) endDeposit("\u00a7cNie udalo sie dojsc do enderchesta.");
    }

    private static void open(MinecraftClient mc, ClientPlayerEntity p) {
        phaseTicks++;
        if (mc.currentScreen instanceof GenericContainerScreen s) {
            if (s.getScreenHandler().getRows() == 3) {
                phase = Phase.TRANSFER;
                phaseTicks = 0;
                stuck = 0;
                lastExcess = -1;
                clicks = 0;
            } else {
                p.closeHandledScreen();
            }
            return;
        }
        if (!mc.world.getBlockState(chestPos).isOf(Blocks.ENDER_CHEST)) {
            endDeposit("\u00a7cEnderchest zniknal.");
            return;
        }
        Vec3d center = Vec3d.ofCenter(chestPos);
        if (p.getEyePos().distanceTo(center) > 4.6) {
            phase = Phase.TO_CHEST;
            phaseTicks = 0;
            return;
        }
        if (phaseTicks > 120) {
            endDeposit("\u00a7cNie moge otworzyc enderchesta.");
            return;
        }
        if (phaseTicks % 10 == 1) {
            Vec3d eye = p.getEyePos();
            double dx = center.x - eye.x, dy = center.y - eye.y, dz = center.z - eye.z;
            double flat = Math.sqrt(dx * dx + dz * dz);
            p.setYaw((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
            p.setPitch((float) -Math.toDegrees(Math.atan2(dy, flat)));
            BlockHitResult hit = new BlockHitResult(center, Direction.UP, chestPos, false);
            mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, hit);
            p.swingHand(Hand.MAIN_HAND);
        }
    }

    private static void transfer(MinecraftClient mc, ClientPlayerEntity p) {
        phaseTicks++;
        if (!(mc.currentScreen instanceof GenericContainerScreen s)) {
            if (phaseTicks > 10) endDeposit("\u00a7cEnderchest zostal zamkniety.");
            return;
        }
        if (phaseTicks % 2 != 0) return;       // jeden klik co 2 ticki
        GenericContainerScreenHandler h = s.getScreenHandler();
        int slotId = findDepositSlot(p, h);
        int excess = totalExcess(p);
        if (slotId < 0 || stuck >= 6) {
            boolean left = totalExcess(p) > 0;
            endDeposit(left ? "Odlozono co sie dalo (enderchest pelny?)." : "Prezenty odlozone do enderchesta.");
            return;
        }
        if (excess == lastExcess) stuck++; else stuck = 0;
        lastExcess = excess;
        mc.interactionManager.clickSlot(h.syncId, slotId, 0, SlotActionType.QUICK_MOVE, p);
        clicks++;
    }

    // ------------------------------------------------------------------ ekwipunek

    private static Map<Item, Integer> count(ClientPlayerEntity p) {
        Map<Item, Integer> m = new HashMap<>();
        for (int i = 0; i < p.getInventory().main.size(); i++) {
            ItemStack st = p.getInventory().main.get(i);
            if (!st.isEmpty()) m.merge(st.getItem(), st.getCount(), Integer::sum);
        }
        return m;
    }

    /** Ile przedmiotow ponad to, co bylo w ekwipunku przy /start (= prezenty). */
    private static int totalExcess(ClientPlayerEntity p) {
        if (baseline == null) return 0;
        int sum = 0;
        for (Map.Entry<Item, Integer> e : count(p).entrySet()) {
            sum += Math.max(0, e.getValue() - baseline.getOrDefault(e.getKey(), 0));
        }
        return sum;
    }

    private static int findDepositSlot(ClientPlayerEntity p, GenericContainerScreenHandler h) {
        Map<Item, Integer> cur = count(p);
        for (Slot slot : h.slots) {
            if (slot.inventory != p.getInventory()) continue;
            ItemStack st = slot.getStack();
            if (st.isEmpty()) continue;
            int excess = cur.getOrDefault(st.getItem(), 0) - baseline.getOrDefault(st.getItem(), 0);
            if (excess >= st.getCount()) return slot.id;
        }
        return -1;
    }
}
