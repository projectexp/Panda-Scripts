package com.reasonps.plugin;

import com.google.inject.Provides;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.HitsplatApplied;
import net.runelite.api.events.ProjectileMoved;
import net.runelite.api.events.GraphicChanged;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.events.ChatMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.overlay.OverlayManager;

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

    @Inject
    private OverlayManager overlayManager;

    private TimelineDebugOverlay liveOverlay;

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
        liveOverlay = new TimelineDebugOverlay(recorder, config);
        overlayManager.add(liveOverlay);
        applyOverlayOptions();
        if (config.recordingEnabled())
        {
            recorder.start(config.recordVideo(), config.videoFps());
        }
    }

    @Override
    protected void shutDown()
    {
        if (liveOverlay != null)
        {
            overlayManager.remove(liveOverlay);
            liveOverlay = null;
        }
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
                applyOverlayOptions();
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
        if (recorder != null)
        {
            applyOverlayOptions();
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
        if (recorder != null && event.getProjectile() != null)
        {
            recorder.recordProjectile(event.getProjectile().getId());
            if (recorder.isRecording())
            {
                recorder.recordEvent("projectile", "id=" + event.getProjectile().getId()
                    + " x=" + event.getProjectile().getX()
                    + " y=" + event.getProjectile().getY()
                    + " z=" + event.getProjectile().getZ());
            }
        }
    }


    @Subscribe
    public void onGraphicChanged(GraphicChanged event)
    {
        if (recorder != null && event.getActor() != null)
        {
            net.runelite.api.Actor actor = event.getActor();
            int id = actor.getGraphic();
            recorder.recordGraphic(id);
            net.runelite.api.coords.WorldPoint point = actor.getWorldLocation();
            String detail = "id=" + id + " actor=" + actor.getName()
                + " animation=" + actor.getAnimation();
            if (point != null)
            {
                detail += " x=" + point.getX() + " y=" + point.getY() + " plane=" + point.getPlane();
            }
            if (recorder.isRecording()) recorder.recordEvent("graphic", detail);
        }
    }


    private void applyOverlayOptions()
    {
        if (recorder != null)
        {
            recorder.setOverlayOptions(config.overlayTick(), config.overlayPlayer(), config.overlayNpcIds(),
                config.overlayProjectileIds(), config.overlayGraphicIds(), config.overlayCoordinates(), config.overlayAnimations(), config.overlayRecordingIndicator());
        }
    }

    @Subscribe
    public void onMenuOptionClicked(MenuOptionClicked event)
    {
        if (recorder == null || event == null) return;
        String detail = "option=" + event.getMenuOption()
            + " target=" + event.getMenuTarget()
            + " action=" + event.getMenuAction()
            + " id=" + event.getId()
            + " param0=" + event.getParam0()
            + " param1=" + event.getParam1();
        recorder.recordInteraction(detail);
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
