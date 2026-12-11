package com.reasonps.plugin.task;

import com.reasonps.plugin.ReasonPSConfig;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.lang.reflect.Method;
import net.runelite.api.Actor;
import net.runelite.api.Client;
import net.runelite.api.CollisionData;
import net.runelite.api.CollisionDataFlag;
import net.runelite.api.GameState;
import net.runelite.api.InventoryID;
import net.runelite.api.ItemComposition;
import net.runelite.api.ItemContainer;
import net.runelite.api.Skill;
import net.runelite.api.GraphicsObject;
import net.runelite.api.MenuAction;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Player;
import net.runelite.api.Prayer;
import net.runelite.api.widgets.Widget;
import net.runelite.api.widgets.WidgetInfo;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.Projectile;
import net.runelite.api.Tile;
import net.runelite.api.TileItem;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.util.Text;

/**
 * Dodges configured projectiles / ground graphics and attacks configured NPCs.
 * Dodging always wins over attacking on a given tick.
 *
 * All client calls happen from tick(), which the plugin invokes from onGameTick
 * (client thread).
 */
public final class DodgeAttackTask implements Task
{
	private static final MenuAction[] NPC_OPTIONS = {
		MenuAction.NPC_FIRST_OPTION,
		MenuAction.NPC_SECOND_OPTION,
		MenuAction.NPC_THIRD_OPTION,
		MenuAction.NPC_FOURTH_OPTION,
		MenuAction.NPC_FIFTH_OPTION,
	};

	private final Client client;
	private final ReasonPSConfig config;
	private final ClientCompat compat;

	private int ticksSinceAttackClick = Integer.MAX_VALUE / 2;
	/** Centres of hazard NPCs seen this tick, used to prefer escape tiles far from them. */
	private final List<WorldPoint> hazardCentres = new ArrayList<>();
	private final Map<Integer, WorldPoint> lastNpcPos = new HashMap<>();
	private final Map<Integer, Integer> lastNpcMoveTick = new HashMap<>();
	private final Map<Integer, Integer> firstNpcMoveTick = new HashMap<>();
	private final Map<Integer, Integer> lastNpcStepX = new HashMap<>();
	private final Map<Integer, Integer> lastNpcStepY = new HashMap<>();
	/** Tile where the tornado's damage is dealt right now (its NPC tile plus the lead), or null. */
	private WorldPoint tornadoCentre;
	/** Where that damaging tile will be next tick. */
	private WorldPoint tornadoNextCentre;
	/** The tornado NPC's own (south-west) tile. */
	private WorldPoint tornadoDisplayLocation;
	/** Centre tile of the tornado NPC's footprint, the base for predictions. */
	private WorldPoint tornadoBase;
	private int tornadoSize = 1;
	private int tornadoExtent = 1;
	private int tornadoStepX;
	/** Last known heading of the tornado; kept while it is paused so its damaging tile stays ahead of it. */
	private int tornadoHeadX;
	private int tornadoHeadY;
	private int lastStaticNoteTick = -1000;
	private int lastTreeNoteTick = -1000;
	private int tornadoStepY;
	private int tornadoTicksRemaining;
	// dodge bookkeeping
	private WorldPoint lastClickTarget;
	private int lastClickSceneX;
	private int lastClickSceneY;
	private int lastClickTick = -100;
	private WorldPoint posAtClick;
	private int stalls;
	private final Map<Long, Integer> failedUntil = new HashMap<>();
	private List<WorldPoint> boundaryCache = Collections.emptyList();
	private int boundaryCacheTick = -1000;
	// looting
	private int lootSlotShift;
	private MenuAction learnedTake;
	private int lastLootEchoTick = -1000;
	private int lastRegionNoteTick = -1000;
	// messages for the plugin to post to the game chat
	private final java.util.ArrayDeque<String> outbox = new java.util.ArrayDeque<>();
	private int tickCounter;
	private int movingHazards;
	private int staticHazards;
	private boolean galveksEyeExpired;
	private boolean superiorPotionExpired;
	private boolean galveksEyeUsedThisCombat;
	private boolean superiorPotionUsedThisCombat;
	private int lastConsumableTick = -100;
	private boolean bossCombatSeen;
	private int bossAbsentTicks;
	private int lootTicksRemaining;
	private int lastLootClickTick = -100;
	private static final int LOOT_ARENA_REGION_ID = 8534;

	public DodgeAttackTask(Client client, ReasonPSConfig config)
	{
		this.client = client;
		this.config = config;
		this.compat = new ClientCompat(client);
	}

	@Override
	public String getName()
	{
		return "Dodge + attack";
	}

	@Override
	public void start()
	{
		ticksSinceAttackClick = Integer.MAX_VALUE / 2;
	}

	@Override
	public void stop()
	{
	}

	/** Short human readable summary of what the task saw / did last tick, shown in the panel. */
	public String getStatus()
	{
		return status;
	}

	public WorldPoint getTornadoCentre()
	{
		return tornadoCentre;
	}

	/** Next message the plugin should show in the game chat, or null. */
	public synchronized String pollMessage()
	{
		return outbox.poll();
	}

	private synchronized void say(String message)
	{
		if (outbox.size() < 10)
		{
			outbox.add(message);
		}
	}

	/** Called when the player manually clicks "Take" on a ground item: copy that exact action. */
	public void learnTake(MenuAction action)
	{
		if (action != null && action != learnedTake)
		{
			learnedTake = action;
			say("[P]Argentavis learned ground item Take = " + action);
		}
	}

	/** Last error thrown by a tick, or null. */
	public String getError()
	{
		return error;
	}

	private volatile String error;

	public WorldPoint getTornadoNextCentre()
	{
		return tornadoNextCentre;
	}

	public int getTornadoExtent()
	{
		return tornadoExtent;
	}

	public int getTornadoTicksRemaining()
	{
		return tornadoTicksRemaining;
	}

	public WorldPoint getTornadoDisplayLocation()
	{
		return tornadoDisplayLocation;
	}

	private volatile String status = "idle";
	private String lastAction = "none yet";
	private int dangerTiles;
	private int matchedNpcs;

	@Override
	public void tick()
	{
		try
		{
			doTick();
		}
		catch (Throwable t)
		{
			status = "ERROR: " + t;
			error = String.valueOf(t);
			logError(t);
		}
	}

	private String lastLoggedError = "";

	private void logError(Throwable t)
	{
		String text = String.valueOf(t);
		if (text.equals(lastLoggedError))
		{
			return;
		}
		lastLoggedError = text;
		t.printStackTrace();
		try (java.io.PrintWriter w = new java.io.PrintWriter(new java.io.FileWriter(
			new java.io.File(System.getProperty("user.home"), "reason-pvm-error.log"), true)))
		{
			w.println("---- " + new java.util.Date());
			t.printStackTrace(w);
		}
		catch (java.io.IOException ignored)
		{
			// logging is best effort
		}
	}

	public void onChatMessage(String message)
	{
		if (message == null) return;
		String lower = Text.removeTags(message).toLowerCase(Locale.ROOT);
		if (lower.contains("nothing interesting happens") && tickCounter - lastLootClickTick <= 6)
		{
			// we sent the wrong menu slot for "Take": try the next one on the next click
			lootSlotShift++;
			lastLootClickTick = -100;
			lastAction = "loot: wrong menu option, trying next slot";
			return;
		}
		boolean expired = lower.contains("wear") || lower.contains("expir") || lower.contains("fade") || lower.contains("ended") || lower.contains("run out") || lower.contains("worn off") || lower.contains("no longer");
		if (!expired) return;
		if (lower.contains("galvek") || lower.contains("eye"))
		{
			galveksEyeExpired = true;
			galveksEyeUsedThisCombat = false;
		}
		if (lower.contains("superior"))
		{
			superiorPotionExpired = true;
			superiorPotionUsedThisCombat = false;
		}
	}

	private void doTick()
	{
		if (client.getGameState() != GameState.LOGGED_IN)
		{
			status = "not logged in";
			return;
		}
		tickCounter++;

		Player me = client.getLocalPlayer();
		if (me == null)
		{
			status = "no local player";
			return;
		}

		if (ticksSinceAttackClick < Integer.MAX_VALUE / 2)
		{
			ticksSinceAttackClick++;
		}

		WorldPoint here = me.getWorldLocation();
		ensureRunning();
		handleConsumables();
		applyProjectilePrayers();
		Set<WorldPoint> danger = collectDanger(here.getPlane());
		dangerTiles = danger.size();
		matchedNpcs = 0;
		status = (config.dodgeEnabled() ? "Dodge active" : "Dodge disabled") + " | " + lastAction;

		// Dodging is re-planned from scratch every tick and always wins over looting/attacking.
		if (config.dodgeEnabled() && tornadoBase != null)
		{
			if (dodge(me, here))
			{
				ticksSinceAttackClick = Integer.MAX_VALUE / 2;
				return;
			}
		}
		else
		{
			lastClickTarget = null;
			stalls = 0;
			failedUntil.clear();
		}

		if (updatePostBossLoot(me))
		{
			return;
		}

		if (config.attackEnabled())
		{
			if (Settings.pauseAttackNearHazards() && hazardNear(here, danger))
			{
				lastAction = "attack held: hazard within 2 tiles";
				return;
			}
			attack(me);
		}
	}

	// ------------------------------------------------------------------
	// Tornado dodging (planned every tick, see DodgePlanner)
	// ------------------------------------------------------------------

	/** Arena boundary objects (the trees), refreshed every few seconds. */
	private List<WorldPoint> boundaryObjects()
	{
		if (tickCounter - boundaryCacheTick >= 30)
		{
			boundaryCache = compat.gameObjectLocations(parseIds(Settings.boundaryObjectIds()));
			boundaryCacheTick = tickCounter;
		}
		return boundaryCache;
	}

	/**
	 * Tiles we can move per tick: 2 when run is on (or about to be switched on this tick),
	 * 1 when it is off. Falls back to the configured value if the client cannot tell us.
	 */
	private int playerSteps()
	{
		int configured = Math.max(1, Settings.playerStepsPerTick());
		int run = compat.varp(RUN_VARP);
		if (run < 0)
		{
			return configured;
		}
		if (run == 1)
		{
			return compat.energy() == 0 ? 1 : configured;
		}
		// run is off: if we just clicked the run orb this tick, the walk click that follows will run
		return lastRunToggleTick == tickCounter ? configured : 1;
	}

	/**
	 * @return true if the tornado is close enough that we are in dodge mode this tick
	 *         (whether we moved or are deliberately holding position)
	 */
	private boolean dodge(Player me, WorldPoint here)
	{
		CollisionData[] maps = compat.collisionMaps();
		LocalPoint playerLocal = me.getLocalLocation();
		LocalPoint baseLocal = LocalPoint.fromWorld(client, tornadoBase);
		int plane = compat.plane();
		if (maps == null || playerLocal == null || baseLocal == null
			|| plane < 0 || plane >= maps.length || maps[plane] == null)
		{
			return false;
		}
		final int[][] flags = maps[plane].getFlags();

		// Arena trees: unwalkable themselves, and the planner keeps clear of them.
		final Set<Long> trees = new HashSet<>();
		final List<int[]> treeScene = new ArrayList<>();
		for (WorldPoint wp : boundaryObjects())
		{
			LocalPoint lp = LocalPoint.fromWorld(client, wp);
			if (lp != null)
			{
				trees.add(DodgePlanner.key(lp.getSceneX(), lp.getSceneY()));
				treeScene.add(new int[]{lp.getSceneX(), lp.getSceneY()});
			}
		}

		// The ring of trees has gaps, so collision alone lets the planner run out through them. A tile
		// counts as inside the arena only if there are trees on all four sides of it (left, right,
		// above, below, each within 2 rows/columns of its row or column). Outside tiles are treated
		// as walls, so we never "escape" past the boundary.
		final int size = 128;
		final int[] rowMin = new int[size];
		final int[] rowMax = new int[size];
		final int[] colMin = new int[size];
		final int[] colMax = new int[size];
		java.util.Arrays.fill(rowMin, Integer.MAX_VALUE);
		java.util.Arrays.fill(colMin, Integer.MAX_VALUE);
		java.util.Arrays.fill(rowMax, Integer.MIN_VALUE);
		java.util.Arrays.fill(colMax, Integer.MIN_VALUE);
		for (int[] t : treeScene)
		{
			for (int d = -2; d <= 2; d++)
			{
				int row = t[1] + d;
				int col = t[0] + d;
				if (row >= 0 && row < size)
				{
					rowMin[row] = Math.min(rowMin[row], t[0]);
					rowMax[row] = Math.max(rowMax[row], t[0]);
				}
				if (col >= 0 && col < size)
				{
					colMin[col] = Math.min(colMin[col], t[1]);
					colMax[col] = Math.max(colMax[col], t[1]);
				}
			}
		}
		final boolean enclosed = treeScene.size() >= 8;
		if (!enclosed && tickCounter - lastTreeNoteTick > 200)
		{
			lastTreeNoteTick = tickCounter;
			say("[P]Argentavis: only " + treeScene.size() + " arena trees found, arena boundary not applied");
		}

		DodgePlanner.Grid grid = new DodgePlanner.Grid()
		{
			private boolean insideArena(int x, int y)
			{
				return !enclosed
					|| (x > rowMin[y] && x < rowMax[y] && y > colMin[x] && y < colMax[x]);
			}

			@Override
			public boolean walkable(int x, int y)
			{
				return x >= 0 && y >= 0 && x < flags.length && y < flags[x].length
					&& x < size && y < size
					&& (flags[x][y] & CollisionDataFlag.BLOCK_MOVEMENT_FULL) == 0
					&& !trees.contains(DodgePlanner.key(x, y))
					&& insideArena(x, y);
			}

			private boolean cardinal(int x, int y, int dx, int dy)
			{
				if (!walkable(x + dx, y + dy))
				{
					return false;
				}
				int entering = dx > 0 ? CollisionDataFlag.BLOCK_MOVEMENT_WEST
					: dx < 0 ? CollisionDataFlag.BLOCK_MOVEMENT_EAST
					: dy > 0 ? CollisionDataFlag.BLOCK_MOVEMENT_SOUTH
					: CollisionDataFlag.BLOCK_MOVEMENT_NORTH;
				int leaving = dx > 0 ? CollisionDataFlag.BLOCK_MOVEMENT_EAST
					: dx < 0 ? CollisionDataFlag.BLOCK_MOVEMENT_WEST
					: dy > 0 ? CollisionDataFlag.BLOCK_MOVEMENT_NORTH
					: CollisionDataFlag.BLOCK_MOVEMENT_SOUTH;
				return (flags[x + dx][y + dy] & entering) == 0 && (flags[x][y] & leaving) == 0;
			}

			@Override
			public boolean canStep(int x, int y, int dx, int dy)
			{
				if (dx == 0 || dy == 0)
				{
					return cardinal(x, y, dx, dy);
				}
				return walkable(x + dx, y + dy)
					&& cardinal(x, y, dx, 0) && cardinal(x + dx, y, 0, dy)
					&& cardinal(x, y, 0, dy) && cardinal(x, y + dy, dx, 0);
			}
		};

		int bx = baseLocal.getSceneX();
		int by = baseLocal.getSceneY();
		List<DodgePlanner.Hazard> hazards = new ArrayList<>();
		hazards.add(DodgePlanner.predict(grid, bx, by, tornadoStepX, tornadoStepY,
			tornadoHeadX, tornadoHeadY, Settings.tornadoLeadTiles(), tornadoExtent));
		if (tornadoStepX == 0 && tornadoStepY == 0)
		{
			// Paused (e.g. sitting on top of us): the damage can be on its own tile as well as ahead of it.
			hazards.add(DodgePlanner.predict(grid, bx, by, 0, 0, 0, 0, 0, tornadoExtent));
		}

		// destinations that recently did not work
		failedUntil.values().removeIf(expiry -> expiry <= tickCounter);
		Set<Long> failed = failedUntil.keySet();

		java.util.function.IntBinaryOperator clearance = (x, y) ->
		{
			int best = 8;
			for (int[] t : treeScene)
			{
				best = Math.min(best, Math.max(Math.abs(x - t[0]), Math.abs(y - t[1])));
			}
			return best;
		};

		int px = playerLocal.getSceneX();
		int py = playerLocal.getSceneY();
		DodgePlanner.Result res = DodgePlanner.plan(grid, px, py, hazards,
			playerSteps(), failed, clearance);

		if (!res.required)
		{
			lastClickTarget = null;
			stalls = 0;
			return false;
		}
		if (res.stay)
		{
			lastAction = "dodge: tornado near, holding position";
			return true;
		}

		// Did our last click get us anywhere? If not, that destination is probably unreachable.
		if (lastClickTarget != null && lastClickTick == tickCounter - 1 && posAtClick != null
			&& here.equals(posAtClick) && !lastClickTarget.equals(here))
		{
			if (++stalls >= 2)
			{
				failedUntil.put(DodgePlanner.key(lastClickSceneX, lastClickSceneY), tickCounter + 6);
				stalls = 0;
				lastAction = "dodge: tile unreachable, picking another";
			}
		}
		else if (posAtClick == null || !here.equals(posAtClick))
		{
			stalls = 0;
		}

		WorldPoint target = WorldPoint.fromScene(client, res.x, res.y, plane);
		if (walkTo(target))
		{
			lastClickTarget = target;
			lastClickSceneX = res.x;
			lastClickSceneY = res.y;
			lastClickTick = tickCounter;
			posAtClick = here;
			lastAction = "dodge -> " + target.getX() + "," + target.getY();
		}
		return true;
	}


	private static final int RUN_VARP = 173;
	private static final int RUN_ORB_WIDGET = (160 << 16) | 27;
	private int lastRunToggleTick = -1000;
	private int lastRunNoteTick = -1000;
	private int runToggleAttempts;

	/** Dodging only works at 2 tiles per tick, so make sure run is switched on (when there is energy). */
	private void ensureRunning()
	{
		if (!config.dodgeEnabled())
		{
			return;
		}
		int run = compat.varp(RUN_VARP);
		if (run < 0)
		{
			return;
		}
		if (run == 1)
		{
			runToggleAttempts = 0;
			return;
		}
		if (compat.energy() == 0 || runToggleAttempts >= 3 || tickCounter - lastRunToggleTick < 4)
		{
			return;
		}
		lastRunToggleTick = tickCounter;
		runToggleAttempts++;
		compat.menuAction(-1, RUN_ORB_WIDGET, MenuAction.CC_OP, 1, -1, "Toggle Run", "");
		if (tickCounter - lastRunNoteTick > 100)
		{
			lastRunNoteTick = tickCounter;
			say("[P]Argentavis: run was off, turning it on");
		}
	}

	private void handleConsumables()
	{
		if (tickCounter - lastConsumableTick < 3) return;

		if (config.useBoosts() && galveksEyeExpired && useInventoryItemById(Settings.galveksEyeItemId())) { galveksEyeExpired = false; galveksEyeUsedThisCombat = true; lastConsumableTick = tickCounter; lastAction = "used Galvek eye after expiry"; return; }
		if (config.useBoosts() && superiorPotionExpired && useInventoryItemById(Settings.superiorPotionItemId())) { superiorPotionExpired = false; superiorPotionUsedThisCombat = true; lastConsumableTick = tickCounter; lastAction = "used Superior potion after expiry"; return; }
		if (config.foodSupport() && client.getBoostedSkillLevel(Skill.HITPOINTS) <= Math.max(1, config.eatAtHitpoints()) && useInventoryItemByAction("Eat", null)) { lastConsumableTick = tickCounter; lastAction = "ate food"; return; }
		if (config.prayerPotionSupport() && client.getBoostedSkillLevel(Skill.PRAYER) <= Math.max(0, config.drinkAtPrayer()) && useInventoryItemByAction("Drink", "prayer")) { lastConsumableTick = tickCounter; lastAction = "drank prayer potion"; }
	}


	/**
	 * After a configured boss has engaged the player and then disappears/dies,
	 * briefly search nearby ground items for entries in the user's loot list.
	 */
	private boolean updatePostBossLoot(Player me)
	{
		if (!config.lootEnabled())
		{
			bossCombatSeen = false;
			bossAbsentTicks = 0;
			lootTicksRemaining = 0;
			return false;
		}

		// Loot configured drops as soon as they appear; do not wait for every
		// configured NPC to despawn (some encounters keep a secondary NPC alive).
		if (tryLootConfiguredItem(me))
		{
			lastAction = "looting configured boss drop";
			return true;
		}

		Set<Integer> bossIds = parseIds(Settings.npcIds());
		Set<String> bossNames = parseNames(Settings.npcNames());
		boolean bossAlive = false;
		for (NPC npc : compat.npcs())
		{
			if (!matches(npc, bossIds, bossNames))
			{
				continue;
			}
			if (!npc.isDead())
			{
				bossAlive = true;
				bossCombatSeen = true;
			}
		}
		if (bossAlive)
		{
			bossAbsentTicks = 0;
			lootTicksRemaining = 0;
			return false;
		}
		if (bossCombatSeen)
		{
			bossAbsentTicks++;
			if (bossAbsentTicks >= 1)
			{
				lootTicksRemaining = 40;
				bossCombatSeen = false;
				bossAbsentTicks = 0;
			}
		}
		if (lootTicksRemaining > 0)
		{
			lootTicksRemaining--;
		}
		return false;
	}

	private boolean tryLootConfiguredItem(Player me)
	{
		Set<Integer> itemIds = parseIds(config.lootItems());
		Set<String> itemNames = parseNames(config.lootItems());
		if ((itemIds.isEmpty() && itemNames.isEmpty())
			|| tickCounter - lastLootClickTick < 2)
		{
			return false;
		}
		if (client.getScene() == null || client.getScene().getTiles() == null)
		{
			return false;
		}
		Tile[][][] planes = client.getScene().getTiles();
		WorldPoint playerLocation = me.getWorldLocation();
		// This loot list is intended for the boss arena only. Restrict both the
		// player and candidate drops to region 8534 (33_86) so nearby items from
		// other areas can never trigger an automated pickup.
		if (playerLocation == null || playerLocation.getRegionID() != LOOT_ARENA_REGION_ID)
		{
			if (playerLocation != null && tickCounter - lastRegionNoteTick > 100)
			{
				lastRegionNoteTick = tickCounter;
				say("[P]Argentavis loot is off: you are in region " + playerLocation.getRegionID()
					+ " but looting only runs in region " + LOOT_ARENA_REGION_ID);
			}
			return false;
		}
		for (Tile[][] planeTiles : planes)
		{
			if (planeTiles == null) continue;
			for (Tile[] row : planeTiles)
			{
				if (row == null) continue;
				for (Tile tile : row)
				{
					if (tile == null || tile.getGroundItems() == null) continue;
					WorldPoint itemLocation = tile.getWorldLocation();
					if (itemLocation == null || itemLocation.getPlane() != playerLocation.getPlane()
						|| itemLocation.getRegionID() != LOOT_ARENA_REGION_ID
						|| playerLocation.distanceTo(itemLocation) > 12) continue;
					for (TileItem item : tile.getGroundItems())
					{
						if (item == null || item.getId() <= 0) continue;
						ItemComposition definition = client.getItemDefinition(item.getId());
						String itemName = definition == null || definition.getName() == null
							? "" : Text.removeTags(definition.getName()).toLowerCase(Locale.ROOT).trim();
						if (!itemIds.contains(item.getId()) && !itemNames.contains(itemName)) continue;
						LocalPoint local = LocalPoint.fromWorld(client, itemLocation);
						if (local == null) continue;
						// "Take" is normally the THIRD ground-item option (slots are
						// null, null, "Take", null, null). The first slot is "Use"/nothing, which is
						// what produced "Nothing interesting happens".
						MenuAction takeAction = lootTakeAction(definition);
						compat.menuAction(local.getSceneX(), local.getSceneY(),
							takeAction, item.getId(), 0,
							"Take", definition == null ? "" : definition.getName());
						if (tickCounter - lastLootEchoTick >= 5)
						{
							lastLootEchoTick = tickCounter;
							say("[P]Argentavis loot click: " + takeAction + " item " + item.getId()
								+ " at " + local.getSceneX() + "," + local.getSceneY()
								+ (learnedTake == null ? " (guessed slot; take one item by hand once to teach it)" : ""));
						}
						lastLootClickTick = tickCounter;
						return true;
					}
				}
			}
		}
		return false;
	}

	private static final MenuAction[] GROUND_OPTIONS = {
		MenuAction.GROUND_ITEM_FIRST_OPTION,
		MenuAction.GROUND_ITEM_SECOND_OPTION,
		MenuAction.GROUND_ITEM_THIRD_OPTION,
		MenuAction.GROUND_ITEM_FOURTH_OPTION,
		MenuAction.GROUND_ITEM_FIFTH_OPTION,
	};

	/**
	 * Menu action for "Take": the slot the item's own ground actions say if we can read them,
	 * otherwise the standard third slot. If the server answers "Nothing interesting happens"
	 * the shift moves on to the next slot, so a non-standard client still ends up right.
	 */
	private MenuAction lootTakeAction(ItemComposition definition)
	{
		if (learnedTake != null)
		{
			return learnedTake;
		}
		int base = 2;
		MenuAction found = groundItemTakeAction(definition);
		if (found != null)
		{
			for (int i = 0; i < GROUND_OPTIONS.length; i++)
			{
				if (GROUND_OPTIONS[i] == found)
				{
					base = i;
				}
			}
		}
		return GROUND_OPTIONS[Math.floorMod(base + lootSlotShift, GROUND_OPTIONS.length)];
	}

	private MenuAction groundItemTakeAction(ItemComposition definition)
	{
		if (definition == null)
		{
			return null;
		}

		MenuAction[] options = {
			MenuAction.GROUND_ITEM_FIRST_OPTION,
			MenuAction.GROUND_ITEM_SECOND_OPTION,
			MenuAction.GROUND_ITEM_THIRD_OPTION,
			MenuAction.GROUND_ITEM_FOURTH_OPTION,
			MenuAction.GROUND_ITEM_FIFTH_OPTION
		};

		// RSPS clients often expose ground actions on an implementation class
		// rather than the RuneLite ItemComposition interface. Search declared
		// methods as well as inherited public methods to find the real Take slot.
		Class<?> rootType = definition.getClass();
		Class<?> type = rootType;
		while (type != null)
		{
			for (Method method : type.getDeclaredMethods())
			{
				String methodName = method.getName().toLowerCase(Locale.ROOT);
				if (!(methodName.equals("getgroundactions") || methodName.equals("getgrounditemactions")
					|| methodName.equals("getgroundoptions")) || method.getParameterCount() != 0)
				{
					continue;
				}
				try
				{
					method.setAccessible(true);
					MenuAction found = menuActionForTake(method.invoke(definition), options);
					if (found != null) return found;
				}
				catch (ReflectiveOperationException | RuntimeException ignored)
				{
					// Try another supported accessor before giving up safely.
				}
			}
			// Some RSPS definitions store the action array in a field instead
			// of exposing an accessor.
			for (java.lang.reflect.Field field : type.getDeclaredFields())
			{
				String fieldName = field.getName().toLowerCase(Locale.ROOT);
				if (!(fieldName.equals("groundactions") || fieldName.equals("grounditemactions")
					|| fieldName.equals("groundoptions"))) continue;
				try
				{
					field.setAccessible(true);
					MenuAction found = menuActionForTake(field.get(definition), options);
					if (found != null) return found;
				}
				catch (ReflectiveOperationException | RuntimeException ignored)
				{
					// Continue looking through the class hierarchy.
				}
			}
			type = type.getSuperclass();
		}

		// Some custom clients expose ground actions on an interface rather than
		// the concrete ItemComposition implementation. Inspect those accessors too.
		for (Class<?> iface : rootType.getInterfaces())
		{
			MenuAction found = groundItemTakeActionFromType(definition, iface, options);
			if (found != null) return found;
		}
		// Last-resort scan of String[] fields: forks sometimes rename the backing
		// ground-action field, but the Take label remains authoritative.
		for (Class<?> current = rootType; current != null; current = current.getSuperclass())
		{
			for (java.lang.reflect.Field field : current.getDeclaredFields())
			{
				try
				{
					field.setAccessible(true);
					MenuAction found = menuActionForTake(field.get(definition), options);
					if (found != null) return found;
				}
				catch (ReflectiveOperationException | RuntimeException ignored)
				{
					// Keep looking for the actual ground action array.
				}
			}
		}
		return null;
	}

	private MenuAction groundItemTakeActionFromType(ItemComposition definition, Class<?> type, MenuAction[] options)
	{
		for (Method method : type.getDeclaredMethods())
		{
			String methodName = method.getName().toLowerCase(Locale.ROOT);
			if (!(methodName.equals("getgroundactions") || methodName.equals("getgrounditemactions")
				|| methodName.equals("getgroundoptions")) || method.getParameterCount() != 0)
			{
				continue;
			}
			try
			{
				method.setAccessible(true);
				MenuAction found = menuActionForTake(method.invoke(definition), options);
				if (found != null) return found;
			}
			catch (ReflectiveOperationException | RuntimeException ignored)
			{
				// Try the next interface accessor.
			}
		}
		for (Class<?> parent : type.getInterfaces())
		{
			MenuAction found = groundItemTakeActionFromType(definition, parent, options);
			if (found != null) return found;
		}
		return null;
	}

	private MenuAction menuActionForTake(Object value, MenuAction[] options)
	{
		List<String> actions = new ArrayList<>();
		if (value instanceof String[])
		{
			Collections.addAll(actions, (String[]) value);
		}
		else if (value instanceof Object[])
		{
			for (Object action : (Object[]) value) actions.add(action == null ? null : action.toString());
		}
		else if (value instanceof Iterable)
		{
			for (Object action : (Iterable<?>) value) actions.add(action == null ? null : action.toString());
		}
		else
		{
			return null;
		}
		for (int i = 0; i < actions.size() && i < options.length; i++)
		{
			if ("Take".equalsIgnoreCase(actions.get(i))) return options[i];
		}
		return null;
	}

	private boolean isInCombat()
	{
		Player me = client.getLocalPlayer();
		if (me == null) return false;
		if (me.getInteracting() instanceof NPC) return true;
		for (NPC npc : compat.npcs())
		{
			if (!npc.isDead() && npc.getInteracting() == me) return true;
		}
		return false;
	}

	private boolean useInventoryItemByAction(String action, String nameContains)
	{
		ItemContainer inventory = client.getItemContainer(InventoryID.INVENTORY);
		Widget inventoryWidget = client.getWidget(WidgetInfo.INVENTORY);
		if (inventory == null || inventoryWidget == null) return false;
		Object[] items = inventory.getItems();
		for (int slot = 0; slot < items.length; slot++)
		{
			Object item = items[slot];
			int itemIdValue = ClientCompat.itemId(item);
			if (item == null || itemIdValue <= 0 || ClientCompat.itemQuantity(item) <= 0) continue;
			ItemComposition def = client.getItemDefinition(itemIdValue);
			if (def == null) continue;
			String name = def.getName() == null ? "" : def.getName().toLowerCase(Locale.ROOT);
			if ("Eat".equalsIgnoreCase(action))
			{
				if (!(name.contains("shark") || name.contains("manta ray") || name.contains("anglerfish"))) continue;
			}
			else if ("Drink".equalsIgnoreCase(action))
			{
				if (!name.contains("prayer potion")) continue;
			}
			else continue;

			// Use the live inventory child widget's actions, not only the cached
			// item definition. On this RSPS the cached options can differ from the
			// actual inventory menu and can send the wrong option (including Drop).
			Widget itemWidget = inventoryWidget.getChild(slot);
			String[] actions = itemWidget == null ? null : itemWidget.getActions();
			if (actions == null) continue;
			for (int i = 0; i < actions.length; i++)
			{
				if (actions[i] != null && actions[i].equalsIgnoreCase(action))
				{
					compat.menuAction(slot, inventoryWidget.getId(), MenuAction.CC_OP,
						i + 1, itemIdValue, actions[i], def.getName());
					return true;
				}
			}
		}
		return false;
	}
	private boolean useInventoryItemById(int itemId)
	{
		if (itemId != Settings.galveksEyeItemId() && itemId != Settings.superiorPotionItemId()) return false;
		ItemContainer inventory = client.getItemContainer(InventoryID.INVENTORY);
		Widget inventoryWidget = client.getWidget(WidgetInfo.INVENTORY);
		if (inventory == null || inventoryWidget == null) return false;
		Object[] items = inventory.getItems();
		for (int slot = 0; slot < items.length; slot++)
		{
			Object item = items[slot];
			if (item == null || ClientCompat.itemId(item) != itemId || ClientCompat.itemQuantity(item) <= 0) continue;
			ItemComposition def = client.getItemDefinition(itemId);
			if (def == null) continue;
			String requiredAction = itemId == Settings.galveksEyeItemId() ? "Look into" : "Drink";
			Widget itemWidget = inventoryWidget.getChild(slot);
			String[] liveActions = itemWidget == null ? null : itemWidget.getActions();
			String[] actions = liveActions != null ? liveActions : def.getInventoryActions();
			if (actions == null) continue;
			for (int i = 0; i < actions.length; i++)
			{
				if (actions[i] != null && actions[i].equalsIgnoreCase(requiredAction))
				{
					compat.menuAction(slot, inventoryWidget.getId(), MenuAction.CC_OP,
						i + 1, itemId, requiredAction, def.getName());
					return true;
				}
			}
		}
		return false;
	}

	private void applyProjectilePrayers()
	{
		boolean incomingDefensiveProjectile = false;
		for (Projectile projectile : compat.projectiles())
		{
			if ((projectile.getId() == 1642 || projectile.getId() == 1607) && projectile.getRemainingCycles() > 0)
			{
				incomingDefensiveProjectile = true;
				break;
			}
		}

		boolean combat = isInCombat();
		boolean lazyFlick = config.prayerMode() == ReasonPSConfig.PrayerMode.LAZY;

		// Defensive prayers are triggered by the confirmed incoming projectile.
		if (config.protectFromMissiles())
		{
			setPrayerForTrigger("protect from missiles", Prayer.PROTECT_FROM_MISSILES,
				incomingDefensiveProjectile, lazyFlick);
		}

		// Offensive prayers use their own trigger: being in combat.
		if (config.rigour())
		{
			setPrayerForTrigger("rigour", Prayer.RIGOUR, combat, lazyFlick);
		}
	}

	private void setPrayerForTrigger(String prayerName, Prayer prayer, boolean triggered,
		boolean lazyFlick)
	{
		boolean active = client.isPrayerActive(prayer);
		if (lazyFlick)
		{
			// When triggered, alternate activation/deactivation each game tick.
			// If the trigger ends, ensure the prayer is left switched off.
			if (!triggered)
			{
				if (active) activatePrayerWidget(prayerName, false);
			}
			else if (active)
			{
				activatePrayerWidget(prayerName, false);
			}
			else
			{
				activatePrayerWidget(prayerName, true);
			}
		}
		else if (triggered && !active)
		{
			activatePrayerWidget(prayerName, true);
		}
	}

	private boolean activatePrayerWidget(String prayerName, boolean activate)
	{
		int firstPrayer = InterfaceID.Prayerbook.PRAYER1;
		int lastPrayer = InterfaceID.Prayerbook.PRAYER30;
		for (int widgetId = firstPrayer; widgetId <= lastPrayer; widgetId++)
		{
			Widget widget = client.getWidget(widgetId);
			if (widget == null)
			{
				continue;
			}
			String name = widget.getName();
			if (name == null || !Text.removeTags(name).toLowerCase(Locale.ROOT).contains(prayerName))
			{
				continue;
			}

			String[] actions = widget.getActions();
			if (actions == null)
			{
				return false;
			}
			for (int i = 0; i < actions.length; i++)
			{
				if (actions[i] != null && actions[i].equalsIgnoreCase(activate ? "Activate" : "Deactivate"))
				{
					int packedId = widget.getId();
					int childId = widget.getIndex();
					// CC_OP expects the full packed widget ID, not just its group ID.
					compat.menuAction(childId, packedId, MenuAction.CC_OP, i + 1,
						-1, actions[i], name);
					return true;
				}
			}
			return false;
		}
		return false;
	}

	// ------------------------------------------------------------------
	// Dodging
	// ------------------------------------------------------------------

	private Set<WorldPoint> collectDanger(int plane)
	{
		hazardCentres.clear();
		movingHazards = 0;
		staticHazards = 0;
		Set<Integer> seenIndices = new HashSet<>();
		Set<Integer> projectileIds = parseIds(Settings.projectileIds());
		Set<Integer> graphicIds = parseIds(Settings.graphicsObjectIds());
		Set<Integer> hazardNpcIds = parseIds(Settings.hazardNpcIds());
		if (projectileIds.isEmpty() && graphicIds.isEmpty() && hazardNpcIds.isEmpty())
		{
			lastNpcPos.clear();
			lastNpcMoveTick.clear();
			firstNpcMoveTick.clear();
			lastNpcStepX.clear();
			lastNpcStepY.clear();
			tornadoCentre = null;
			tornadoDisplayLocation = null;
			tornadoTicksRemaining = 0;
			return Collections.emptySet();
		}

		int radius = Settings.dangerRadius();
		Set<WorldPoint> danger = new HashSet<>();

		if (!projectileIds.isEmpty())
		{
			for (Projectile p : compat.projectiles())
			{
				if (!projectileIds.contains(p.getId()))
				{
					continue;
				}
				if (p.getRemainingCycles() <= Settings.minRemainingCycles())
				{
					continue;
				}
				WorldPoint target = projectileTarget(p);
				if (target != null)
				{
					addArea(danger, target, radius, plane);
				}
			}
		}

		if (!graphicIds.isEmpty())
		{
			for (GraphicsObject go : compat.graphicsObjects())
			{
				if (!graphicIds.contains(go.getId()) || go.finished())
				{
					continue;
				}
				LocalPoint lp = go.getLocation();
				if (lp == null)
				{
					continue;
				}
				WorldPoint wp = graphicsPoint(lp, go.getLevel());
				if (wp != null)
				{
					addArea(danger, wp, radius, plane);
				}
			}
		}

		tornadoCentre = null;
		tornadoNextCentre = null;
		tornadoBase = null;
		tornadoDisplayLocation = null;
		tornadoTicksRemaining = 0;
		tornadoStepX = 0;
		tornadoStepY = 0;
		tornadoHeadX = 0;
		tornadoHeadY = 0;
		if (!hazardNpcIds.isEmpty())
		{
			int npcRadius = Settings.hazardNpcRadius();
			for (NPC npc : compat.npcs())
			{
				if (!hazardNpcIds.contains(npc.getId()) || npc.isDead())
				{
					continue;
				}
				WorldPoint origin = npc.getWorldLocation();
				if (origin == null || origin.getPlane() != plane)
				{
					continue;
				}

				// track movement per NPC index so static copies of the same ID can be ignored
				int idx = npc.getIndex();
				seenIndices.add(idx);
				Integer previousMoveTick = lastNpcMoveTick.get(idx);
				WorldPoint prev = lastNpcPos.put(idx, origin);
				if (prev != null && !prev.equals(origin))
				{
					if (previousMoveTick == null || tickCounter - previousMoveTick > 2)
					{
						firstNpcMoveTick.put(idx, tickCounter);
					}
					lastNpcMoveTick.put(idx, tickCounter);
				}
				Integer firstMovedAt = firstNpcMoveTick.get(idx);
				Integer lastMovedAt = lastNpcMoveTick.get(idx);
				// Static copies of the tornado NPC are not hazards. Once this NPC has
				// demonstrably moved, keep tracking that same live NPC until it
				// despawns. A pause must not make the tornado disappear from dodge
				// decisions while it is still in the arena.
				boolean trackedMovingHazard = lastMovedAt != null;
				if (!trackedMovingHazard)
				{
					staticHazards++;
					Player self = client.getLocalPlayer();
					if (self != null && self.getWorldLocation() != null
						&& self.getWorldLocation().distanceTo2D(origin) <= 1
						&& tickCounter - lastStaticNoteTick > 30)
					{
						lastStaticNoteTick = tickCounter;
						say("[P]Argentavis: an 8921 NPC next to you has never moved, so it is ignored as static (npc index " + idx + ")");
					}
					continue;
				}
				movingHazards++;
				// Count game ticks since this tornado began its current movement sequence.
				int ticksMoving = firstMovedAt == null ? 1 : tickCounter - firstMovedAt + 1;
				tornadoTicksRemaining = Math.max(tornadoTicksRemaining, ticksMoving);

				NPCComposition comp = composition(npc);
				int size = comp == null ? 1 : Math.max(1, comp.getSize());
				tornadoDisplayLocation = origin;
				tornadoSize = size;
				WorldPoint centre = new WorldPoint(origin.getX() + (size - 1) / 2,
					origin.getY() + (size - 1) / 2, plane);
				tornadoBase = centre;
				if (prev != null && !prev.equals(origin))
				{
					lastNpcStepX.put(idx, Integer.compare(origin.getX(), prev.getX()));
					lastNpcStepY.put(idx, Integer.compare(origin.getY(), prev.getY()));
				}
				// Remember the heading for as long as the NPC is tracked: when it pauses (for example right
				// on top of the player) its damaging tile is still ahead of the NPC tile, not on it.
				int headX = lastNpcStepX.getOrDefault(idx, 0);
				int headY = lastNpcStepY.getOrDefault(idx, 0);
				boolean movingNow = tickCounter - lastMovedAt <= 1;
				int lead = Settings.tornadoLeadTiles();
				int extent = npcRadius + (size - 1) / 2;
				tornadoHeadX = headX;
				tornadoHeadY = headY;
				tornadoStepX = movingNow ? headX : 0;
				tornadoStepY = movingNow ? headY : 0;
				tornadoExtent = extent;
				// The damaging tornado sits `lead` tiles ahead of the NPC tile and advances
				// one tile every game tick while it is moving.
				WorldPoint now = new WorldPoint(centre.getX() + headX * lead, centre.getY() + headY * lead, plane);
				WorldPoint next = new WorldPoint(now.getX() + tornadoStepX, now.getY() + tornadoStepY, plane);
				tornadoCentre = now;
				tornadoNextCentre = next;
				hazardCentres.add(now);
				hazardCentres.add(next);
				addArea(danger, now, extent, plane);
				addArea(danger, next, extent, plane);
			}
		}

		// forget NPCs that are gone (indices get reused)
		lastNpcPos.keySet().retainAll(seenIndices);
		lastNpcMoveTick.keySet().retainAll(seenIndices);
		firstNpcMoveTick.keySet().retainAll(seenIndices);
		lastNpcStepX.keySet().retainAll(seenIndices);
		lastNpcStepY.keySet().retainAll(seenIndices);

		return danger;
	}

	private WorldPoint projectileTarget(Projectile p)
	{
		try
		{
			return p.getTargetPoint();
		}
		catch (NoSuchMethodError e)
		{
			LocalPoint lp = p.getTarget();
			return lp == null ? null : WorldPoint.fromLocal(client, lp);
		}
	}

	private WorldPoint graphicsPoint(LocalPoint lp, int level)
	{
		try
		{
			return WorldPoint.fromLocalInstance(client, lp, level);
		}
		catch (NoSuchMethodError e)
		{
			return WorldPoint.fromLocal(client, lp);
		}
	}

	private static NPCComposition composition(NPC npc)
	{
		try
		{
			NPCComposition t = npc.getTransformedComposition();
			if (t != null)
			{
				return t;
			}
		}
		catch (NoSuchMethodError ignored)
		{
			// older clients only have getComposition()
		}
		return npc.getComposition();
	}

	private static void addArea(Set<WorldPoint> out, WorldPoint centre, int radius, int plane)
	{
		if (centre.getPlane() != plane)
		{
			return;
		}
		for (int dx = -radius; dx <= radius; dx++)
		{
			for (int dy = -radius; dy <= radius; dy++)
			{
				out.add(new WorldPoint(centre.getX() + dx, centre.getY() + dy, plane));
			}
		}
	}

	private boolean hazardNear(WorldPoint here, Set<WorldPoint> danger)
	{
		if (danger.isEmpty())
		{
			return false;
		}
		final int reach = 2;
		for (WorldPoint wp : danger)
		{
			if (here.distanceTo2D(wp) <= reach)
			{
				return true;
			}
		}
		return false;
	}

	private static long key(int x, int y)
	{
		return ((long) x << 32) | (y & 0xffffffffL);
	}

	private boolean walkTo(WorldPoint target)
	{
		LocalPoint lp = LocalPoint.fromWorld(client, target);
		if (lp == null)
		{
			return false;
		}
		compat.menuAction(lp.getSceneX(), lp.getSceneY(), MenuAction.WALK, 0, 0, "Walk here", "");
		return true;
	}

	// ------------------------------------------------------------------
	// Attacking
	// ------------------------------------------------------------------

	private void attack(Player me)
	{
		Set<Integer> ids = parseIds(Settings.npcIds());
		Set<String> names = parseNames(Settings.npcNames());
		Set<Integer> hazardIds = parseIds(Settings.hazardNpcIds());
		if (ids.isEmpty() && names.isEmpty())
		{
			return;
		}

		// NPC 762 must die first: while it is alive, NPC 763 is immune.
		boolean priorityTargetAlive = false;
		for (NPC npc : compat.npcs())
		{
			if (!npc.isDead() && npc.getId() == Settings.priorityNpcId())
			{
				priorityTargetAlive = true;
				break;
			}
		}

		Actor current = me.getInteracting();
		if (current instanceof NPC)
		{
			NPC cur = (NPC) current;
			if (!cur.isDead() && matches(cur, ids, names)
				&& (!priorityTargetAlive || cur.getId() == Settings.priorityNpcId()))
			{
				// already fighting something we want
				lastAction = "already fighting " + cur.getName();
				return;
			}
		}

		for (NPC n : compat.npcs())
		{
			if (!n.isDead() && (matches(n, ids, names) || n.getId() == Settings.priorityNpcId()))
			{
				matchedNpcs++;
			}
		}

		if (ticksSinceAttackClick < Settings.attackCooldown())
		{
			return;
		}

		WorldPoint here = me.getWorldLocation();
		NPC best = null;
		int bestDist = Integer.MAX_VALUE;

		for (NPC npc : compat.npcs())
		{
			if (npc.isDead() || hazardIds.contains(npc.getId())
				|| (!matches(npc, ids, names) && npc.getId() != Settings.priorityNpcId())
				|| (priorityTargetAlive && npc.getId() != Settings.priorityNpcId()))
			{
				continue;
			}
			if (Settings.skipBusyNpcs())
			{
				Actor target = npc.getInteracting();
				if (target != null && target != me)
				{
					continue;
				}
			}
			int d = here.distanceTo(npc.getWorldLocation());
			if (d > Math.max(1, Settings.attackRange()) || d >= bestDist)
			{
				continue;
			}
			if (attackAction(npc) == null)
			{
				continue;
			}
			best = npc;
			bestDist = d;
		}

		if (best == null)
		{
			lastAction = "no attackable NPC in range (needs an 'Attack' option)";
			return;
		}

		MenuAction action = attackAction(best);
		String name = best.getName() == null ? "" : best.getName();
		compat.menuAction(0, 0, action, best.getIndex(), -1, "Attack", name);
		ticksSinceAttackClick = 0;
		lastAction = "attack click -> " + name + " idx " + best.getIndex() + " via " + action;
	}

	private static boolean matches(NPC npc, Set<Integer> ids, Set<String> names)
	{
		if (ids.contains(npc.getId()))
		{
			return true;
		}
		String name = npc.getName();
		return name != null && names.contains(Text.removeTags(name).toLowerCase(Locale.ROOT).trim());
	}

	/** Finds which menu slot holds "Attack" for this NPC, or null if it has none. */
	private static MenuAction attackAction(NPC npc)
	{
		NPCComposition comp = composition(npc);
		if (comp == null || comp.getActions() == null)
		{
			return null;
		}
		String[] actions = comp.getActions();
		for (int i = 0; i < actions.length && i < NPC_OPTIONS.length; i++)
		{
			if ("Attack".equalsIgnoreCase(actions[i]))
			{
				return NPC_OPTIONS[i];
			}
		}
		return null;
	}

	// ------------------------------------------------------------------
	// Helpers
	// ------------------------------------------------------------------

	static Set<Integer> parseIds(String csv)
	{
		Set<Integer> out = new HashSet<>();
		if (csv == null)
		{
			return out;
		}
		for (String part : csv.split("[,\\r\\n]+"))
		{
			String t = part.trim();
			if (t.isEmpty())
			{
				continue;
			}
			try
			{
				out.add(Integer.parseInt(t));
			}
			catch (NumberFormatException ignored)
			{
				// skip bad entries instead of breaking the tick
			}
		}
		return out;
	}

	static Set<String> parseNames(String csv)
	{
		Set<String> out = new HashSet<>();
		if (csv == null)
		{
			return out;
		}
		for (String part : csv.split("[,\\r\\n]+"))
		{
			String t = part.trim().toLowerCase(Locale.ROOT);
			if (!t.isEmpty())
			{
				out.add(t);
			}
		}
		return out;
	}
}
