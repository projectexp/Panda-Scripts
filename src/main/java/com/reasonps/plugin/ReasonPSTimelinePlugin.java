package com.reasonps.plugin;

import com.google.inject.Provides;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.GameObjectSpawned;
import net.runelite.api.events.GameObjectDespawned;
import net.runelite.api.events.GroundObjectSpawned;
import net.runelite.api.events.GroundObjectDespawned;
import net.runelite.api.events.WallObjectSpawned;
import net.runelite.api.events.WallObjectDespawned;
import net.runelite.api.events.DecorativeObjectSpawned;
import net.runelite.api.events.DecorativeObjectDespawned;
import net.runelite.api.events.ItemSpawned;
import net.runelite.api.events.ItemDespawned;
import net.runelite.api.events.GraphicsObjectCreated;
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
    name = "[P] Live Debugging",
    description = "Shared live developer diagnostics, encounter recording and replay tools.",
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
    public void onGameObjectSpawned(GameObjectSpawned event)
    {
        if (recorder != null && event.getGameObject() != null)
            recorder.recordWorldObject("game_object", "spawned", event.getGameObject().getId(), event.getGameObject().getWorldLocation());
    }

    @Subscribe
    public void onGameObjectDespawned(GameObjectDespawned event)
    {
        if (recorder != null && event.getGameObject() != null)
            recorder.recordWorldObject("game_object", "despawned", event.getGameObject().getId(), event.getGameObject().getWorldLocation());
    }

    @Subscribe
    public void onGroundObjectSpawned(GroundObjectSpawned event)
    {
        if (recorder != null && event.getGroundObject() != null)
            recorder.recordWorldObject("ground_object", "spawned", event.getGroundObject().getId(), event.getGroundObject().getWorldLocation());
    }

    @Subscribe
    public void onGroundObjectDespawned(GroundObjectDespawned event)
    {
        if (recorder != null && event.getGroundObject() != null)
            recorder.recordWorldObject("ground_object", "despawned", event.getGroundObject().getId(), event.getGroundObject().getWorldLocation());
    }

    @Subscribe
    public void onWallObjectSpawned(WallObjectSpawned event)
    {
        if (recorder != null && event.getWallObject() != null)
            recorder.recordWorldObject("wall_object", "spawned", event.getWallObject().getId(), event.getWallObject().getWorldLocation());
    }

    @Subscribe
    public void onWallObjectDespawned(WallObjectDespawned event)
    {
        if (recorder != null && event.getWallObject() != null)
            recorder.recordWorldObject("wall_object", "despawned", event.getWallObject().getId(), event.getWallObject().getWorldLocation());
    }

    @Subscribe
    public void onDecorativeObjectSpawned(DecorativeObjectSpawned event)
    {
        if (recorder != null && event.getDecorativeObject() != null)
            recorder.recordWorldObject("decorative_object", "spawned", event.getDecorativeObject().getId(), event.getDecorativeObject().getWorldLocation());
    }

    @Subscribe
    public void onDecorativeObjectDespawned(DecorativeObjectDespawned event)
    {
        if (recorder != null && event.getDecorativeObject() != null)
            recorder.recordWorldObject("decorative_object", "despawned", event.getDecorativeObject().getId(), event.getDecorativeObject().getWorldLocation());
    }

    @Subscribe
    public void onItemSpawned(ItemSpawned event)
    {
        if (recorder != null && event.getItem() != null)
            recorder.recordWorldObject("ground_item", "spawned", event.getItem().getId(), event.getTile() == null ? null : event.getTile().getWorldLocation());
    }

    @Subscribe
    public void onItemDespawned(ItemDespawned event)
    {
        if (recorder != null && event.getItem() != null)
            recorder.recordWorldObject("ground_item", "despawned", event.getItem().getId(), event.getTile() == null ? null : event.getTile().getWorldLocation());
    }

    @Subscribe
    public void onGraphicsObjectCreated(GraphicsObjectCreated event)
    {
        if (recorder != null && event.getGraphicsObject() != null)
        {
            recorder.recordGraphic(event.getGraphicsObject().getId());
            recorder.recordGraphicsObject(event.getGraphicsObject().getId());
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
