package com.reasonps.plugin.devtools;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.List;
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
