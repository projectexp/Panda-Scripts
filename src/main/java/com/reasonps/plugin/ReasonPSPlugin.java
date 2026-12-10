package com.reasonps.plugin;

import com.google.inject.Provides;
import com.reasonps.plugin.task.DodgeAttackTask;
import com.reasonps.plugin.task.TaskManager;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.events.GameTick;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.overlay.OverlayManager;

@PluginDescriptor(
	name = "ReasonPS Plugin Starter",
	description = "Auto dodge + auto attack. Use the Run switch in the settings to start and stop.",
	tags = {"reasonps", "starter", "dodge", "attack"},
	enabledByDefault = false
)
public class ReasonPSPlugin extends Plugin
{
	private static final String GROUP = "reasonpspluginstarter";

	@Inject
	private Client client;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private StatusOverlay overlay;

	@Inject
	private ReasonPSConfig config;

	@Inject
	private ConfigManager configManager;

	private final TaskManager taskManager = new TaskManager();
	private volatile DodgeAttackTask activeTask;
	private boolean overlayAdded;

	@Provides
	ReasonPSConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(ReasonPSConfig.class);
	}

	@Override
	protected void startUp()
	{
		overlayVisible(config.showOverlay());
		applyRunning(config.running());
	}

	@Override
	protected void shutDown()
	{
		applyRunning(false);
		overlayVisible(false);
		// leave the switch off so it never starts by itself next time
		if (config.running())
		{
			configManager.setConfiguration(GROUP, "running", false);
		}
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (!GROUP.equals(event.getGroup()))
		{
			return;
		}
		if ("running".equals(event.getKey()))
		{
			applyRunning(config.running());
		}
		else if ("showOverlay".equals(event.getKey()))
		{
			overlayVisible(config.showOverlay());
		}
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		taskManager.tick();
		DodgeAttackTask task = activeTask;
		overlay.update(task != null, task == null ? "" : task.getStatus());
	}

	private void applyRunning(boolean run)
	{
		if (run && activeTask == null)
		{
			DodgeAttackTask task = new DodgeAttackTask(client);
			if (taskManager.start(task))
			{
				activeTask = task;
			}
		}
		else if (!run && activeTask != null)
		{
			taskManager.stop();
			activeTask = null;
			overlay.update(false, "");
		}
	}

	private void overlayVisible(boolean visible)
	{
		try
		{
			if (visible && !overlayAdded)
			{
				overlayManager.add(overlay);
				overlayAdded = true;
			}
			else if (!visible && overlayAdded)
			{
				overlayManager.remove(overlay);
				overlayAdded = false;
			}
		}
		catch (Throwable t)
		{
			// overlay is optional; never let it stop the plugin loading
			t.printStackTrace();
		}
	}
}
