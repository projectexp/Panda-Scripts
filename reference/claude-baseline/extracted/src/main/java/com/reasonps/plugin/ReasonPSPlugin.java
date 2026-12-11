package com.reasonps.plugin;

import com.google.inject.Provides;
import com.reasonps.plugin.task.DodgeAttackTask;
import com.reasonps.plugin.task.TaskManager;
import javax.inject.Inject;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.overlay.OverlayManager;

@PluginDescriptor(
	name = "[P]Argentavis",
	description = "Argentavis automation: tornado dodging, attacking, prayers, consumables and looting. Use Start / Stop in the settings.",
	tags = {"reasonps", "pvm", "dodge", "attack", "loot"},
	enabledByDefault = false
)
public class ReasonPSPlugin extends Plugin
{
	private static final String GROUP = "argentavis";

	@Inject
	private Client client;

	@Inject
	private ReasonPSConfig config;

	@Inject
	private ConfigManager configManager;

	@Inject
	private ClientThread clientThread;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private TornadoOverlay tornadoOverlay;

	private final TaskManager taskManager = new TaskManager();
	private volatile DodgeAttackTask activeTask;
	private String lastReportedError;

	@Provides
	ReasonPSConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(ReasonPSConfig.class);
	}

	@Override
	protected void startUp()
	{
		try
		{
			overlayManager.add(tornadoOverlay);
		}
		catch (Throwable t)
		{
			t.printStackTrace();
		}
		applyRunning(config.running());
	}

	@Override
	protected void shutDown()
	{
		applyRunning(false);
		try
		{
			overlayManager.remove(tornadoOverlay);
		}
		catch (Throwable t)
		{
			t.printStackTrace();
		}
		tornadoOverlay.update(null, null, 0, 1);
		// leave the switch off so it never starts by itself next time
		if (config.running())
		{
			configManager.setConfiguration(GROUP, "running", false);
		}
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (GROUP.equals(event.getGroup()) && "running".equals(event.getKey()))
		{
			applyRunning(config.running());
		}
	}

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		DodgeAttackTask task = activeTask;
		if (task != null && event.getMessage() != null)
		{
			task.onChatMessage(event.getMessage());
		}
	}

	@Subscribe
	public void onMenuOptionClicked(MenuOptionClicked event)
	{
		DodgeAttackTask task = activeTask;
		String option = event.getMenuOption();
		if (task != null && option != null && "Take".equalsIgnoreCase(option.trim()))
		{
			String type = String.valueOf(event.getMenuAction());
			if (type.startsWith("GROUND_ITEM_"))
			{
				task.learnTake(event.getMenuAction());
			}
		}
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		taskManager.tick();
		DodgeAttackTask task = activeTask;
		if (task == null)
		{
			tornadoOverlay.update(null, null, 0, 1);
			return;
		}
		tornadoOverlay.update(task.getTornadoCentre(), task.getTornadoNextCentre(),
			task.getTornadoTicksRemaining(), task.getTornadoExtent());

		String message;
		while ((message = task.pollMessage()) != null)
		{
			postChatMessage(message);
		}

		String error = task.getError();
		if (error != null && !error.equals(lastReportedError))
		{
			lastReportedError = error;
			postChatMessage("[P]Argentavis error: " + error);
		}
	}

	private void applyRunning(boolean run)
	{
		if (run && activeTask == null)
		{
			DodgeAttackTask task = new DodgeAttackTask(client, config);
			if (taskManager.start(task))
			{
				activeTask = task;
				lastReportedError = null;
				postChatMessage("[P]Argentavis started.");
			}
		}
		else if (!run && activeTask != null)
		{
			taskManager.stop();
			activeTask = null;
			postChatMessage("[P]Argentavis stopped.");
		}
	}

	private void postChatMessage(String message)
	{
		clientThread.invoke(() ->
		{
			try
			{
				client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", message, null);
			}
			catch (Throwable ignored)
			{
				// chat feedback is optional
			}
		});
	}
}
