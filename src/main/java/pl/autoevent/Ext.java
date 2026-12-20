package pl.autoevent;

import com.mojang.logging.LogUtils;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.Block;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Most do Baritone i ThunderHacka. Wszystko przez refleksje, wiec mod kompiluje sie bez tych modow
 * i dziala z kazda wersja ThunderHacka, ktora ma moduly "Aura" i "AutoEat".
 */
final class Ext {
    static final Logger LOG = LogUtils.getLogger();

    private Ext() {}

    // ------------------------------------------------------------------ refleksja

    private static Class<?> wrap(Class<?> c) {
        if (!c.isPrimitive()) return c;
        if (c == boolean.class) return Boolean.class;
        if (c == int.class) return Integer.class;
        if (c == float.class) return Float.class;
        if (c == double.class) return Double.class;
        if (c == long.class) return Long.class;
        return c;
    }

    static Object call(Object target, String name, Object... args) throws Exception {
        for (Method m : target.getClass().getMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != args.length) continue;
            Class<?>[] pt = m.getParameterTypes();
            boolean ok = true;
            for (int i = 0; i < pt.length; i++) {
                if (args[i] == null) {
                    if (pt[i].isPrimitive()) { ok = false; break; }
                } else if (!wrap(pt[i]).isInstance(args[i])) { ok = false; break; }
            }
            if (!ok) continue;
            m.setAccessible(true);
            return m.invoke(target, args);
        }
        throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
    }

    // ------------------------------------------------------------------ ThunderHack

    static boolean thunderLoaded() {
        return FabricLoader.getInstance().isModLoaded("thunderhack");
    }

    static Object module(String name) {
        try {
            Class<?> managers = Class.forName("thunder.hack.core.Managers");
            Object moduleManager = managers.getField("MODULE").get(null);
            return call(moduleManager, "get", name);
        } catch (Throwable t) {
            return null;
        }
    }

    static boolean isEnabled(Object module) {
        try {
            return (boolean) call(module, "isEnabled");
        } catch (Throwable t) {
            return false;
        }
    }

    static void setEnabled(Object module, boolean on) {
        if (module == null) return;
        try {
            if (isEnabled(module) != on) call(module, on ? "enable" : "disable");
        } catch (Throwable t) {
            LOG.warn("[Auto-Event] nie moge przelaczyc modulu: {}", t.toString());
        }
    }

    /** Ustawia ustawienie modulu ThunderHacka po nazwie. value: Boolean / Number / String (nazwa enuma). */
    static boolean set(Object module, String settingName, Object value) {
        try {
            Object setting = call(module, "getSettingByName", settingName);
            if (setting == null) {
                LOG.warn("[Auto-Event] brak ustawienia '{}' w module ThunderHacka", settingName);
                return false;
            }
            Object current = call(setting, "getValue");
            Object toSet = value;

            if (current != null && current.getClass().getName().endsWith("BooleanSettingGroup")) {
                call(current, "setEnabled", (Boolean) value);
                return true;
            }
            if (current instanceof Enum<?> e && value instanceof String s) {
                Object found = null;
                for (Object c : e.getDeclaringClass().getEnumConstants()) {
                    if (((Enum<?>) c).name().equalsIgnoreCase(s)) { found = c; break; }
                }
                if (found == null) {
                    LOG.warn("[Auto-Event] ustawienie '{}' nie ma wartosci '{}'", settingName, s);
                    return false;
                }
                toSet = found;
            } else if (current instanceof Float && value instanceof Number n) {
                toSet = n.floatValue();
            } else if (current instanceof Integer && value instanceof Number n) {
                toSet = n.intValue();
            } else if (current instanceof Double && value instanceof Number n) {
                toSet = n.doubleValue();
            }
            call(setting, "setValue", toSet);
            return true;
        } catch (Throwable t) {
            LOG.warn("[Auto-Event] blad ustawiania '{}': {}", settingName, t.toString());
            return false;
        }
    }

    /**
     * Konfiguruje Aure ThunderHacka pod bota. Zwraca true, gdy Aura istnieje i jest ustawiona.
     */
    static boolean configureAura(boolean hostileOnly) {
        if (!thunderLoaded()) return false;
        Object aura = module("Aura");
        if (aura == null) return false;

        set(aura, "Range", 2.5f);                 // zasieg 2,5 kratki
        set(aura, "ThroughWallsRange", 2.5f);
        set(aura, "AimRange", 0.5f);
        set(aura, "ClientLook", true);            // rotate client
        set(aura, "SmartCrit", true);             // smart crit
        set(aura, "OnlyCrit", true);              // only crit
        set(aura, "AutoJump", true);              // auto jump (podczas bicia)
        set(aura, "AutoWeapon", "Normal");        // auto weapon
        set(aura, "PauseWhileEating", true);      // pause with eating
        set(aura, "DisableOnDeath", false);       // nie wylaczaj aury po smierci
        set(aura, "TPDisable", false);
        set(aura, "LockTarget", true);
        if (!set(aura, "RayTrace", "OFF")) set(aura, "RayTrace", "None");

        // cele: ZERO graczy, tylko moby
        set(aura, "Players", false);
        set(aura, "Mobs", true);
        set(aura, "Hostiles", true);
        set(aura, "OnlyAngryHostiles", false);
        set(aura, "Slimes", true);
        set(aura, "Animals", true);
        set(aura, "Villagers", false);
        set(aura, "Projectiles", false);
        set(aura, "IgnoreNamed", false);
        set(aura, "IgnoreInvisibleEntities", false);
        set(aura, "IgnoreTeam", false);
        set(aura, "IgnoreNaked", false);
        return true;
    }

    static boolean auraEnabled() {
        Object aura = module("Aura");
        return aura != null && isEnabled(aura);
    }

    static void setAura(boolean on) {
        Object aura = module("Aura");
        if (aura != null) setEnabled(aura, on);
    }

    static boolean hasThunderAutoEat() {
        return thunderLoaded() && module("AutoEat") != null;
    }

    static void setThunderAutoEat(boolean on) {
        Object m = module("AutoEat");
        if (m == null) return;
        if (on) set(m, "Hunger", 19);   // je juz przy 9,5 kurczaka (19/20 glodu)
        setEnabled(m, on);
    }

    // ------------------------------------------------------------------ Baritone

    static boolean baritoneLoaded() {
        FabricLoader l = FabricLoader.getInstance();
        return l.isModLoaded("baritone") || l.isModLoaded("baritone-meteor");
    }

    private static Object baritone() throws Exception {
        Class<?> api = Class.forName("baritone.api.BaritoneAPI");
        Object provider = api.getMethod("getProvider").invoke(null);
        return call(provider, "getPrimaryBaritone");
    }

    private static Object newGoal(String className, BlockPos pos, Integer radius) throws Exception {
        Class<?> c = Class.forName("baritone.api.pathing.goals." + className);
        for (Constructor<?> k : c.getConstructors()) {
            Class<?>[] pt = k.getParameterTypes();
            if (radius != null && pt.length == 2 && pt[0].isInstance(pos) && pt[1] == int.class)
                return k.newInstance(pos, radius);
            if (radius == null && pt.length == 1 && pt[0].isInstance(pos))
                return k.newInstance(pos);
        }
        throw new NoSuchMethodException(className);
    }

    private static void goal(Object goal) throws Exception {
        Object process = call(baritone(), "getCustomGoalProcess");
        call(process, "setGoalAndPath", goal);
    }

    /** Idz w poblize pozycji (radius=1 -> do sasiedniego bloku). */
    static void goNear(BlockPos pos, int radius) {
        try {
            goal(newGoal("GoalNear", pos, radius));
        } catch (Throwable t) {
            LOG.warn("[Auto-Event] Baritone goNear: {}", t.toString());
        }
    }

    /** Dojdz tak, zeby stanac przy bloku (np. skrzyni). */
    static void goToBlock(BlockPos pos) {
        try {
            goal(newGoal("GoalGetToBlock", pos, null));
        } catch (Throwable t) {
            LOG.warn("[Auto-Event] Baritone goToBlock: {}", t.toString());
        }
    }

    static void cancelPath() {
        try {
            Object pathing = call(baritone(), "getPathingBehavior");
            call(pathing, "cancelEverything");
        } catch (Throwable ignored) {
        }
    }

    static void pauseBaritone(boolean pause) {
        try {
            Object cm = call(baritone(), "getCommandManager");
            call(cm, "execute", pause ? "pause" : "resume");
        } catch (Throwable ignored) {
        }
    }

    /**
     * Baritone nie burzy i nie stawia blokow po drodze - z wyjatkiem sniegu i roslinek,
     * ktore ma po prostu "zdeptac" i isc dalej (warstwy sniegu, zaspy, trawa).
     */
    static void safeBaritoneSettings() {
        Object settings;
        try {
            Class<?> api = Class.forName("baritone.api.BaritoneAPI");
            settings = api.getMethod("getSettings").invoke(null);
        } catch (Throwable t) {
            LOG.warn("[Auto-Event] nie udalo sie pobrac ustawien Baritone: {}", t.toString());
            return;
        }
        for (String name : new String[]{"allowBreak", "allowPlace"}) {
            try {
                Object s = settings.getClass().getField(name).get(settings);
                s.getClass().getField("value").set(s, Boolean.FALSE);
            } catch (Throwable t) {
                LOG.warn("[Auto-Event] Baritone {}: {}", name, t.toString());
            }
        }
        try {
            List<Block> passable = new ArrayList<>();
            for (String id : new String[]{"snow", "snow_block", "powder_snow", "short_grass", "tall_grass",
                    "fern", "large_fern", "dead_bush"}) {
                passable.add(Registries.BLOCK.get(Identifier.of("minecraft", id)));
            }
            Object s = settings.getClass().getField("allowBreakAnyway").get(settings);
            s.getClass().getField("value").set(s, passable);
        } catch (Throwable t) {
            LOG.warn("[Auto-Event] Baritone allowBreakAnyway: {}", t.toString());
        }
        for (String name : new String[]{"allowSprint", "allowParkour"}) {
            try {
                Object s = settings.getClass().getField(name).get(settings);
                s.getClass().getField("value").set(s, Boolean.TRUE);
            } catch (Throwable ignored) {
            }
        }
    }
}
