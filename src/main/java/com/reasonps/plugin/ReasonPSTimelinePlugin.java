package com.reasonps.plugin;

import com.google.inject.Provides;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.PluginPanel;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.HitsplatApplied;
import net.runelite.api.events.ProjectileMoved;
import net.runelite.api.events.GraphicChanged;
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

    @Inject
    private ClientToolbar clientToolbar;

    private TimelineRecorder recorder;
    private NavigationButton recordingsNavigationButton;

    @Provides
    ReasonPSTimelineConfig provideConfig(ConfigManager configManager)
    {
        return configManager.getConfig(ReasonPSTimelineConfig.class);
    }

    @Override
    protected void startUp()
    {
        recorder = new TimelineRecorder(client);
        addRecordingsShortcut();
        applyOverlayOptions();
        if (config.recordingEnabled())
        {
            recorder.start(config.recordVideo(), config.videoFps());
        }
    }

    @Override
    protected void shutDown()
    {
        if (recordingsNavigationButton != null)
        {
            clientToolbar.removeNavigation(recordingsNavigationButton);
            recordingsNavigationButton = null;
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
        if (recorder != null && recorder.isRecording())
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
        if (recorder != null && recorder.isRecording() && event.getProjectile() != null)
        {
            recorder.recordEvent("projectile", "id=" + event.getProjectile().getId()
                + " x=" + event.getProjectile().getX()
                + " y=" + event.getProjectile().getY()
                + " z=" + event.getProjectile().getZ());
            recorder.recordProjectile(event.getProjectile().getId());
        }
    }


    @Subscribe
    public void onGraphicChanged(GraphicChanged event)
    {
        if (recorder != null && recorder.isRecording() && event.getActor() != null)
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
            recorder.recordEvent("graphic", detail);
        }
    }


    private void addRecordingsShortcut()
    {
        PluginPanel panel = new RecordingsPanel();
        panel.setLayout(new java.awt.BorderLayout(0, 8));
        JLabel title = new JLabel("ReasonPVM Recordings", SwingConstants.CENTER);
        JButton openButton = new JButton("OPEN SAVED RECORDINGS");
        JLabel location = new JLabel("<html><div style='text-align:center'>Open your saved encounter sessions in File Explorer.</div></html>", SwingConstants.CENTER);
        openButton.addActionListener(event -> openRecordingsFolder());
        JPanel content = new JPanel();
        content.setLayout(new javax.swing.BoxLayout(content, javax.swing.BoxLayout.Y_AXIS));
        content.add(title);
        content.add(javax.swing.Box.createVerticalStrut(12));
        content.add(location);
        content.add(javax.swing.Box.createVerticalStrut(12));
        content.add(openButton);
        panel.add(content, BorderLayout.NORTH);

        BufferedImage icon = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D graphics = icon.createGraphics();
        try
        {
            graphics.setColor(new java.awt.Color(137, 157, 170));
            graphics.fillRoundRect(1, 3, 14, 11, 2, 2);
            graphics.setColor(new java.awt.Color(34, 40, 47));
            graphics.fillRect(3, 6, 10, 6);
            graphics.setColor(java.awt.Color.WHITE);
            graphics.fillRect(4, 8, 8, 1);
        }
        finally
        {
            graphics.dispose();
        }

        recordingsNavigationButton = NavigationButton.builder()
            .tooltip("ReasonPVM Saved Recordings")
            .icon(icon)
            .priority(5)
            .panel(panel)
            .build();
        clientToolbar.addNavigation(recordingsNavigationButton);
    }

    private static final class RecordingsPanel extends PluginPanel
    {
    }

    private void openRecordingsFolder()
    {
        Path folder = Paths.get(System.getProperty("user.home"), ".reason", "panda-scripts", "recordings");
        try
        {
            Files.createDirectories(folder);
            if (!Desktop.isDesktopSupported())
            {
                throw new IOException("Windows desktop folder opening is not available on this system.");
            }
            Desktop.getDesktop().open(folder.toFile());
        }
        catch (Exception ex)
        {
            client.addChatMessage(net.runelite.api.ChatMessageType.GAMEMESSAGE, "", 
                "ReasonPVM: Could not open recordings folder: " + ex.getMessage(), null);
        }
    }

    private void applyOverlayOptions()
    {
        if (recorder != null)
        {
            recorder.setOverlayOptions(config.overlayTick(), config.overlayPlayer(), config.overlayNpcIds(),
                config.overlayProjectileIds(), config.overlayGraphicIds(), config.overlayCoordinates(), config.overlayAnimations());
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
