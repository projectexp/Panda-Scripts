package com.reasonps.plugin.devtools;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup("reasonpvmdevtools")
public interface ReasonPVMDevToolsConfig extends Config
{
	@ConfigItem(keyName = "showOverlay", name = "Show debug overlay", description = "Display the live debugging panel in the game view", position = 0)
	default boolean showOverlay() { return true; }

	@ConfigItem(keyName = "showPlayer", name = "Player details", description = "Show your world coordinates, plane, animation and pose animation", position = 1)
	default boolean showPlayer() { return true; }

	@ConfigItem(keyName = "showNpcs", name = "Nearby NPC details", description = "Show nearby NPC names, IDs, indexes, coordinates and animations", position = 2)
	default boolean showNpcs() { return false; }

	@ConfigItem(keyName = "showTick", name = "Game tick counter", description = "Show the number of game ticks since the developer tools plugin started", position = 3)
	default boolean showTick() { return true; }

	@ConfigItem(keyName = "verboseLogging", name = "Verbose debug logging", description = "Write player and NPC diagnostic snapshots to the client log once per game tick", position = 4)
	default boolean verboseLogging() { return false; }

	@ConfigItem(keyName = "npcLimit", name = "NPC display limit", description = "Maximum number of NPCs shown in the debug overlay", position = 5)
	default int npcLimit() { return 8; }

	@ConfigItem(keyName = "showProjectiles", name = "Projectile IDs", description = "Show projectile IDs as they spawn", position = 6)
	default boolean showProjectiles() { return true; }

	@ConfigItem(keyName = "projectileLimit", name = "Projectile history limit", description = "Maximum number of recent projectile spawns shown", position = 7)
	default int projectileLimit() { return 12; }

	@ConfigItem(keyName = "showGraphics", name = "Graphic / spot animation IDs", description = "Show recent actor graphic IDs for visual attack effects", position = 8)
	default boolean showGraphics() { return true; }

	@ConfigItem(keyName = "graphicLimit", name = "Graphic history limit", description = "Maximum recent graphic IDs shown", position = 9)
	default int graphicLimit() { return 10; }
}
