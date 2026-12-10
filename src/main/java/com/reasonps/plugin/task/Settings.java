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

	/** Same-ID NPCs that never move are ignored. */
	public static boolean onlyMovingHazards() { return true; }

	/** Once seen moving it stays a hazard until still for this many ticks (or despawns). */
	public static int hazardForgetTicks() { return 100; }

	/** Extra tiles around the hazard NPC that count as dangerous. */
	public static int hazardNpcRadius() { return 2; }

	/** Minimum distance searched for a safe tile (auto-widens to fit the danger zone). */
	public static int searchRadius() { return 3; }

	// not used for this server, left empty
	public static String projectileIds() { return ""; }
	public static String graphicsObjectIds() { return ""; }
	public static int dangerRadius() { return 0; }
	public static int minRemainingCycles() { return 0; }

	// ---- Attack ----
	public static boolean attackEnabled() { return true; }

	public static String npcIds() { return "762,763"; }

	public static String npcNames() { return ""; }

	public static int attackRange() { return 8; }

	/** Minimum ticks between attack clicks. */
	public static int attackCooldown() { return 3; }

	public static boolean skipBusyNpcs() { return true; }

	/** Don't click an attack while a hazard is within 2 tiles. */
	public static boolean pauseAttackNearHazards() { return true; }
}
