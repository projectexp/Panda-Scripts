package com.reasonps.plugin.devtools;

import com.google.inject.Provides;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ProjectileMoved;
import net.runelite.api.events.GraphicChanged;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.overlay.OverlayManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@PluginDescriptor(
	name = "[P] Developer Tools",
	description = "Live diagnostic overlay and logging controls for ReasonPVM.",
	tags = {"reasonpvm", "developer", "debug", "diagnostics"},
	enabledByDefault = false
)
public class ReasonPVMDevToolsPlugin extends Plugin
{
	private static final Logger log = LoggerFactory.getLogger(ReasonPVMDevToolsPlugin.class);

	@Inject
	private Client client;

	@Inject
	private ReasonPVMDevToolsConfig config;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private ReasonPVMDevToolsOverlay overlay;

	@Provides
	ReasonPVMDevToolsConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(ReasonPVMDevToolsConfig.class);
	}

	@Override
	protected void startUp()
	{
		overlayManager.add(overlay);
		log.info("[ReasonPVM DevTools] Started");
	}

	@Override
	protected void shutDown()
	{
		overlayManager.remove(overlay);
		log.info("[ReasonPVM DevTools] Stopped");
	}

	@Subscribe
	public void onProjectileMoved(ProjectileMoved event)
	{
		if (!config.showProjectiles() || event.getProjectile() == null)
		{
			return;
		}
		int projectileId = event.getProjectile().getId();
		overlay.onProjectileSpawned(projectileId);
		if (config.verboseLogging())
		{
			log.info("[ReasonPVM DevTools] projectile moved id={}", projectileId);
		}
	}

	@Subscribe
	public void onGraphicChanged(GraphicChanged event)
	{
		if (!config.showGraphics() || event.getActor() == null) return;
		int graphicId = event.getActor().getGraphic();
		overlay.onGraphicChanged(graphicId);
		if (config.verboseLogging())
		{
			log.info("[ReasonPVM DevTools] graphic changed id={} actor={}", graphicId, event.getActor().getName());
		}
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		overlay.onGameTick();
		if (!config.verboseLogging())
		{
			return;
		}

		Player player = client.getLocalPlayer();
		if (player == null)
		{
			log.info("[ReasonPVM DevTools] Tick: player unavailable");
			return;
		}

		WorldPoint point = player.getWorldLocation();
		log.info("[ReasonPVM DevTools] player={} location={} animation={} pose={}",
			player.getName(), point, player.getAnimation(), player.getPoseAnimation());

		if (config.showNpcs())
		{
			for (NPC npc : client.getNpcs())
			{
				if (npc != null)
				{
					log.info("[ReasonPVM DevTools] npc name={} id={} index={} location={} animation={}",
						npc.getName(), npc.getId(), npc.getIndex(), npc.getWorldLocation(), npc.getAnimation());
				}
			}
		}
	}
}
