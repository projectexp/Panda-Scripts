package com.reasonps.plugin;

import com.google.inject.Provides;
import com.reasonps.plugin.task.DodgeAttackTask;
import com.reasonps.plugin.task.TaskManager;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.HitsplatApplied;
import net.runelite.api.events.MenuEntryAdded;
import net.runelite.api.events.ChatMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.overlay.OverlayManager;

@PluginDescriptor(
	name = "Panda Scripts",
	description = "Panda Scripts PvM support for dodging, boss attacks, prayers, food and combat boosts.",
	tags = {"panda-scripts", "argentavis", "pvm", "dodge", "combat", "prayer"},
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

	@Provides
	ReasonPSConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(ReasonPSConfig.class);
	}

	@Override
	protected void startUp()
	{
		applyRunning(config.running());
	}

	@Override
	protected void shutDown()
	{
		applyRunning(false);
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
	}

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		DodgeAttackTask task = activeTask;
		if (task != null && event.getType() == net.runelite.api.ChatMessageType.GAMEMESSAGE)
		{
			task.onChatMessage(event.getMessage());
		}
	}

	@Subscribe
	public void onHitsplatApplied(HitsplatApplied event)
	{
		DodgeAttackTask task = activeTask;
		if (task != null && event.getActor() == client.getLocalPlayer())
		{
			task.onPlayerHit();
		}
	}


	@Subscribe
	public void onMenuEntryAdded(MenuEntryAdded event)
	{
		if (!config.bankMenuDiagnostics())
		{
			return;
		}

		String option = event.getOption();
		if (option == null ||
			(!"Bank".equalsIgnoreCase(option) &&
				!"Collect".equalsIgnoreCase(option) &&
				!"Presets".equalsIgnoreCase(option)))
		{
			return;
		}

		String target = event.getTarget() == null ? "" : event.getTarget();
		String details = "[Panda Scripts bank debug] option=" + option
			+ " target=" + target
			+ " identifier=" + event.getIdentifier()
			+ " actionId=" + event.getType()
			+ " param0=" + event.getActionParam0()
			+ " param1=" + event.getActionParam1();

		client.addChatMessage(net.runelite.api.ChatMessageType.GAMEMESSAGE, "", details, null);
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		taskManager.tick();
		DodgeAttackTask task = activeTask;
		boolean showTimer = task != null && config.dodgeEnabled();
		tornadoOverlay.update(showTimer ? task.getTornadoDisplayLocation() : null,
			showTimer ? task.getTornadoTicksRemaining() : 0);
	}

	private void postChatMessage(String message)
	{
		clientThread.invokeLater(() -> client.addChatMessage(
			net.runelite.api.ChatMessageType.GAMEMESSAGE, "",
			"<col=ff3333>[Panda Scripts]</col> <col=ff5555>" + message + "</col>", null));
	}

	private void applyRunning(boolean run)
	{
		if (run && activeTask == null)
		{
			DodgeAttackTask task = new DodgeAttackTask(client, config);
			if (taskManager.start(task))
			{
				activeTask = task;
				overlayManager.add(tornadoOverlay);
				postChatMessage("Started");
			}
		}
		else if (!run && activeTask != null)
		{
			taskManager.stop();
			activeTask = null;
			tornadoOverlay.update(null, 0);
			overlayManager.remove(tornadoOverlay);
			postChatMessage("Stopped");
		}
	}
}
