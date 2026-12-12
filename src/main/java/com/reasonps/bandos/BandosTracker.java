package com.reasonps.bandos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure decision engine (no RuneLite imports, so it can be unit tested).
 *
 * Every game tick it is fed what the client currently sees (Bandos NPCs + their projectiles) and
 * answers one question: "which protection prayer must be active for the hit that lands NEXT tick?"
 *
 * Model
 *  - A prayer clicked during tick T is active for hits that land on tick T+1.
 *  - Projectile attacks (range / mage) are seen in flight, so their landing tick is known:
 *        landing = tick + ceil(remainingCycles / 30)
 *  - Melee attacks are only visible as an animation on the tick they hit (too late), so they are
 *    PREDICTED from the attack cycle: lastAttackTick + n * attackSpeed (boss 6t, minions 5t).
 *  - Default (nothing incoming) is Protect from Melee, because melee is the one we can't react to.
 *  - If several hits land on the same tick the highest weight wins (boss melee is always priority).
 *    Hits on different ticks are "off-ticked" automatically because the decision is made every tick.
 */
public final class BandosTracker {

    public enum Style { MELEE, RANGED, MAGIC }

    /** Where a hit comes from. Higher weight wins when two hits land on the same tick. */
    public enum Source {
        BOSS_MELEE(100, Style.MELEE),
        BOSS_RANGE(90, Style.RANGED),
        MINION_MAGE(30, Style.MAGIC),
        MINION_RANGE(25, Style.RANGED),
        MINION_MELEE(20, Style.MELEE);

        public final int weight;
        public final Style style;

        Source(int weight, Style style) {
            this.weight = weight;
            this.style = style;
        }
    }

    // ---- ids (from the server) -------------------------------------------------------------
    public static final int GRAARDOR = 2215;
    public static final int STRONGSTACK = 2216; // melee minion
    public static final int STEELWILL = 2217;   // mage minion
    public static final int GRIMSPIKE = 2218;   // range minion

    public static final int ANIM_GRAARDOR_MELEE = 7018;
    public static final int ANIM_STRONGSTACK_MELEE = 6154;

    public static final int PROJ_GRAARDOR_RANGE = 1202;
    public static final int PROJ_STEELWILL_MAGE = 1217;
    public static final int PROJ_GRIMSPIKE_RANGE = 1220;

    public static final int BOSS_SPEED = 6;
    public static final int MINION_SPEED = 5;

    private static final int CYCLES_PER_TICK = 30;
    private static final int NONE = Integer.MIN_VALUE;
    /** Forget the melee cycle after this many full cycles without a fresh attack signal. */
    private static final int STALE_CYCLES = 3;

    // ---- observations ----------------------------------------------------------------------
    public static final class NpcObs {
        public final int index, id, animation;
        /** false when "ignore non-attacking" is on and this NPC isn't targeting the player. */
        public final boolean engaged;

        public NpcObs(int index, int id, int animation, boolean engaged) {
            this.index = index;
            this.id = id;
            this.animation = animation;
            this.engaged = engaged;
        }
    }

    public static final class ProjObs {
        public final int uid, id, remainingCycles;
        public final boolean engaged;

        public ProjObs(int uid, int id, int remainingCycles, boolean engaged) {
            this.uid = uid;
            this.id = id;
            this.remainingCycles = remainingCycles;
            this.engaged = engaged;
        }
    }

    public static final class Decision {
        public static final Decision IDLE = new Decision(null, "idle");
        /** null = nothing to do (no Bandos NPC around). */
        public final Style style;
        public final String reason;
        /** Ticks remaining before the selected protection prayer is needed; 1 is the final tick. */
        public final int countdown;

        Decision(Style style, String reason) {
            this(style, reason, 0);
        }

        Decision(Style style, String reason, int countdown) {
            this.style = style;
            this.reason = reason;
            this.countdown = Math.max(0, countdown);
        }
    }

    public static final class NpcView {
        public final int index, id, speed;
        /** Ticks until the next attack, speed..1; -1 when no attack has been seen yet. */
        public final int countdown;

        NpcView(int index, int id, int speed, int countdown) {
            this.index = index;
            this.id = id;
            this.speed = speed;
            this.countdown = countdown;
        }
    }

    // ---- state -----------------------------------------------------------------------------
    private static final class NpcState {
        final int id;
        int lastAnim = -1;
        int lastAttackTick = NONE;

        NpcState(int id) {
            this.id = id;
        }
    }

    private final Map<Integer, NpcState> npcs = new HashMap<>();
    private final Set<Integer> seenProjectiles = new HashSet<>();

    public void reset() {
        npcs.clear();
        seenProjectiles.clear();
    }

    public boolean hasTracked() {
        return !npcs.isEmpty();
    }

    // ---- static helpers --------------------------------------------------------------------
    public static boolean isBandosNpc(int id) {
        return id == GRAARDOR || id == STRONGSTACK || id == STEELWILL || id == GRIMSPIKE;
    }

    public static boolean isBandosProjectile(int id) {
        return id == PROJ_GRAARDOR_RANGE || id == PROJ_STEELWILL_MAGE || id == PROJ_GRIMSPIKE_RANGE;
    }

    static int speedFor(int npcId) {
        return npcId == GRAARDOR ? BOSS_SPEED : MINION_SPEED;
    }

    private static int meleeAnim(int npcId) {
        if (npcId == GRAARDOR) return ANIM_GRAARDOR_MELEE;
        if (npcId == STRONGSTACK) return ANIM_STRONGSTACK_MELEE;
        return -1;
    }

    private static Source meleeSource(int npcId) {
        if (npcId == GRAARDOR) return Source.BOSS_MELEE;
        if (npcId == STRONGSTACK) return Source.MINION_MELEE;
        return null;
    }

    private static int projectileOwner(int projId) {
        switch (projId) {
            case PROJ_GRAARDOR_RANGE: return GRAARDOR;
            case PROJ_STEELWILL_MAGE: return STEELWILL;
            case PROJ_GRIMSPIKE_RANGE: return GRIMSPIKE;
            default: return -1;
        }
    }

    private static Source projectileSource(int projId) {
        switch (projId) {
            case PROJ_GRAARDOR_RANGE: return Source.BOSS_RANGE;
            case PROJ_STEELWILL_MAGE: return Source.MINION_MAGE;
            case PROJ_GRIMSPIKE_RANGE: return Source.MINION_RANGE;
            default: return null;
        }
    }

    /** Graardor wins only when attacks compete for the same protection tick. */
    private static Source better(Source a, Source b) {
        return a == null || b.weight > a.weight ? b : a;
    }

    // ---- main entry ------------------------------------------------------------------------
    /**
     * @param meleeHitDelay ticks between a melee animation starting and the hit landing (0 in OSRS;
     *                      raise it if this server delays melee hits)
     * @param lead          extra ticks to switch early (0 = switch exactly one tick before landing)
     */
    public Decision update(int tick, Collection<NpcObs> npcObs, Collection<ProjObs> projObs,
                           int meleeHitDelay, int lead) {
        // 1. NPC tracking + melee animation detection
        Set<Integer> present = new HashSet<>();
        for (NpcObs o : npcObs) {
            if (!isBandosNpc(o.id) || !o.engaged) continue;
            present.add(o.index);
            NpcState s = npcs.get(o.index);
            if (s == null || s.id != o.id) {
                s = new NpcState(o.id);
                // Graardor's default attack is melee. Start the six-tick cycle on
                // the first tick we observe the spawn, so the melee prayer is selected
                // immediately instead of waiting for the first attack animation.
                if (o.id == GRAARDOR || o.id == STRONGSTACK) {
                    s.lastAttackTick = tick;
                }
                npcs.put(o.index, s);
            }
            int meleeAnim = meleeAnim(o.id);
            if (meleeAnim >= 0 && o.animation == meleeAnim && s.lastAnim != meleeAnim) {
                s.lastAttackTick = tick;
            }
            s.lastAnim = o.animation;
            if (s.lastAttackTick != NONE && tick - s.lastAttackTick > STALE_CYCLES * speedFor(s.id)) {
                s.lastAttackTick = NONE;
            }
        }
        npcs.keySet().retainAll(present);

        // 2. a newly spawned projectile = that NPC just attacked -> resync its cycle
        Set<Integer> live = new HashSet<>();
        for (ProjObs p : projObs) {
            live.add(p.uid);
            if (!p.engaged || !isBandosProjectile(p.id)) continue;
            if (seenProjectiles.add(p.uid)) {
                int owner = projectileOwner(p.id);
                for (NpcState s : npcs.values()) {
                    if (s.id == owner) s.lastAttackTick = tick;
                }
            }
        }
        seenProjectiles.retainAll(live);

        // 3. Graardor's ranged projectile is an immediate override. Do not wait
        // for a landing-tick equality check: the client may expose projectile 1202
        // on the same tick that the prayer click must be issued.
        int bossRangeTicks = 0;
        for (ProjObs p : projObs) {
            if (p.engaged && p.id == PROJ_GRAARDOR_RANGE && p.remainingCycles >= 0) {
                int ticks = Math.max(1, (p.remainingCycles + CYCLES_PER_TICK - 1) / CYCLES_PER_TICK);
                bossRangeTicks = bossRangeTicks == 0 ? ticks : Math.min(bossRangeTicks, ticks);
            }
        }
        if (bossRangeTicks > 0) {
            return new Decision(Style.RANGED, "Graardor projectile 1202", bossRangeTicks);
        }

        // 4. What lands on the tick our click will take effect?
        // Evaluate only the next prayer-effective tick. If a minion attacks on a
        // different tick from Graardor, it is handled on that tick instead (off-ticking).
        // If both attacks collide, better() gives Graardor priority.
        int landing = tick + 1 + lead;
        Source best = null;

        for (NpcState s : npcs.values()) {
            Source src = meleeSource(s.id);
            if (src == null || s.lastAttackTick == NONE) continue;
            int attackTick = landing - meleeHitDelay;
            if (attackTick > s.lastAttackTick && (attackTick - s.lastAttackTick) % speedFor(s.id) == 0) {
                best = better(best, src);
            }
        }
        for (ProjObs p : projObs) {
            if (!p.engaged || p.remainingCycles <= 0) continue;
            Source src = projectileSource(p.id);
            if (src == null) continue;
            int hitTick = tick + (p.remainingCycles + CYCLES_PER_TICK - 1) / CYCLES_PER_TICK;
            if (hitTick == landing) best = better(best, src);
        }

        if (best == null) {
            if (npcs.isEmpty()) return Decision.IDLE;
            int countdown = nextMeleeCountdown(tick);
            return new Decision(Style.MELEE, "default (melee)", countdown);
        }
        int countdown = Math.max(1, landing - tick);
        return new Decision(best.style, best.name(), countdown);
    }


    private int nextMeleeCountdown(int tick) {
        int best = Integer.MAX_VALUE;
        for (NpcState s : npcs.values()) {
            if (meleeSource(s.id) == null || s.lastAttackTick == NONE) continue;
            int speed = speedFor(s.id);
            int remaining = speed - ((tick - s.lastAttackTick) % speed);
            if (remaining > 0) best = Math.min(best, remaining);
        }
        return best == Integer.MAX_VALUE ? 0 : best;
    }

    /** Per-NPC attack countdowns for the overlay. */
    public List<NpcView> snapshot(int tick) {
        List<NpcView> out = new ArrayList<>();
        for (Map.Entry<Integer, NpcState> e : npcs.entrySet()) {
            NpcState s = e.getValue();
            int speed = speedFor(s.id);
            int countdown = -1;
            if (s.lastAttackTick != NONE) {
                countdown = speed - ((tick - s.lastAttackTick) % speed);
            }
            out.add(new NpcView(e.getKey(), s.id, speed, countdown));
        }
        return out;
    }
}
