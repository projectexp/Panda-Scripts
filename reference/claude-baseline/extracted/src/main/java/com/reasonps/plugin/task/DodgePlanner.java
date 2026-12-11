package com.reasonps.plugin.task;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntBinaryOperator;

/**
 * Picks where to move this tick to stay out of a moving hazard's damage zone.
 *
 * Pure logic with plain int coordinates (any consistent grid), so it has no RuneLite
 * dependency and can be simulated. It is re-run every game tick: nothing is committed
 * to a long route, because the hazard moves every tick.
 *
 * Timing model: a walk click made now is carried out during the next server tick, and
 * the hazard also moves during that tick. So a destination must be safe from the
 * hazard's zone as it will be at offset 1, not where it is drawn right now.
 */
final class DodgePlanner
{
	/** How many future hazard positions are predicted (offsets 0..LOOKAHEAD-1). */
	static final int LOOKAHEAD = 4;

	interface Grid
	{
		/** True if a unit can stand on (x, y). */
		boolean walkable(int x, int y);

		/** True if one step from (x, y) by (dx, dy), each -1..1, is allowed. */
		boolean canStep(int x, int y, int dx, int dy);
	}

	/** Predicted damage zone of one hazard: a square of the given extent around cx[k], cy[k] at offset k. */
	static final class Hazard
	{
		final int[] cx = new int[LOOKAHEAD];
		final int[] cy = new int[LOOKAHEAD];
		final int extent;
		int baseX;
		int baseY;
		int lead;

		Hazard(int extent)
		{
			this.extent = extent;
		}

		/**
		 * Zone centre next tick if the hazard turns and steps straight towards (x, y):
		 * it moves one tile that way, and the zone sits {@code lead} tiles ahead of it.
		 */
		int[] homingCentre(int x, int y)
		{
			int sx = Integer.signum(x - baseX);
			int sy = Integer.signum(y - baseY);
			return new int[]{baseX + sx * (1 + lead), baseY + sy * (1 + lead)};
		}

		boolean homingZone(int x, int y)
		{
			int[] c = homingCentre(x, y);
			return Math.max(Math.abs(x - c[0]), Math.abs(y - c[1])) <= extent;
		}

		int homingGap(int x, int y)
		{
			int[] c = homingCentre(x, y);
			return Math.max(Math.abs(x - c[0]), Math.abs(y - c[1])) - extent;
		}
	}

	static final class Result
	{
		/** True when the player is in (or about to be in) a predicted zone, so we must act. */
		final boolean required;
		final int x;
		final int y;
		/** True when the best option is to stay where we are. */
		final boolean stay;

		Result(boolean required, int x, int y, boolean stay)
		{
			this.required = required;
			this.x = x;
			this.y = y;
			this.stay = stay;
		}
	}

	private DodgePlanner()
	{
	}

	/**
	 * Predicts the zone centre for offsets 0..LOOKAHEAD-1 for a hazard whose base tile is (bx, by)
	 * and which keeps moving by (dx, dy) per tick. {@code lead} is how many tiles ahead of the base
	 * tile the damaging zone sits. The prediction stops at obstacles instead of passing through them.
	 */
	static Hazard predict(Grid grid, int bx, int by, int dx, int dy, int lead, int extent)
	{
		return predict(grid, bx, by, dx, dy, dx, dy, lead, extent);
	}

	/**
	 * Like the above, but the direction the damaging tile sits in ({@code hx, hy}) is separate from the
	 * direction the hazard is moving right now ({@code dx, dy}). A tornado that has stopped (for example
	 * on top of the player) has dx = dy = 0 but its damaging tile is still ahead of its NPC tile.
	 */
	static Hazard predict(Grid grid, int bx, int by, int dx, int dy, int hx, int hy, int lead, int extent)
	{
		Hazard h = new Hazard(extent);
		h.baseX = bx;
		h.baseY = by;
		h.lead = lead;
		int x = bx;
		int y = by;
		// walk out to the "lead" tile first
		for (int i = 0; i < lead; i++)
		{
			if (grid.walkable(x + hx, y + hy))
			{
				x += hx;
				y += hy;
			}
		}
		for (int k = 0; k < LOOKAHEAD; k++)
		{
			h.cx[k] = x;
			h.cy[k] = y;
			if ((dx != 0 || dy != 0) && grid.walkable(x + dx, y + dy))
			{
				x += dx;
				y += dy;
			}
		}
		return h;
	}

	static boolean inZone(Hazard h, int k, int x, int y)
	{
		return Math.max(Math.abs(x - h.cx[k]), Math.abs(y - h.cy[k])) <= h.extent;
	}

	static boolean dangerAt(List<Hazard> hazards, int k, int x, int y)
	{
		for (Hazard h : hazards)
		{
			if (inZone(h, k, x, y))
			{
				return true;
			}
		}
		return false;
	}

	/** True if standing at (x, y) next tick would be inside a hazard that turned straight towards us. */
	static boolean homingDanger(List<Hazard> hazards, int x, int y)
	{
		for (Hazard h : hazards)
		{
			if (h.homingZone(x, y))
			{
				return true;
			}
		}
		return false;
	}

	private static int homingGap(List<Hazard> hazards, int x, int y)
	{
		int best = 99;
		for (Hazard h : hazards)
		{
			best = Math.min(best, h.homingGap(x, y));
		}
		return best;
	}

	/** Distance from (x, y) to the edge of the nearest zone at offset k (negative = inside). */
	private static int gap(List<Hazard> hazards, int k, int x, int y)
	{
		int best = 99;
		for (Hazard h : hazards)
		{
			best = Math.min(best, Math.max(Math.abs(x - h.cx[k]), Math.abs(y - h.cy[k])) - h.extent);
		}
		return best;
	}

	/**
	 * @param failed    destination tiles that recently did not work (key = key(x, y))
	 * @param clearance distance from a tile to the nearest arena boundary (bigger = safer)
	 * @param steps     tiles the player can move per tick (2 when running)
	 */
	static Result plan(Grid grid, int px, int py, List<Hazard> hazards, int steps,
		Set<Long> failed, IntBinaryOperator clearance)
	{
		boolean required = dangerAt(hazards, 0, px, py) || dangerAt(hazards, 1, px, py) || dangerAt(hazards, 2, px, py)
			|| homingDanger(hazards, px, py);
		if (!required)
		{
			return new Result(false, px, py, true);
		}

		List<int[]> reach = reachable(grid, px, py, steps);

		// How long the nearest hazard needs to get anywhere (it moves one tile per tick).
		Map<Long, Integer> hazardDist = new HashMap<>();
		int zoneReach = 0;
		for (Hazard h : hazards)
		{
			zoneReach = Math.max(zoneReach, h.lead + h.extent);
			for (Map.Entry<Long, Integer> e : distances(grid, h.baseX, h.baseY, TERRITORY_DEPTH).entrySet())
			{
				hazardDist.merge(e.getKey(), e.getValue(), Math::min);
			}
		}

		int[] best = null;
		double bestScore = -Double.MAX_VALUE;
		int bestTier = -1;

		for (int[] c : reach)
		{
			int x = c[0];
			int y = c[1];
			int d = c[2];
			if (d > 0 && failed.contains(key(x, y)))
			{
				continue;
			}

			// Hard rule: where we end this coming tick must be outside the hazard's next-tick zone,
			// both if it keeps its heading and (better) if it turns and homes in on that tile.
			boolean keepsHeadingSafe = !dangerAt(hazards, 1, x, y);
			boolean homingSafe = !homingDanger(hazards, x, y);
			int tier = (keepsHeadingSafe ? 1 : 0) + (homingSafe ? 1 : 0) + (keepsHeadingSafe && homingSafe ? 1 : 0);
			int gapH = Math.min(homingGap(hazards, x, y), 6);

			int gap1 = Math.min(gap(hazards, 1, x, y), 6);
			int gap2 = Math.min(gap(hazards, 2, x, y), 6);
			int open = openness(grid, x, y);
			int clear = Math.min(clearance.applyAsInt(x, y), 6);

			// Don't walk into a dead end: from here we must be able to leave the tick-2 zone.
			boolean canLeaveLater = false;
			for (int[] n : reachable(grid, x, y, steps))
			{
				if (!dangerAt(hazards, 2, n[0], n[1]))
				{
					canLeaveLater = true;
					break;
				}
			}

			// Room to run: tiles we can reach before the hazard's zone can. Keeps us out of corners
			// and dead ends and in open space where we can keep out-running it.
			int territory = territory(grid, x, y, steps, hazardDist, zoneReach);

			double score = 8.0 * gap1 + 6.0 * gapH + 5.0 * gap2 + 2.0 * open + 4.0 * clear
				+ 0.5 * Math.min(territory, 120)
				+ (canLeaveLater ? 25 : 0)
				+ 2.0 * d
				- (dangerAt(hazards, 0, x, y) ? 25 : 0)
				- (dangerAt(hazards, 2, x, y) ? 12 : 0);

			boolean better;
			if (best == null)
			{
				better = true;
			}
			else if (tier != bestTier)
			{
				better = tier > bestTier;
			}
			else
			{
				better = score > bestScore;
			}
			if (better)
			{
				best = c;
				bestScore = score;
				bestTier = tier;
			}
		}

		if (best == null)
		{
			return new Result(true, px, py, true);
		}
		return new Result(true, best[0], best[1], best[0] == px && best[1] == py);
	}

	private static final int TERRITORY_DEPTH = 14;

	/** Number of tiles we reach strictly before the hazard's zone could reach them. */
	private static int territory(Grid grid, int x, int y, int steps, Map<Long, Integer> hazardDist, int zoneReach)
	{
		int owned = 0;
		for (Map.Entry<Long, Integer> e : distances(grid, x, y, TERRITORY_DEPTH).entrySet())
		{
			int mine = (e.getValue() + steps - 1) / steps;           // ticks for us (we move `steps` per tick)
			Integer theirs = hazardDist.get(e.getKey());
			int theirTicks = theirs == null ? Integer.MAX_VALUE : Math.max(0, theirs - zoneReach);
			if (mine < theirTicks)
			{
				owned++;
			}
		}
		return owned;
	}

	/** Breadth first walking distances (8 directions) from (sx, sy), up to {@code limit} steps. */
	static Map<Long, Integer> distances(Grid grid, int sx, int sy, int limit)
	{
		Map<Long, Integer> dist = new HashMap<>();
		ArrayDeque<int[]> queue = new ArrayDeque<>();
		dist.put(key(sx, sy), 0);
		queue.add(new int[]{sx, sy});
		while (!queue.isEmpty())
		{
			int[] cur = queue.poll();
			int d = dist.get(key(cur[0], cur[1]));
			if (d >= limit)
			{
				continue;
			}
			for (int dx = -1; dx <= 1; dx++)
			{
				for (int dy = -1; dy <= 1; dy++)
				{
					if (dx == 0 && dy == 0)
					{
						continue;
					}
					int nx = cur[0] + dx;
					int ny = cur[1] + dy;
					if (dist.containsKey(key(nx, ny)) || !grid.walkable(nx, ny) || !grid.canStep(cur[0], cur[1], dx, dy))
					{
						continue;
					}
					dist.put(key(nx, ny), d + 1);
					queue.add(new int[]{nx, ny});
				}
			}
		}
		return dist;
	}

	/** Free tiles within {@code steps} moves (8 directions), including the start tile at distance 0. */
	static List<int[]> reachable(Grid grid, int sx, int sy, int steps)
	{
		List<int[]> out = new ArrayList<>();
		java.util.Map<Long, Integer> dist = new java.util.HashMap<>();
		ArrayDeque<int[]> queue = new ArrayDeque<>();
		dist.put(key(sx, sy), 0);
		queue.add(new int[]{sx, sy});
		while (!queue.isEmpty())
		{
			int[] cur = queue.poll();
			int d = dist.get(key(cur[0], cur[1]));
			out.add(new int[]{cur[0], cur[1], d});
			if (d >= steps)
			{
				continue;
			}
			for (int dx = -1; dx <= 1; dx++)
			{
				for (int dy = -1; dy <= 1; dy++)
				{
					if (dx == 0 && dy == 0)
					{
						continue;
					}
					int nx = cur[0] + dx;
					int ny = cur[1] + dy;
					if (dist.containsKey(key(nx, ny)) || !grid.walkable(nx, ny) || !grid.canStep(cur[0], cur[1], dx, dy))
					{
						continue;
					}
					dist.put(key(nx, ny), d + 1);
					queue.add(new int[]{nx, ny});
				}
			}
		}
		return out;
	}

	/** Number of walkable tiles in the 5x5 square around (x, y); low in corners and dead ends. */
	static int openness(Grid grid, int x, int y)
	{
		int n = 0;
		for (int dx = -2; dx <= 2; dx++)
		{
			for (int dy = -2; dy <= 2; dy++)
			{
				if (grid.walkable(x + dx, y + dy))
				{
					n++;
				}
			}
		}
		return n;
	}

	static long key(int x, int y)
	{
		return ((long) x << 32) | (y & 0xffffffffL);
	}
}
