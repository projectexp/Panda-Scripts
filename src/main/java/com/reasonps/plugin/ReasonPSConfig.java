package com.reasonps.plugin;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup("reasonpspluginstarter")
public interface ReasonPSConfig extends Config
{
	@ConfigItem(keyName = "running", name = "Run", description = "Turn auto dodge + attack on or off", position = 0)
	default boolean running()
	{
		return false;
	}

	@ConfigItem(keyName = "showOverlay", name = "Show status overlay", description = "Show what the plugin is seeing/doing in the top left of the game screen", position = 1)
	default boolean showOverlay()
	{
		return true;
	}
}
