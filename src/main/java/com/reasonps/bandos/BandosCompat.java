package com.reasonps.bandos;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.runelite.api.Client;
import net.runelite.api.MenuAction;
import net.runelite.api.NPC;
import net.runelite.api.Projectile;

/**
 * Small reflection layer so the plugin works across client revisions: some expose
 * client.menuAction(...), others client.invokeMenuAction(...), and list getters differ in return type.
 */
final class BandosCompat {

    private final Client client;

    BandosCompat(Client client) {
        this.client = client;
    }

    @SuppressWarnings("unchecked")
    private <T> List<T> list(String getter) {
        try {
            Object result = Client.class.getMethod(getter).invoke(client);
            List<T> out = new ArrayList<>();
            if (result instanceof Iterable) {
                for (Object o : (Iterable<Object>) result) out.add((T) o);
            }
            return out;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return Collections.emptyList();
        }
    }

    List<NPC> npcs() {
        return list("getNpcs");
    }

    List<Projectile> projectiles() {
        return list("getProjectiles");
    }

    int plane() {
        try {
            return (Integer) Client.class.getMethod("getPlane").invoke(client);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0;
        }
    }

    /** Fires a menu action (same argument order as client.menuAction). */
    void menuAction(int p0, int p1, MenuAction action, int identifier, int itemId, String option, String target) {
        Method m = find("menuAction", 7);
        try {
            if (m != null) {
                m.invoke(client, p0, p1, action, identifier, itemId, option, target);
                return;
            }
            Method legacy = find("invokeMenuAction", 6);
            if (legacy != null && legacy.getParameterTypes()[0] == String.class) {
                legacy.invoke(client, option, target, identifier, action.getId(), p0, p1);
                return;
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("menu action failed: " + e.getMessage(), e);
        }
        throw new IllegalStateException("No usable menu action method on Client");
    }

    private Method find(String name, int params) {
        for (Method m : Client.class.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == params) return m;
        }
        return null;
    }
}
