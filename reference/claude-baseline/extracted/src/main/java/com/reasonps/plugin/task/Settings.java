package com.reasonps.plugin.task;

/**
 * Fixed settings for this server. Change a value here and rebuild if the IDs
 * or tuning ever need to change.
 */
public final class Settings
{
	private Settings()
	{
	}

	// ---- Dodge ----
	public static boolean dodgeEnabled() { return true; }

	/** Moving NPC that damages you every tick. */
	public static String hazardNpcIds() { return "8921"; }

	/** Arena perimeter objects used to keep escape movement inside the encounter area. */
	public static String boundaryObjectIds() { return "2091,2092"; }

	/** Once seen moving it stays a hazard until still for this many ticks (or despawns). */
	public static int hazardForgetTicks() { return 10; }

	/** Danger radius around the tornado's damaging tile (1 = a 3x3 area). */
	public static int hazardNpcRadius() { return 1; }

	/** The damaging tornado is this many tiles ahead of its NPC tile (2 on this server), and moves one tile per tick. */
	public static int tornadoLeadTiles() { return 2; }

	/** Tiles the player moves per tick (2 when running). */
	public static int playerStepsPerTick() { return 2; }

	/** Minimum distance searched for a safe tile. */
	public static int searchRadius() { return 3; }

	// Not used for this server; retained because DodgeAttackTask references them.
	public static String projectileIds() { return ""; }
	public static String graphicsObjectIds() { return ""; }
	public static int dangerRadius() { return 0; }
	public static int minRemainingCycles() { return 0; }

	// ---- Attack ----
	public static boolean attackEnabled() { return true; }

	public static String npcIds() { return "762,763"; }

	/** Must be killed before NPC 763 can be damaged. */
	public static int priorityNpcId() { return 762; }

	public static String npcNames() { return ""; }

	public static int attackRange() { return 20; }

	public static int galveksEyeItemId() { return 30591; }

	public static int superiorPotionItemId() { return 30594; }

	/** Minimum ticks between attack clicks. */
	public static int attackCooldown() { return 3; }

	public static boolean skipBusyNpcs() { return true; }

	/** Don't click an attack while a hazard is within 2 tiles. */
	public static boolean pauseAttackNearHazards() { return true; }
}
