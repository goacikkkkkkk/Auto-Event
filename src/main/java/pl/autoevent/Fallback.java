package pl.autoevent;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Awaryjna aura i auto-jedzenie - uzywane TYLKO gdy ThunderHack nie jest zaladowany
 * albo nie ma modulu Aura / AutoEat (np. ThunderHack nie dziala na 1.21.4).
 * Te same zasady: zasieg 2,5, rotacja po stronie klienta, smart crit + only crit,
 * auto weapon, pauza podczas jedzenia, auto jump podczas bicia.
 */
final class Fallback {
    private Fallback() {}

    private static final Item[] WEAPONS = {
            Items.NETHERITE_SWORD, Items.DIAMOND_SWORD, Items.IRON_SWORD, Items.STONE_SWORD,
            Items.GOLDEN_SWORD, Items.WOODEN_SWORD,
            Items.NETHERITE_AXE, Items.DIAMOND_AXE, Items.IRON_AXE, Items.STONE_AXE,
            Items.GOLDEN_AXE, Items.WOODEN_AXE
    };

    private static boolean eating;
    private static int prevSlot = -1;
    private static boolean jumping;

    // ------------------------------------------------------------ walka

    static void combat(MinecraftClient mc, ClientPlayerEntity p, LivingEntity t) {
        Box b = t.getBoundingBox();
        Vec3d eye = p.getEyePos();
        Vec3d closest = new Vec3d(
                MathHelper.clamp(eye.x, b.minX, b.maxX),
                MathHelper.clamp(eye.y, b.minY, b.maxY),
                MathHelper.clamp(eye.z, b.minZ, b.maxZ));
        double dist = eye.distanceTo(closest);

        if (dist > 2.5) {
            releaseJump(mc);
            return;
        }
        if (p.isUsingItem()) { // pause while eating
            releaseJump(mc);
            return;
        }

        // rotate client
        Vec3d aim = t.getPos().add(0, t.getHeight() * 0.6, 0);
        double dx = aim.x - eye.x, dy = aim.y - eye.y, dz = aim.z - eye.z;
        double flat = Math.sqrt(dx * dx + dz * dz);
        p.setYaw((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
        p.setPitch((float) -Math.toDegrees(Math.atan2(dy, flat)));

        selectWeapon(p); // auto weapon

        // auto jump (podczas bicia) - potrzebny do critow
        boolean wantJump = p.isOnGround();
        mc.options.jumpKey.setPressed(wantJump);
        jumping = wantJump;

        // smart crit + only crit: bijemy tylko w locie w dol
        boolean crit = p.fallDistance > 0.0 && !p.isOnGround() && !p.isClimbing()
                && !p.isTouchingWater() && !p.hasVehicle();
        if (crit && p.getAttackCooldownProgress(0.5f) >= 0.92f) {
            mc.interactionManager.attackEntity(p, t);
            p.swingHand(Hand.MAIN_HAND);
        }
    }

    /**
     * Wymuszone uderzenie - gdy aura celuje, ale z jakiegos powodu nie bije.
     * Bez warunku critow: celuje w moba i bije, gdy minie cooldown ataku.
     */
    static void forceHit(MinecraftClient mc, ClientPlayerEntity p, LivingEntity t) {
        Box b = t.getBoundingBox();
        Vec3d eye = p.getEyePos();
        Vec3d closest = new Vec3d(
                MathHelper.clamp(eye.x, b.minX, b.maxX),
                MathHelper.clamp(eye.y, b.minY, b.maxY),
                MathHelper.clamp(eye.z, b.minZ, b.maxZ));
        if (eye.distanceTo(closest) > 3.2) return;

        Vec3d aim = t.getPos().add(0, t.getHeight() * 0.6, 0);
        double dx = aim.x - eye.x, dy = aim.y - eye.y, dz = aim.z - eye.z;
        double flat = Math.sqrt(dx * dx + dz * dz);
        p.setYaw((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
        p.setPitch((float) -Math.toDegrees(Math.atan2(dy, flat)));

        selectWeapon(p);
        if (p.getAttackCooldownProgress(0.5f) >= 0.90f) {
            mc.interactionManager.attackEntity(p, t);
            p.swingHand(Hand.MAIN_HAND);
        }
    }

    static void releaseJump(MinecraftClient mc) {
        if (jumping) {
            mc.options.jumpKey.setPressed(false);
            jumping = false;
        }
    }

    private static void selectWeapon(ClientPlayerEntity p) {
        for (Item w : WEAPONS) {
            for (int i = 0; i < 9; i++) {
                if (p.getInventory().getStack(i).isOf(w)) {
                    p.getInventory().selectedSlot = i;
                    return;
                }
            }
        }
    }

    // ------------------------------------------------------------ jedzenie

    /** Zwraca true, gdy aktualnie je (reszta bota powinna poczekac). */
    static boolean eat(MinecraftClient mc, ClientPlayerEntity p, boolean enabled) {
        boolean hungry = enabled && p.getHungerManager().getFoodLevel() <= 19;
        int slot = hungry ? findFood(p) : -1;
        if (slot >= 0) {
            if (!eating) {
                eating = true;
                prevSlot = p.getInventory().selectedSlot;
                Ext.pauseBaritone(true);
            }
            releaseJump(mc);
            p.getInventory().selectedSlot = slot;
            mc.options.useKey.setPressed(true);
            return true;
        }
        stopEating(mc, p);
        return false;
    }

    static void stopEating(MinecraftClient mc, ClientPlayerEntity p) {
        if (!eating) return;
        eating = false;
        mc.options.useKey.setPressed(false);
        if (p != null && prevSlot >= 0) p.getInventory().selectedSlot = prevSlot;
        prevSlot = -1;
        Ext.pauseBaritone(false);
    }

    private static int findFood(ClientPlayerEntity p) {
        for (int i = 0; i < 9; i++) {
            ItemStack s = p.getInventory().getStack(i);
            if (s.isEmpty() || s.get(DataComponentTypes.FOOD) == null) continue;
            if (s.isOf(Items.ROTTEN_FLESH) || s.isOf(Items.SPIDER_EYE) || s.isOf(Items.PUFFERFISH)
                    || s.isOf(Items.POISONOUS_POTATO) || s.isOf(Items.CHORUS_FRUIT)
                    || s.isOf(Items.GOLDEN_APPLE) || s.isOf(Items.ENCHANTED_GOLDEN_APPLE)) continue;
            return i;
        }
        return -1;
    }

    static void reset(MinecraftClient mc) {
        stopEating(mc, mc.player);
        releaseJump(mc);
    }
}
