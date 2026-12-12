package com.reasonps.bandos;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.runelite.api.Actor;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.ItemComposition;
import net.runelite.api.MenuAction;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.Prayer;
import net.runelite.api.Projectile;
import net.runelite.api.Skill;
import net.runelite.api.Tile;
import net.runelite.api.TileItem;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.widgets.Widget;
import net.runelite.client.util.Text;

/** Runs once per game tick on the client thread: observe -> decide -> click. */
public final class BandosTask {

    /** An NPC the overlay should draw this tick. */
    public static final class NpcDraw {
        public final NPC npc;
        public final BandosTracker.NpcView view;

        NpcDraw(NPC npc, BandosTracker.NpcView view) {
            this.npc = npc;
            this.view = view;
        }
    }

    // prayer tab widgets (group 541, children 9..38) - same range the Argentavis jar scans
    private static final int PRAYER_FIRST = 35454985;
    private static final int PRAYER_LAST = 35455014;

    private static final MenuAction[] GROUND_OPTIONS = {
            MenuAction.GROUND_ITEM_FIRST_OPTION, MenuAction.GROUND_ITEM_SECOND_OPTION,
            MenuAction.GROUND_ITEM_THIRD_OPTION, MenuAction.GROUND_ITEM_FOURTH_OPTION,
            MenuAction.GROUND_ITEM_FIFTH_OPTION};

    private static final int LOOT_WINDOW_TICKS = 40;
    private static final int LOOT_RADIUS = 15;
    private static final int LOOT_CLICK_GAP = 3;
    /** Projectile target point is the player's tile at launch; allow for them stepping since. */
    private static final int TARGET_TOLERANCE = 3 * 128;

    private final Client client;
    private final BandosConfig config;
    private final BandosCompat compat;
    private final BandosTracker tracker = new BandosTracker();

    private int tick;
    private boolean bossSeen;
    private boolean encounterSeen;
    private int emptyRoomTicks;
    private int lootTicksLeft;
    private int lastLootClick = -100;
    private String lastError = "";

    private volatile String status = "starting";
    private volatile BandosTracker.Style nextStyle;
    private volatile int prayerCountdown;
    private volatile List<NpcDraw> draws = Collections.emptyList();

    public BandosTask(Client client, BandosConfig config) {
        this.client = client;
        this.config = config;
        this.compat = new BandosCompat(client);
    }

    public void stop() {
        tracker.reset();
        draws = Collections.emptyList();
        nextStyle = null;
        prayerCountdown = 0;
        status = "stopped";
    }

    public String getStatus() {
        return status;
    }

    public BandosTracker.Style getNextStyle() {
        return nextStyle;
    }

    /** Countdown shown on the matching prayer-book icon; 1 is the final switch tick. */
    public int getPrayerCountdown() {
        return prayerCountdown;
    }

    public List<NpcDraw> getDraws() {
        return draws;
    }

    public void tick() {
        try {
            doTick();
        } catch (Throwable t) {
            String msg = t.getClass().getSimpleName() + ": " + t.getMessage();
            status = "error: " + msg;
            if (!msg.equals(lastError)) { // log each distinct error once, not every tick
                lastError = msg;
                System.err.println("[BandosPrayer] " + msg);
                t.printStackTrace();
            }
        }
    }

    private void doTick() {
        tick++;
        Player me = client.getLocalPlayer();
        if (me == null || client.getGameState() != GameState.LOGGED_IN) {
            status = "not logged in";
            draws = Collections.emptyList();
            nextStyle = null;
            prayerCountdown = 0;
            return;
        }
        LocalPoint myLoc = me.getLocalLocation();

        // ---- observe ----
        List<BandosTracker.NpcObs> npcObs = new ArrayList<>();
        Map<Integer, NPC> refs = new HashMap<>();
        boolean bossAlive = false;
        boolean anyBandosAlive = false;
        boolean attackedByBandos = false;
        for (NPC n : compat.npcs()) {
            if (n == null || !BandosTracker.isBandosNpc(n.getId())) continue;
            if (n.isDead()) continue;
            anyBandosAlive = true;
            boolean mine = n.getInteracting() == me;
            // Graardor must be tracked from the spawn tick: melee is the safe default
            // even before he has selected or displayed a target.
            boolean engaged = n.getId() == BandosTracker.GRAARDOR
                    || !config.ignoreNonAttacking() || mine;
            if (n.getId() == BandosTracker.GRAARDOR) bossAlive = true;
            if (mine) attackedByBandos = true;
            npcObs.add(new BandosTracker.NpcObs(n.getIndex(), n.getId(), n.getAnimation(), engaged));
            refs.put(n.getIndex(), n);
        }

        // Only treat an empty room as a completed encounter after we have actually
        // seen Bandos NPCs. A short grace period avoids reacting to a one-tick despawn.
        if (anyBandosAlive) {
            encounterSeen = true;
            emptyRoomTicks = 0;
        } else if (encounterSeen) {
            emptyRoomTicks++;
            if (emptyRoomTicks >= 2) {
                tracker.reset();
                draws = Collections.emptyList();
                nextStyle = null;
                prayerCountdown = 0;
                disableOneActivePrayer();
                status = "room clear (turning prayers off)";
                updateLoot(me, false);
                return;
            }
        }

        List<BandosTracker.ProjObs> projObs = new ArrayList<>();
        for (Projectile p : compat.projectiles()) {
            if (p == null || !BandosTracker.isBandosProjectile(p.getId())) continue;
            // Projectile 1202 is an immediate boss-range override. Do not discard it
            // based on the optional non-attacking filter.
            boolean engaged = p.getId() == BandosTracker.PROJ_GRAARDOR_RANGE
                    || !config.ignoreNonAttacking() || projectileAtMe(p, myLoc);
            projObs.add(new BandosTracker.ProjObs(System.identityHashCode(p), p.getId(),
                    p.getRemainingCycles(), engaged));
        }

        // ---- decide ----
        BandosTracker.Decision d = tracker.update(tick, npcObs, projObs,
                config.meleeHitDelay(), config.switchEarly());

        List<NpcDraw> newDraws = new ArrayList<>();
        for (BandosTracker.NpcView v : tracker.snapshot(tick)) {
            NPC npc = refs.get(v.index);
            if (npc != null) newDraws.add(new NpcDraw(npc, v));
        }
        draws = newDraws;
        nextStyle = d.style;
        prayerCountdown = d.countdown;

        // ---- act ----
        if (d.style == null) {
            status = "idle (no Bandos NPCs)";
        } else if (!config.autoPray()) {
            status = "auto pray off (would use " + d.style + ")";
        } else if (client.getBoostedSkillLevel(Skill.PRAYER) <= 0) {
            status = "out of prayer points";
        } else {
            status = d.style + " <- " + d.reason;
            setProtection(d.style);
        }

        if (!config.disableOffensive() && config.autoPray()
                && client.getBoostedSkillLevel(Skill.PRAYER) > 0
                && (attackedByBandos || interactingWithBandos(me))) {
            ensureActive(prayerFor(config.offensivePrayer()), config.offensivePrayer().widgetKey);
        }

        updateLoot(me, bossAlive);
    }

    // ---- prayers ----------------------------------------------------------------------------
    private void setProtection(BandosTracker.Style style) {
        switch (style) {
            case MELEE:
                ensureActive(Prayer.PROTECT_FROM_MELEE, "protect from melee");
                break;
            case RANGED:
                ensureActive(Prayer.PROTECT_FROM_MISSILES, "protect from missiles");
                break;
            default:
                ensureActive(Prayer.PROTECT_FROM_MAGIC, "protect from magic");
                break;
        }
    }

    private static Prayer prayerFor(BandosConfig.OffensivePrayer p) {
        switch (p) {
            case PIETY: return Prayer.PIETY;
            case AUGURY: return Prayer.AUGURY;
            default: return Prayer.RIGOUR;
        }
    }

    /** Deactivate one currently active prayer per tick until the room is fully unprayed. */
    private boolean disableOneActivePrayer() {
        for (int id = PRAYER_FIRST; id <= PRAYER_LAST; id++) {
            Widget w = client.getWidget(id);
            if (w == null || w.getName() == null) continue;
            String[] actions = w.getActions();
            if (actions == null) continue;
            for (int i = 0; i < actions.length; i++) {
                if (actions[i] != null && actions[i].equalsIgnoreCase("Deactivate")) {
                    compat.menuAction(w.getIndex(), w.getId(), MenuAction.CC_OP, i + 1, -1,
                            actions[i], w.getName());
                    return true;
                }
            }
        }
        return false;
    }

    /** Activating a protection prayer auto-deactivates the other overheads, so only "Activate" is needed. */
    private void ensureActive(Prayer prayer, String widgetKey) {
        if (!client.isPrayerActive(prayer)) clickPrayerWidget(widgetKey);
    }

    private boolean clickPrayerWidget(String key) {
        for (int id = PRAYER_FIRST; id <= PRAYER_LAST; id++) {
            Widget w = client.getWidget(id);
            if (w == null || w.getName() == null) continue;
            if (!Text.removeTags(w.getName()).toLowerCase(Locale.ROOT).contains(key)) continue;
            String[] actions = w.getActions();
            if (actions == null) return false;
            for (int i = 0; i < actions.length; i++) {
                // only click when the widget currently offers "Activate" => never toggles a prayer off
                if (actions[i] != null && actions[i].equalsIgnoreCase("Activate")) {
                    compat.menuAction(w.getIndex(), w.getId(), MenuAction.CC_OP, i + 1, -1,
                            actions[i], w.getName());
                    return true;
                }
            }
            return false;
        }
        return false;
    }

    private boolean interactingWithBandos(Player me) {
        Actor a = me.getInteracting();
        return a instanceof NPC && BandosTracker.isBandosNpc(((NPC) a).getId());
    }

    private static boolean projectileAtMe(Projectile p, LocalPoint me) {
        LocalPoint t = p.getTarget();
        if (t == null || me == null) return false;
        return Math.max(Math.abs(t.getX() - me.getX()), Math.abs(t.getY() - me.getY())) <= TARGET_TOLERANCE;
    }

    // ---- loot -------------------------------------------------------------------------------
    private void updateLoot(Player me, boolean bossAlive) {
        if (!config.lootEnabled()) {
            bossSeen = false;
            lootTicksLeft = 0;
            return;
        }
        if (bossAlive) {
            bossSeen = true;
            lootTicksLeft = 0;
            return;
        }
        if (bossSeen) { // boss was alive and now isn't (dead / despawned) -> open the loot window
            bossSeen = false;
            lootTicksLeft = LOOT_WINDOW_TICKS;
        }
        if (lootTicksLeft > 0) {
            lootTicksLeft--;
            if (tick - lastLootClick >= LOOT_CLICK_GAP) tryLoot(me);
        }
    }

    private void tryLoot(Player me) {
        Set<Integer> ids = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (String token : config.lootItems().split("[,\\r\\n]+")) {
            String t = token.trim();
            if (t.isEmpty()) continue;
            try {
                ids.add(Integer.parseInt(t));
            } catch (NumberFormatException e) {
                names.add(t.toLowerCase(Locale.ROOT));
            }
        }
        if (ids.isEmpty() && names.isEmpty()) return;

        Tile[][][] tiles = client.getScene().getTiles();
        int plane = compat.plane();
        if (plane < 0 || plane >= tiles.length) return;
        WorldPoint here = me.getWorldLocation();

        Tile bestTile = null;
        TileItem bestItem = null;
        ItemComposition bestDef = null;
        int bestDist = Integer.MAX_VALUE;
        for (Tile[] column : tiles[plane]) {
            if (column == null) continue;
            for (Tile tile : column) {
                if (tile == null) continue;
                List<TileItem> items = tile.getGroundItems();
                if (items == null || items.isEmpty()) continue;
                int dist = tile.getWorldLocation().distanceTo(here);
                if (dist > LOOT_RADIUS || dist >= bestDist) continue;
                for (TileItem item : items) {
                    ItemComposition def = client.getItemDefinition(item.getId());
                    String name = def == null || def.getName() == null ? ""
                            : Text.removeTags(def.getName()).toLowerCase(Locale.ROOT).trim();
                    if (ids.contains(item.getId()) || names.contains(name)) {
                        bestTile = tile;
                        bestItem = item;
                        bestDef = def;
                        bestDist = dist;
                        break;
                    }
                }
            }
        }
        if (bestTile == null) return;

        LocalPoint lp = LocalPoint.fromWorld(client, bestTile.getWorldLocation());
        if (lp == null) return;
        MenuAction take = takeAction(bestDef);
        compat.menuAction(lp.getSceneX(), lp.getSceneY(), take, bestItem.getId(), 0, "Take",
                bestDef == null ? "" : bestDef.getName());
        lastLootClick = tick;
        status = "looting " + (bestDef == null ? bestItem.getId() : bestDef.getName());
    }

    /** Works out which ground-item option is "Take" for this item (usually the 3rd). */
    private static MenuAction takeAction(ItemComposition def) {
        if (def != null) {
            for (String getter : new String[]{"getGroundActions", "getGroundItemActions", "getGroundOptions"}) {
                try {
                    Method m = ItemComposition.class.getMethod(getter);
                    Object o = m.invoke(def);
                    if (o instanceof String[]) {
                        String[] actions = (String[]) o;
                        for (int i = 0; i < actions.length && i < GROUND_OPTIONS.length; i++) {
                            if ("take".equalsIgnoreCase(actions[i])) return GROUND_OPTIONS[i];
                        }
                    }
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // try the next getter name
                }
            }
        }
        return MenuAction.GROUND_ITEM_THIRD_OPTION;
    }
}
