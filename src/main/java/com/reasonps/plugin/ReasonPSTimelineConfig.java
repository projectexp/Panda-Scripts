package com.reasonps.plugin;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup("reasonpstimeline")
public interface ReasonPSTimelineConfig extends Config
{
    @ConfigItem(
        keyName = "recordingEnabled",
        name = "Enable recording",
        description = "Automatically record game ticks, player and NPC positions and animations while this plugin is enabled",
        position = 0
    )
    default boolean recordingEnabled()
    {
        return false;
    }
}
