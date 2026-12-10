package com.reasonps.plugin;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.List;
import javax.inject.Inject;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;

/** Small on-screen readout of what the task sees and does. */
public class StatusOverlay extends Overlay
{
	private volatile boolean running;
	private volatile String text = "";

	@Inject
	public StatusOverlay()
	{
		setPosition(OverlayPosition.TOP_LEFT);
		setLayer(OverlayLayer.ABOVE_WIDGETS);
	}

	public void update(boolean running, String text)
	{
		this.running = running;
		this.text = text == null ? "" : text;
	}

	@Override
	public Dimension render(Graphics2D g)
	{
		List<String> lines = new ArrayList<>();
		lines.add("ReasonPS: " + (running ? "RUNNING" : "stopped"));
		if (running)
		{
			for (String part : text.split(" \\| "))
			{
				lines.add(part);
			}
		}

		FontMetrics fm = g.getFontMetrics();
		int pad = 4;
		int w = 0;
		for (String l : lines)
		{
			w = Math.max(w, fm.stringWidth(l));
		}
		int lineH = fm.getHeight();
		int h = lineH * lines.size() + pad * 2;
		w += pad * 2;

		g.setColor(new Color(0, 0, 0, 160));
		g.fillRect(0, 0, w, h);

		int y = pad + fm.getAscent();
		for (int i = 0; i < lines.size(); i++)
		{
			String l = lines.get(i);
			g.setColor(i == 0 ? (running ? new Color(102, 187, 106) : new Color(239, 154, 154)) : Color.WHITE);
			g.drawString(l, pad, y);
			y += lineH;
		}
		return new Dimension(w, h);
	}
}
