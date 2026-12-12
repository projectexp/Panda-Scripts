package com.reasonps.bandos;

import com.google.inject.Provides;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.events.GameTick;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.overlay.OverlayManager;

@PluginDescriptor(
        name = "[P] Bandos Prayer",
        description = "Auto protection prayers, attack-tick overlay and looting for General Graardor (Bandos GWD).",
        tags = {"bandos", "gwd", "graardor", "prayer", "pvm"}
)
public class BandosPlugin extends Plugin {

    @Inject
    private Client client;

    @Inject
    private BandosConfig config;

    @Inject
    private OverlayManager overlayManager;

    private BandosTask task;
    private BandosOverlay overlay;

    @Provides
    BandosConfig provideConfig(ConfigManager configManager) {
        return configManager.getConfig(BandosConfig.class);
    }

    @Override
    protected void startUp() {
        task = new BandosTask(client, config);
        overlay = new BandosOverlay(client, config, task);
        overlayManager.add(overlay);
    }

    @Override
    protected void shutDown() {
        overlayManager.remove(overlay);
        if (task != null) task.stop();
        task = null;
        overlay = null;
    }

    @Subscribe
    public void onGameTick(GameTick event) {
        if (task != null) task.tick();
    }
}
