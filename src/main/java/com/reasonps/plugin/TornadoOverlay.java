package com.reasonps.plugin;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Polygon;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.Perspective;
import net.runelite.api.Point;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;

/** Highlights the tornado's true tile and displays its remaining tick count. */
public final class TornadoOverlay extends Overlay
{
	private final Client client;
	private WorldPoint centre;
	private int remaining;

	@Inject
	public TornadoOverlay(Client client)
	{
		this.client = client;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ABOVE_SCENE);
	}

	public void update(WorldPoint centre, int remaining)
	{
		this.centre = centre;
		this.remaining = remaining;
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		if (centre == null || remaining <= 0 || client.getLocalPlayer() == null
			|| centre.getPlane() != client.getPlane())
		{
			return null;
		}

		LocalPoint centreLocal = LocalPoint.fromWorld(client, centre);
		if (centreLocal == null)
		{
			return null;
		}

		// The NPC world location is its true tile. Outline and lightly fill it.
		Polygon tile = Perspective.getCanvasTilePoly(client, centreLocal);
		if (tile != null)
		{
			graphics.setColor(new Color(255, 70, 70, 55));
			graphics.fillPolygon(tile);
			graphics.setColor(new Color(255, 90, 90, 220));
			graphics.drawPolygon(tile);
		}

		String label = Integer.toString(remaining);
		Point text = Perspective.getCanvasTextLocation(client, graphics, centreLocal, label, 0);
		if (text != null)
		{
			graphics.setColor(new Color(0, 0, 0, 190));
			graphics.fillRoundRect(text.getX() - 4, text.getY() - graphics.getFontMetrics().getAscent(),
				graphics.getFontMetrics().stringWidth(label) + 8, graphics.getFontMetrics().getHeight(), 4, 4);
			graphics.setColor(Color.WHITE);
			graphics.drawString(label, text.getX(), text.getY());
		}
		return null;
	}
}
