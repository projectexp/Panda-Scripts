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
import net.runelite.api.Item;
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
	private WorldPoint tornadoCentre;
	private WorldPoint tornadoDisplayLocation;
	private int tornadoTicksRemaining;
	private WorldPoint escapeTarget;
	private WorldPoint lastWalkClickTarget;
	private WorldPoint lastEscapeTarget;
	private WorldPoint dodgeAnchor;
	private WorldPoint lastPlayerLocation;
	private int stalledTicks;
	private final Set<WorldPoint> failedEscapeTiles = new HashSet<>();
	private int tickCounter;
	private int lastHitpoints = -1;
	private boolean playerHitSinceLastTick;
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
	private int lastLootWalkTick = -100;
	private WorldPoint lootWalkTarget;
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
			new java.io.File(System.getProperty("user.home"), "reasonps-plugin-error.log"), true)))
		{
			w.println("---- " + new java.util.Date());
			t.printStackTrace(w);
		}
		catch (java.io.IOException ignored)
		{
			// logging is best effort
		}
	}

	public void onPlayerHit()
	{
		playerHitSinceLastTick = true;
	}

	public void onChatMessage(String message)
	{
		if (message == null) return;
		String lower = Text.removeTags(message).toLowerCase(Locale.ROOT);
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
		int currentHitpoints = client.getBoostedSkillLevel(Skill.HITPOINTS);
		boolean tookDamage = playerHitSinceLastTick
			|| (lastHitpoints >= 0 && currentHitpoints < lastHitpoints);
		playerHitSinceLastTick = false;
		lastHitpoints = currentHitpoints;
		handleConsumables();
		applyProjectilePrayers();
		Set<WorldPoint> danger = collectDanger(here.getPlane());
		// If damage lands while the player has not changed tiles, discard the
		// stale walk command and force the dodge planner to issue a fresh route.
		// Restrict this recovery to an active nearby tornado so ordinary combat
		// damage does not cause unnecessary movement.
		boolean damagedWhileStationary = tookDamage && config.dodgeEnabled()
			&& lastPlayerLocation != null && here.equals(lastPlayerLocation)
			&& (danger.contains(here) || anyTornadoWithinThreeTiles(here));
		if (damagedWhileStationary)
		{
			escapeTarget = null;
			lastWalkClickTarget = null;
			stalledTicks = 0;
			failedEscapeTiles.clear();
			lastAction = "damage detected while stationary; forcing dodge";
		}
		// Do not keep following an old escape destination after the tornado (and
		// any other tracked hazard) has expired or disappeared.
		// A tornado that has disappeared/expired must immediately cancel its
		// queued destination. Never keep issuing walk clicks after the hazard ends.
		if (tornadoDisplayLocation == null)
		{
			escapeTarget = null;
			lastWalkClickTarget = null;
			dodgeAnchor = null;
			stalledTicks = 0;
			failedEscapeTiles.clear();
		}
		updatePostBossLoot(me);
		dangerTiles = danger.size();
		matchedNpcs = 0;
		status = (config.dodgeEnabled() ? "Dodge active" : "Dodge disabled") + " | " + lastAction;

		if (config.dodgeEnabled())
		{
			if (escapeTarget != null && here.equals(escapeTarget))
			{
				lastEscapeTarget = escapeTarget;
				escapeTarget = null;
				lastWalkClickTarget = null;
				stalledTicks = 0;
			}
			if (lastPlayerLocation != null && here.equals(lastPlayerLocation) && escapeTarget != null)
			{
				stalledTicks++;
			}
			else if (lastPlayerLocation == null || !here.equals(lastPlayerLocation))
			{
				stalledTicks = 0;
			}
			lastPlayerLocation = here;
			if (escapeTarget != null && stalledTicks >= 3)
			{
				failedEscapeTiles.add(escapeTarget);
				escapeTarget = null;
				lastWalkClickTarget = null;
				stalledTicks = 0;
				lastAction = "path blocked; recalculating escape route";
			}
			// Use the live local-player tile as the decision point. Start moving as soon
			// as the tornado's true tile is three tiles away (including diagonals).
			boolean tornadoTooClose = anyTornadoWithinThreeTiles(here);
			boolean dodgeRequired = tornadoTooClose || danger.contains(here)
				|| (escapeTarget != null && tornadoDisplayLocation != null);
			if (dodgeRequired && dodgeAnchor == null)
			{
				dodgeAnchor = here;
				failedEscapeTiles.clear();
			}
			if (!dodgeRequired) dodgeAnchor = null;
			if (dodgeRequired)
			{
				// Re-plan from the player's live position every game tick. The tornado
				// moves independently, so a destination selected on an earlier tick
				// must never be treated as permanently safe.
				// Keep a still-safe adjacent waypoint instead of changing direction
				// every tick. Replan only when it is reached, blocked, or unsafe.
				List<WorldPoint> boundaryObjects = compat.gameObjectLocations(parseIds(Settings.boundaryObjectIds()));
				WorldPoint nextTarget = isSafeEscapeWaypoint(escapeTarget, here, danger, failedEscapeTiles, boundaryObjects)
					? escapeTarget : findSafeTile(me, danger, failedEscapeTiles, boundaryObjects);
				if (nextTarget != null)
				{
					escapeTarget = nextTarget;
					// Only send a new walk command when the chosen waypoint changes;
					// repeatedly clicking the same tile can reset the client's path.
					if (!nextTarget.equals(lastWalkClickTarget) && walkTo(nextTarget))
					{
						lastWalkClickTarget = nextTarget;
					}
					lastAction = "replanning dodge route";
					ticksSinceAttackClick = Integer.MAX_VALUE / 2;
					return;
				}
				// If the strict safe-tile search fails, don't keep walking toward an
				// obsolete waypoint. Report the lack of a currently safe route.
				escapeTarget = null;
				lastWalkClickTarget = null;
				lastAction = "danger active; no safe route found";
			}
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
	private void updatePostBossLoot(Player me)
	{
		if (!config.lootEnabled())
		{
			bossCombatSeen = false;
			bossAbsentTicks = 0;
			lootTicksRemaining = 0;
			return;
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
			return;
		}
		// Open a bounded post-boss loot window after a configured boss disappears.
		if (bossCombatSeen && lootTicksRemaining <= 0)
		{
			lootTicksRemaining = 40;
			bossCombatSeen = false;
		}
		if (lootTicksRemaining > 0)
		{
			boolean handledLoot = tryLootConfiguredItem(me);
			if (handledLoot)
			{
				lastAction = "looting configured drop";
			}
			// Count down even while walking towards a drop or issuing Take.
			lootTicksRemaining--;
		}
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
		WorldPoint playerLocation = me.getWorldLocation();
		if (playerLocation == null)
		{
			lootWalkTarget = null;
			return false;
		}

		TileItem nearestItem = null;
		WorldPoint nearestLocation = null;
		ItemComposition nearestDefinition = null;
		int nearestDistance = Integer.MAX_VALUE;
		Tile[][][] planes = client.getScene().getTiles();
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
					if (itemLocation == null || itemLocation.getPlane() != playerLocation.getPlane()) continue;
					int distance = playerLocation.distanceTo(itemLocation);
					// Search the whole loaded arena scene; a boss can die more than
					// twelve tiles from the player, and the old radius silently skipped it.
					if (distance >= nearestDistance) continue;
					for (TileItem item : tile.getGroundItems())
					{
						if (item == null || item.getId() <= 0) continue;
						ItemComposition definition = client.getItemDefinition(item.getId());
						String itemName = definition == null || definition.getName() == null
							? "" : Text.removeTags(definition.getName()).toLowerCase(Locale.ROOT).trim();
						// Exact normalized names avoid matching unrelated items whose
						// names merely contain a short configured word.
						boolean nameMatch = itemNames.contains(itemName);
						if (!itemIds.contains(item.getId()) && !nameMatch) continue;
					nearestItem = item;
					nearestLocation = itemLocation;
					nearestDefinition = definition;
					nearestDistance = distance;
					break;
					}
				}
			}
		}
		if (nearestItem == null || nearestLocation == null)
		{
			lootWalkTarget = null;
			return false;
		}

		// A menu action on a distant ground item does not reliably path to it on
		// this RSPS. Walk to the drop first, then issue Take when adjacent.
		if (nearestDistance > 1)
		{
			if (!nearestLocation.equals(lootWalkTarget) || tickCounter - lastLootWalkTick >= 4)
			{
				if (walkTo(nearestLocation))
				{
					lootWalkTarget = nearestLocation;
					lastLootWalkTick = tickCounter;
					lastAction = "approaching " + (nearestDefinition == null ? "configured drop" : nearestDefinition.getName());
				}
			}
			return true;
		}

		LocalPoint local = LocalPoint.fromWorld(client, nearestLocation);
		if (local == null) return false;
		MenuAction takeAction = groundItemTakeAction(nearestDefinition);
		if (takeAction == null)
		{
			// The RSPS reports Take as the third option on clients that do not
			// expose ground-item actions through ItemComposition.
			takeAction = MenuAction.GROUND_ITEM_THIRD_OPTION;
		}
		compat.menuAction(local.getSceneX(), local.getSceneY(),
			takeAction, nearestItem.getId(), 0,
			"Take", nearestDefinition == null ? "" : nearestDefinition.getName());
		lastLootClickTick = tickCounter;
		lootWalkTarget = null;
		lastAction = "taking " + (nearestDefinition == null ? "configured drop" : nearestDefinition.getName());
		return true;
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
		Item[] items = inventory.getItems();
		for (int slot = 0; slot < items.length; slot++)
		{
			Item item = items[slot];
			if (item == null || item.getId() <= 0 || item.getQuantity() <= 0) continue;
			ItemComposition def = client.getItemDefinition(item.getId());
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
						i + 1, item.getId(), actions[i], def.getName());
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
		Item[] items = inventory.getItems();
		for (int slot = 0; slot < items.length; slot++)
		{
			Item item = items[slot];
			if (item == null || item.getId() != itemId || item.getQuantity() <= 0) continue;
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
		tornadoDisplayLocation = null;
		tornadoTicksRemaining = 0;
		int nearestHazardDistance = Integer.MAX_VALUE;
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
				// A configured hazard NPC is dangerous from the moment it appears.
				// Do not wait for a movement sample: that misses the first approach
				// and can leave the player standing in the initial attack lane.
				// Movement samples are used only to predict its next position.
				if (lastMovedAt == null)
				{
					staticHazards++;
				}
				else
				{
					movingHazards++;
				}
				// Count game ticks since this tornado began its current movement sequence.
				int ticksMoving = firstMovedAt == null ? 1 : tickCounter - firstMovedAt + 1;

				NPCComposition comp = composition(npc);
				int size = comp == null ? 1 : Math.max(1, comp.getSize());
				// The true tile is the NPC's southwest/base tile. Keep the visual
				// marker on that tile; use the size-adjusted centre only for prediction.
				WorldPoint centre = new WorldPoint(origin.getX() + (size - 1) / 2,
					origin.getY() + (size - 1) / 2, plane);
				if (prev != null && !prev.equals(origin))
				{
					lastNpcStepX.put(idx, Integer.compare(origin.getX(), prev.getX()));
					lastNpcStepY.put(idx, Integer.compare(origin.getY(), prev.getY()));
				}
				int stepX = lastNpcStepX.getOrDefault(idx, 0);
				int stepY = lastNpcStepY.getOrDefault(idx, 0);
				// Predict only one tile ahead, and only while the last observed step is recent.
				// This avoids stale direction predictions when the tornado pauses or turns.
				boolean directionFresh = lastMovedAt != null && tickCounter - lastMovedAt <= 6;
				// The damaging zone is centred two tiles ahead of the tornado NPC.
				// Preserve the last heading briefly while the NPC pauses between steps.
				WorldPoint projected = directionFresh && (stepX != 0 || stepY != 0)
					? new WorldPoint(centre.getX() + (stepX * 2), centre.getY() + (stepY * 2), plane)
					: centre;
				int distanceToPlayer = chebyshevDistance(client.getLocalPlayer().getWorldLocation(), origin);
				if (distanceToPlayer < nearestHazardDistance)
				{
					nearestHazardDistance = distanceToPlayer;
					tornadoDisplayLocation = origin;
					tornadoCentre = projected;
					tornadoTicksRemaining = ticksMoving;
				}
				hazardCentres.add(centre);
				hazardCentres.add(projected);
				addArea(danger, centre, npcRadius, plane);
				addArea(danger, projected, npcRadius, plane);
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

	/** True when the predicted tornado tile is immediately adjacent to the player (including diagonals). */
	private boolean tornadoWithinOneTile(WorldPoint here)
	{
		return chebyshevDistance(here, tornadoCentre) <= 3;
	}

	private static int chebyshevDistance(WorldPoint a, WorldPoint b)
	{
		if (a == null || b == null || a.getPlane() != b.getPlane())
		{
			return Integer.MAX_VALUE;
		}
		return Math.max(Math.abs(a.getX() - b.getX()), Math.abs(a.getY() - b.getY()));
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

	/**
	 * Breadth first search over walkable tiles (cardinal steps, using the
	 * scene collision map) and returns the closest tile that is not dangerous.
	 */
	/**
	 * Per-tick dodge planner. It deliberately chooses only the next reachable
	 * tile, then recalculates on the next game tick using the live player and
	 * tornado positions. This avoids stale multi-tile destinations.
	 *
	 * The four legal cardinal moves are scored against the tornado's projected
	 * position for the next three ticks. Immediate danger and collision are hard
	 * constraints; future separation and available exits determine the choice.
	 */
	private WorldPoint findSafeTile(Player me, Set<WorldPoint> danger, Set<WorldPoint> failedTiles, List<WorldPoint> boundaryObjects)
	{
		CollisionData[] maps = compat.collisionMaps();
		LocalPoint start = me.getLocalLocation();
		if (maps == null || start == null)
		{
			return null;
		}
		int plane = compat.plane();
		if (plane < 0 || plane >= maps.length || maps[plane] == null)
		{
			return null;
		}
		int[][] flags = maps[plane].getFlags();
		int sx = start.getSceneX();
		int sy = start.getSceneY();
		int minSearchX = sx - 5;
		int maxSearchX = sx + 5;
		int minSearchY = sy - 5;
		int maxSearchY = sy + 5;
		int radius = Math.min(6, Math.max(5,
			Math.max(Settings.searchRadius(), Math.max(Settings.dangerRadius(), Settings.hazardNpcRadius()) + 3)));

		Map<Long, Integer> dist = new HashMap<>();
		Map<Long, WorldPoint> firstSteps = new HashMap<>();
		ArrayDeque<int[]> queue = new ArrayDeque<>();
		dist.put(key(sx, sy), 0);
		queue.add(new int[]{sx, sy});

		int[][] steps = {
			{1, 0, CollisionDataFlag.BLOCK_MOVEMENT_WEST},
			{-1, 0, CollisionDataFlag.BLOCK_MOVEMENT_EAST},
			{0, 1, CollisionDataFlag.BLOCK_MOVEMENT_SOUTH},
			{0, -1, CollisionDataFlag.BLOCK_MOVEMENT_NORTH},
		};

		// Breadth-first search visits reachable tiles in distance order. The
		// first qualifying destination is therefore the nearest safe tile:
		// there is no score, weighting, or preference that can pull the route
		// back and forth between equally ranked tiles.
		while (!queue.isEmpty())
		{
			int[] cur = queue.poll();
			int d = dist.get(key(cur[0], cur[1]));
			if (d >= radius)
			{
				continue;
			}

			for (int[] step : steps)
			{
				int nx = cur[0] + step[0];
				int ny = cur[1] + step[1];
				if (nx < 0 || ny < 0 || nx >= flags.length || ny >= flags[nx].length
					|| nx < minSearchX || nx > maxSearchX || ny < minSearchY || ny > maxSearchY)
				{
					continue;
				}
				long nextKey = key(nx, ny);
				if (dist.containsKey(nextKey))
				{
					continue;
				}
				WorldPoint nextWorld = WorldPoint.fromScene(client, nx, ny, plane);

				// Unsafe means an active damaging tile, a known blocked/failed
				// tile, or a tile occupied by an arena boundary object.
				// Never route through one of these tiles, even if the final
				// destination beyond it would be safe.
				if (failedTiles.contains(nextWorld)
					|| isBoundaryBlocked(nextWorld, boundaryObjects))
				{
					continue;
				}

				int currentBlock = step[0] > 0 ? CollisionDataFlag.BLOCK_MOVEMENT_EAST
					: step[0] < 0 ? CollisionDataFlag.BLOCK_MOVEMENT_WEST
					: step[1] > 0 ? CollisionDataFlag.BLOCK_MOVEMENT_NORTH
					: CollisionDataFlag.BLOCK_MOVEMENT_SOUTH;
				if ((flags[nx][ny] & (CollisionDataFlag.BLOCK_MOVEMENT_FULL | step[2])) != 0
					|| (flags[cur[0]][cur[1]] & currentBlock) != 0)
				{
					continue;
				}

				int nextDistance = d + 1;
				dist.put(nextKey, nextDistance);
				WorldPoint firstStep = d == 0 ? nextWorld : firstSteps.get(key(cur[0], cur[1]));
				firstSteps.put(nextKey, firstStep);

				// A destination must be outside the safety radius of every
				// tracked tornado (true and projected centres), not just the
				// nearest tornado. Intermediate tiles may be outside the actual
				// damage footprint while the player is escaping its edge.
				if (nextDistance <= 5 && !danger.contains(nextWorld)
					&& atLeastThreeFromTornado(nextWorld) && insideBoundary(nextWorld, boundaryObjects))
				{
					return firstStep;
				}

				queue.add(new int[]{nx, ny});
			}
		}
		return null;
	}

	private boolean isSafeEscapeWaypoint(WorldPoint waypoint, WorldPoint player,
		Set<WorldPoint> danger, Set<WorldPoint> failedTiles, List<WorldPoint> boundaryObjects)
	{
		if (waypoint == null || player == null || failedTiles.contains(waypoint)
			|| danger.contains(waypoint) || !atLeastThreeFromTornado(waypoint)
			|| !insideBoundary(waypoint, boundaryObjects))
		{
			return false;
		}
		// Waypoints are deliberately one cardinal step away. Anything else is
		// stale (for example after a teleport or a client-side path interruption).
		int dx = Math.abs(waypoint.getX() - player.getX());
		int dy = Math.abs(waypoint.getY() - player.getY());
		return waypoint.getPlane() == player.getPlane() && dx + dy == 1;
	}

	/** Escape destinations must be at least three tiles from the tornado's current true tile. */
	private boolean atLeastThreeFromTornado(WorldPoint candidate)
	{
		if (candidate == null)
		{
			return true;
		}
		// Every live tornado matters, not just the nearest one used for the
		// overlay. hazardCentres contains each tornado's true centre and its
		// predicted position, so an escape tile cannot be safe from one tornado
		// while placing the player directly beside another.
		for (WorldPoint hazard : hazardCentres)
		{
			if (hazard != null && hazard.getPlane() == candidate.getPlane()
				&& chebyshevDistance(candidate, hazard) < 3)
			{
				return false;
			}
		}
		return true;
	}

	private boolean anyTornadoWithinThreeTiles(WorldPoint player)
	{
		for (WorldPoint hazard : hazardCentres)
		{
			if (hazard != null && hazard.getPlane() == player.getPlane()
				&& chebyshevDistance(player, hazard) <= 3)
			{
				return true;
			}
		}
		return false;
	}

	/**
	 * Keep escape destinations well clear of the configured arena perimeter.
	 * The objects are treated as the actual perimeter rather than relying on
	 * an approximate rectangle, which can fail at corners and irregular edges.
	 */
	private boolean insideBoundary(WorldPoint point, List<WorldPoint> boundaryObjects)
	{
		// Only the tree's occupied footprint is excluded here. The previous
		// one-tile buffer could seal narrow corners and leave no escape route;
		// collision flags still prevent stepping through blocked tree edges.
		return boundaryClearance(point, boundaryObjects) > 0;
	}

	private boolean isBoundaryBlocked(WorldPoint point, List<WorldPoint> boundaryObjects)
	{
		if (point == null || boundaryObjects == null || boundaryObjects.isEmpty())
		{
			return false;
		}
		for (WorldPoint boundary : boundaryObjects)
		{
			if (boundary != null && boundary.getPlane() == point.getPlane()
								&& chebyshevDistance(point, boundary) == 0)
			{
				return true;
			}
		}
		return false;
	}

	private int boundaryClearance(WorldPoint point, List<WorldPoint> boundaryObjects)
	{
		if (boundaryObjects == null || boundaryObjects.isEmpty())
		{
			return 8;
		}
		int nearest = Integer.MAX_VALUE;
		for (WorldPoint boundary : boundaryObjects)
		{
			if (boundary == null || boundary.getPlane() != point.getPlane())
			{
				continue;
			}
			int dx = Math.abs(point.getX() - boundary.getX());
			int dy = Math.abs(point.getY() - boundary.getY());
			nearest = Math.min(nearest, Math.max(dx, dy));
		}
		return nearest == Integer.MAX_VALUE ? 8 : nearest;
	}

	private WorldPoint pickBestEscapeTile(List<WorldPoint> candidates, Set<WorldPoint> failedTiles,
		List<WorldPoint> boundaryObjects, int[][] flags)
	{
		WorldPoint best = null;
		int bestScore = Integer.MIN_VALUE;
		for (WorldPoint candidate : candidates)
		{
			if (failedTiles.contains(candidate))
			{
				continue;
			}

			int hazardDistance = Integer.MAX_VALUE;
			for (WorldPoint hazard : hazardCentres)
			{
				hazardDistance = Math.min(hazardDistance, candidate.distanceTo2D(hazard));
			}
			if (hazardDistance == Integer.MAX_VALUE)
			{
				hazardDistance = 8;
			}

			LocalPoint local = LocalPoint.fromWorld(client, candidate);
			if (local == null)
			{
				continue;
			}
			int x = local.getSceneX();
			int y = local.getSceneY();
			int openNeighbours = 0;
			int[][] neighbours = {
				{1, 0, CollisionDataFlag.BLOCK_MOVEMENT_WEST},
				{-1, 0, CollisionDataFlag.BLOCK_MOVEMENT_EAST},
				{0, 1, CollisionDataFlag.BLOCK_MOVEMENT_SOUTH},
				{0, -1, CollisionDataFlag.BLOCK_MOVEMENT_NORTH}
			};
			for (int[] n : neighbours)
			{
				int nx = x + n[0];
				int ny = y + n[1];
				if (nx >= 0 && ny >= 0 && nx < flags.length && ny < flags[nx].length
					&& (flags[nx][ny] & (CollisionDataFlag.BLOCK_MOVEMENT_FULL | n[2])) == 0)
				{
					openNeighbours++;
				}
			}

			int clearance = boundaryClearance(candidate, boundaryObjects);
			// Keep hazard separation as the main priority, then favour tiles with
			// more room around them. Use only a small, capped forward-progress bonus:
			// an uncapped distance bonus makes the planner swing between opposite
			// sides of the local search area as the tornado moves.
			int progressBonus = lastEscapeTarget == null ? 0
				: Math.min(candidate.distanceTo2D(lastEscapeTarget), 2) * 20;
			int score = hazardDistance * 100 + Math.min(clearance, 12) * 12 + openNeighbours * 4 + progressBonus;
			if (score > bestScore)
			{
				bestScore = score;
				best = candidate;
			}
		}
		return best;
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
