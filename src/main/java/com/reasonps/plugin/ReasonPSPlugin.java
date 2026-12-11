package com.reasonps.plugin;

import com.google.inject.Provides;
import com.reasonps.plugin.task.DodgeAttackTask;
import com.reasonps.plugin.task.TaskManager;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.HitsplatApplied;
import net.runelite.api.events.ChatMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.overlay.OverlayManager;

@PluginDescriptor(
	name = "[B] Argentavis",
	description = "All-in-one Argentavis PvM support for dodging, boss attacks, prayers, food and combat boosts.",
	tags = {"argentavis", "pvm", "dodge", "combat", "prayer"},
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
	private TimelineRecorder timelineRecorder;

	@Provides
	ReasonPSConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(ReasonPSConfig.class);
	}

	@Override
	protected void startUp()
	{
		timelineRecorder = new TimelineRecorder(client);
		if (config.timelineRecording())
		{
			timelineRecorder.start();
		}
		applyRunning(config.running());
	}

	@Override
	protected void shutDown()
	{
		applyRunning(false);
		if (timelineRecorder != null)
		{
			timelineRecorder.stop();
			timelineRecorder = null;
		}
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
		else if ("timelineRecording".equals(event.getKey()) && timelineRecorder != null)
		{
			if (config.timelineRecording())
			{
				timelineRecorder.start();
			}
			else
			{
				timelineRecorder.stop();
			}
		}
	}

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		if (timelineRecorder != null && timelineRecorder.isRecording() && event.getType() == net.runelite.api.ChatMessageType.GAMEMESSAGE)
		{
			timelineRecorder.recordEvent("chat", event.getMessage());
		}
		DodgeAttackTask task = activeTask;
		if (task != null && event.getType() == net.runelite.api.ChatMessageType.GAMEMESSAGE)
		{
			task.onChatMessage(event.getMessage());
		}
	}

	@Subscribe
	public void onHitsplatApplied(HitsplatApplied event)
	{
		if (timelineRecorder != null && timelineRecorder.isRecording())
		{
			timelineRecorder.recordEvent("hitsplat", event.getActor() == null ? "unknown" : event.getActor().getName());
		}
		DodgeAttackTask task = activeTask;
		if (task != null && event.getActor() == client.getLocalPlayer())
		{
			task.onPlayerHit();
		}
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		if (timelineRecorder != null && timelineRecorder.isRecording())
		{
			timelineRecorder.recordTick();
		}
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
			"<col=ff3333>[Argentavis]</col> <col=ff5555>" + message + "</col>", null));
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
