package com.reasonps.plugin;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup("reasonpstimeline")
public interface ReasonPSTimelineConfig extends Config
{
    @ConfigItem(keyName = "showLiveOverlay", name = "Show live debug overlay", description = "Display the shared live diagnostics overlay in the game view, whether or not recording is active.", position = 3)
    default boolean showLiveOverlay() { return true; }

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


    @ConfigItem(keyName = "overlayTick", name = "Overlay: game tick", description = "Show the game tick in recorded video.", position = 10)
    default boolean overlayTick() { return true; }
    @ConfigItem(keyName = "overlayPlayer", name = "Overlay: player", description = "Show player animation and position.", position = 11)
    default boolean overlayPlayer() { return true; }
    @ConfigItem(keyName = "overlayNpcIds", name = "Overlay: NPC IDs", description = "Show NPC IDs and indexes.", position = 12)
    default boolean overlayNpcIds() { return true; }
    @ConfigItem(keyName = "overlayProjectileIds", name = "Overlay: projectile IDs", description = "Show the latest projectile ID.", position = 13)
    default boolean overlayProjectileIds() { return true; }
    @ConfigItem(keyName = "overlayGraphicIds", name = "Overlay: graphic IDs", description = "Show the latest actor graphic ID.", position = 14)
    default boolean overlayGraphicIds() { return true; }
    @ConfigItem(keyName = "overlayCoordinates", name = "Overlay: coordinates", description = "Include world coordinates in the video overlay.", position = 15)
    default boolean overlayCoordinates() { return true; }
    @ConfigItem(keyName = "overlayAnimations", name = "Overlay: animations", description = "Include player and NPC animation IDs in the video overlay.", position = 16)
    default boolean overlayAnimations() { return true; }
    @ConfigItem(keyName = "overlayRecordingIndicator", name = "Overlay: REC indicator", description = "Show a red REC marker in the captured video while recording.", position = 17)
    default boolean overlayRecordingIndicator() { return true; }
}
