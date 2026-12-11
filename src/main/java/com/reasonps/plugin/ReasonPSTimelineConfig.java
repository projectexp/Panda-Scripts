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

    @ConfigItem(
        keyName = "recordVideo",
        name = "Record client video",
        description = "Capture the visible game client, including enabled developer overlays, alongside tick data",
        position = 1
    )
    default boolean recordVideo()
    {
        return true;
    }

    @ConfigItem(
        keyName = "videoFps",
        name = "Video frame rate",
        description = "Frames captured per second (1 to 10). Higher values use more disk space.",
        position = 2
    )
    default int videoFps()
    {
        return 5;
    }

}
