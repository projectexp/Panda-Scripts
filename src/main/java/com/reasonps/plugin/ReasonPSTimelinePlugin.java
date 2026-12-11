package com.reasonps.plugin;

import com.google.inject.Provides;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.HitsplatApplied;
import net.runelite.api.events.ProjectileMoved;
import net.runelite.api.events.ChatMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;

/**
 * Standalone encounter timeline recorder. It is independent of Argentavis automation.
 */
@PluginDescriptor(
    name = "[P] Timeline Recorder",
    description = "Records tick-synchronised player and NPC data for boss encounter analysis.",
    tags = {"reasonps", "timeline", "recorder", "pvm", "boss"},
    enabledByDefault = false
)
public class ReasonPSTimelinePlugin extends Plugin
{
    private static final String GROUP = "reasonpstimeline";

    @Inject
    private Client client;

    @Inject
    private ReasonPSTimelineConfig config;

    @Inject
    private ConfigManager configManager;

    private TimelineRecorder recorder;

    @Provides
    ReasonPSTimelineConfig provideConfig(ConfigManager configManager)
    {
        return configManager.getConfig(ReasonPSTimelineConfig.class);
    }

    @Override
    protected void startUp()
    {
        recorder = new TimelineRecorder(client);
        if (config.recordingEnabled())
        {
            recorder.start(config.recordVideo(), config.videoFps());
        }
    }

    @Override
    protected void shutDown()
    {
        if (recorder != null)
        {
            recorder.stop();
            recorder = null;
        }
        if (config.recordingEnabled())
        {
            configManager.setConfiguration(GROUP, "recordingEnabled", false);
        }
    }

    @Subscribe
    public void onConfigChanged(ConfigChanged event)
    {
        if (!GROUP.equals(event.getGroup()) || recorder == null)
        {
            return;
        }

        if ("recordingEnabled".equals(event.getKey()))
        {
            if (config.recordingEnabled())
            {
                recorder.start(config.recordVideo(), config.videoFps());
            }
            else
            {
                recorder.stop();
            }
        }
        else if (("recordVideo".equals(event.getKey()) || "videoFps".equals(event.getKey()))
            && recorder.isRecording())
        {
            recorder.stop();
            if (config.recordingEnabled())
            {
                recorder.start(config.recordVideo(), config.videoFps());
            }
        }
    }

    @Subscribe
    public void onGameTick(GameTick event)
    {
        if (recorder != null && recorder.isRecording())
        {
            recorder.recordTick();
        }
    }

    @Subscribe
    public void onChatMessage(ChatMessage event)
    {
        if (recorder != null && recorder.isRecording()
            && event.getType() == net.runelite.api.ChatMessageType.GAMEMESSAGE)
        {
            recorder.recordEvent("chat", event.getMessage());
        }
    }

    @Subscribe
    public void onProjectileMoved(ProjectileMoved event)
    {
        if (recorder != null && recorder.isRecording() && event.getProjectile() != null)
        {
            recorder.recordEvent("projectile", "id=" + event.getProjectile().getId()
                + " x=" + event.getProjectile().getX()
                + " y=" + event.getProjectile().getY()
                + " z=" + event.getProjectile().getZ());
        }
    }

    @Subscribe
    public void onHitsplatApplied(HitsplatApplied event)
    {
        if (recorder != null && recorder.isRecording())
        {
            recorder.recordEvent("hitsplat",
                event.getActor() == null ? "unknown" : event.getActor().getName());
        }
    }
}
