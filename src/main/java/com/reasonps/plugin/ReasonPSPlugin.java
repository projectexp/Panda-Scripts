package com.reasonps.plugin;

import com.google.inject.Provides;
import com.reasonps.plugin.task.DodgeAttackTask;
import com.reasonps.plugin.task.TaskManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import javax.inject.Inject;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import net.runelite.api.Client;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ChatMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.PluginPanel;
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
	private ClientToolbar clientToolbar;

	@Inject
	private TornadoOverlay tornadoOverlay;

	private final TaskManager taskManager = new TaskManager();
	private volatile DodgeAttackTask activeTask;
	private ArgentavisPanel panel;
	private NavigationButton navigationButton;

	@Provides
	ReasonPSConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(ReasonPSConfig.class);
	}

	@Override
	protected void startUp()
	{
		panel = new ArgentavisPanel(() -> clientThread.invokeLater(() ->
			configManager.setConfiguration(GROUP, "running", !config.running())));
		navigationButton = NavigationButton.builder()
			.tooltip("Argentavis")
			.icon(createPanelIcon())
			.priority(6)
			.panel(panel)
			.build();
		clientToolbar.addNavigation(navigationButton);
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
		if (navigationButton != null)
		{
			clientToolbar.removeNavigation(navigationButton);
			navigationButton = null;
		}
		panel = null;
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
	public void onGameTick(GameTick event)
	{
		taskManager.tick();
		DodgeAttackTask task = activeTask;
		tornadoOverlay.update(task == null || !config.dodgeEnabled() ? null : task.getTornadoDisplayLocation(),
			task == null || !config.dodgeEnabled() ? 0 : task.getTornadoTicksRemaining());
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
		if (panel != null)
		{
			panel.setRunning(activeTask != null);
		}
	}

	private static BufferedImage createPanelIcon()
	{
		BufferedImage image = new BufferedImage(24, 24, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		try
		{
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setColor(new Color(180, 35, 35));
			g.fillOval(1, 1, 22, 22);
			g.setColor(Color.WHITE);
			g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 16));
			g.drawString("A", 6, 18);
		}
		finally
		{
			g.dispose();
		}
		return image;
	}

	private static final class ArgentavisPanel extends PluginPanel
	{
		private final JButton toggleButton = new JButton("START");
		private final JLabel status = new JLabel("Stopped", SwingConstants.CENTER);

		private ArgentavisPanel(Runnable toggle)
		{
			setLayout(new BorderLayout(0, 12));
			setBorder(BorderFactory.createEmptyBorder(12, 10, 10, 10));
			JLabel heading = new JLabel("ARGENTAVIS", SwingConstants.CENTER);
			heading.setFont(heading.getFont().deriveFont(Font.BOLD, 16f));
			add(heading, BorderLayout.NORTH);

			toggleButton.setPreferredSize(new Dimension(150, 38));
			toggleButton.setFont(toggleButton.getFont().deriveFont(Font.BOLD, 14f));
			toggleButton.addActionListener(e -> toggle.run());

			javax.swing.JPanel controls = new javax.swing.JPanel(new BorderLayout(0, 8));
			controls.add(status, BorderLayout.NORTH);
			controls.add(toggleButton, BorderLayout.CENTER);
			add(controls, BorderLayout.CENTER);
		}

		private void setRunning(boolean running)
		{
			SwingUtilities.invokeLater(() -> {
				toggleButton.setText(running ? "STOP" : "START");
				status.setText(running ? "Running" : "Stopped");
				toggleButton.setToolTipText(running ? "Stop Argentavis" : "Start Argentavis");
			});
		}
	}
}
