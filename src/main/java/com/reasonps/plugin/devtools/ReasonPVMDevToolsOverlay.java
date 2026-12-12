package com.reasonps.plugin.devtools;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.List;
import java.util.ArrayDeque;
import java.util.Deque;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayPosition;

/** Live diagnostic readout for ReasonPVM development and troubleshooting. */
public final class ReasonPVMDevToolsOverlay extends Overlay
{
	private final Client client;
	private final ReasonPVMDevToolsConfig config;
	private long ticks;
	private final Deque<String> recentProjectiles = new ArrayDeque<>();
	private final Deque<String> recentGraphics = new ArrayDeque<>();

	@Inject
	public ReasonPVMDevToolsOverlay(Client client, ReasonPVMDevToolsConfig config)
	{
		this.client = client;
		this.config = config;
		setPosition(OverlayPosition.TOP_LEFT);
	}

	public void onGameTick()
	{
		ticks++;
		expireHistory(recentProjectiles);
		expireHistory(recentGraphics);
	}

	private void expireHistory(Deque<String> history)
	{
		while (!history.isEmpty())
		{
			String entry = history.peekFirst();
			long eventTick = Long.parseLong(entry.substring(0, entry.indexOf(':')));
			if (ticks - eventTick > 5) history.removeFirst();
			else break;
		}
	}

	public void onProjectileSpawned(int projectileId)
	{
		recentProjectiles.addLast(ticks + ":" + projectileId);
		while (recentProjectiles.size() > 30)
		{
			recentProjectiles.removeFirst();
		}
	}

	public void onGraphicChanged(int graphicId)
	{
		if (graphicId < 0) return;
		recentGraphics.addLast(ticks + ":" + graphicId);
		while (recentGraphics.size() > 30) recentGraphics.removeFirst();
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		if (!config.showOverlay())
		{
			return null;
		}

		List<String> lines = new ArrayList<>();
		lines.add("[ReasonPVM Developer Tools]");
		if (config.showTick())
		{
			lines.add("Game ticks: " + ticks);
		}

		Player player = client.getLocalPlayer();
		if (config.showPlayer())
		{
			if (player == null)
			{
				lines.add("Player: unavailable");
			}
			else
			{
				WorldPoint point = player.getWorldLocation();
				lines.add("Player: " + player.getName());
				lines.add("World: " + point.getX() + ", " + point.getY() + ", plane " + point.getPlane());
				lines.add("Animation: " + player.getAnimation() + " | Pose: " + player.getPoseAnimation());
			}
		}

		if (config.showProjectiles())
		{
			lines.add("Projectile IDs (recent):");
			int shown = 0;
			for (java.util.Iterator<String> it = recentProjectiles.descendingIterator(); it.hasNext(); )
			{
				String entry = it.next();
				int separator = entry.indexOf(':');
				long eventTick = Long.parseLong(entry.substring(0, separator));
				int projectileId = Integer.parseInt(entry.substring(separator + 1));
				lines.add("  ID " + projectileId + " (tick " + eventTick + ")");
				if (++shown >= Math.max(1, Math.min(30, config.projectileLimit())))
				{
					break;
				}
			}
			if (shown == 0)
			{
				lines.add("  No recent projectiles");
			}
		}

		if (config.showGraphics())
		{
			lines.add("Graphic / spot animation IDs (recent):");
			int shown = 0;
			for (java.util.Iterator<String> it = recentGraphics.descendingIterator(); it.hasNext(); )
			{
				String entry = it.next();
				int separator = entry.indexOf(':');
				long eventTick = Long.parseLong(entry.substring(0, separator));
				int graphicId = Integer.parseInt(entry.substring(separator + 1));
				lines.add("  ID " + graphicId + " (tick " + eventTick + ")");
				if (++shown >= Math.max(1, Math.min(30, config.graphicLimit()))) break;
			}
			if (shown == 0) lines.add("  No recent graphics");
		}

		if (config.showNpcs())
		{
			int shown = 0;
			for (NPC npc : client.getNpcs())
			{
				if (npc == null || npc.getWorldLocation() == null)
				{
					continue;
				}
				WorldPoint point = npc.getWorldLocation();
				String name = npc.getName() == null ? "?" : npc.getName();
				lines.add("NPC " + name + " [id " + npc.getId() + ", idx " + npc.getIndex() + "]");
				lines.add("  " + point.getX() + ", " + point.getY() + ", p" + point.getPlane()
					+ " | anim " + npc.getAnimation());
				shown++;
				if (shown >= Math.max(1, Math.min(30, config.npcLimit())))
				{
					break;
				}
			}
			if (shown == 0)
			{
				lines.add("NPCs: none in scene");
			}
		}

		Font oldFont = graphics.getFont();
		graphics.setFont(oldFont.deriveFont(Font.PLAIN, 12f));
		int lineHeight = graphics.getFontMetrics().getHeight();
		int width = 0;
		for (String line : lines)
		{
			width = Math.max(width, graphics.getFontMetrics().stringWidth(line));
		}
		int x = 8;
		int y = 25;
		int padding = 7;
		int height = lines.size() * lineHeight + padding * 2;
		graphics.setColor(new Color(0, 0, 0, 175));
		graphics.fillRoundRect(x, y, width + padding * 2, height, 8, 8);
		int baseline = y + padding + graphics.getFontMetrics().getAscent();
		for (int i = 0; i < lines.size(); i++)
		{
			graphics.setColor(i == 0 ? new Color(255, 190, 70) : Color.WHITE);
			graphics.drawString(lines.get(i), x + padding, baseline);
			baseline += lineHeight;
		}
		graphics.setFont(oldFont);
		return null;
	}
}
