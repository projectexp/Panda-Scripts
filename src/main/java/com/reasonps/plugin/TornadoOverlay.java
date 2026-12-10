package com.reasonps.plugin;

import com.reasonps.plugin.task.DodgeAttackTask;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Polygon;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.api.Perspective;

/** Shows only the active tornado danger footprint and its remaining tick estimate. */
public final class TornadoOverlay extends Overlay
{
	private final Client client;
	private final DodgeAttackTask task;

	@Inject
	public TornadoOverlay(Client client, DodgeAttackTask task)
	{
		this.client = client;
		this.task = task;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ABOVE_SCENE);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		WorldPoint centre = task.getTornadoCentre();
		int remaining = task.getTornadoTicksRemaining();
		if (centre == null || remaining <= 0 || client.getLocalPlayer() == null
			|| centre.getPlane() != client.getPlane())
		{
			return null;
		}

		graphics.setStroke(new BasicStroke(2f));
		for (int dx = -3; dx <= 3; dx++)
		{
			for (int dy = -3; dy <= 3; dy++)
			{
				WorldPoint tile = new WorldPoint(centre.getX() + dx, centre.getY() + dy, centre.getPlane());
				LocalPoint local = LocalPoint.fromWorld(client, tile);
				if (local == null)
				{
					continue;
				}
				Polygon poly = Perspective.getCanvasTilePoly(client, local);
				if (poly == null)
				{
					continue;
				}
				graphics.setColor(new Color(220, 45, 45, 35));
				graphics.fillPolygon(poly);
				graphics.setColor(new Color(255, 85, 65, 190));
				graphics.drawPolygon(poly);
			}
		}

		LocalPoint centreLocal = LocalPoint.fromWorld(client, centre);
		if (centreLocal != null)
		{
			java.awt.Point text = Perspective.getCanvasTextLocation(client, graphics, centreLocal, "Tornado: " + remaining + " ticks", 0);
			if (text != null)
			{
				String label = "Tornado: " + remaining + " ticks";
				graphics.setColor(new Color(0, 0, 0, 190));
				graphics.fillRoundRect(text.x - 4, text.y - graphics.getFontMetrics().getAscent(),
					graphics.getFontMetrics().stringWidth(label) + 8, graphics.getFontMetrics().getHeight(), 4, 4);
				graphics.setColor(Color.WHITE);
				graphics.drawString(label, text.x, text.y);
			}
		}
		return null;
	}
}
