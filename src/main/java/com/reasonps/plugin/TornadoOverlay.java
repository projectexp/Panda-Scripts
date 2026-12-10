package com.reasonps.plugin;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.api.Perspective;
import net.runelite.api.Point;

/** Shows the remaining tick estimate on the actual tornado NPC. */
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
		if (centreLocal != null)
		{
			Point text = Perspective.getCanvasTextLocation(client, graphics, centreLocal, "Tornado: " + String.format("%02d:%02d", ((remaining * 600 + 999) / 1000) / 60, ((remaining * 600 + 999) / 1000) % 60), 0);
			if (text != null)
			{
				String label = "Tornado: " + String.format("%02d:%02d", (remaining * 600) / 1000, ((remaining * 600) / 10) % 100);
				graphics.setColor(new Color(0, 0, 0, 190));
				graphics.fillRoundRect(text.getX() - 4, text.getY() - graphics.getFontMetrics().getAscent(),
					graphics.getFontMetrics().stringWidth(label) + 8, graphics.getFontMetrics().getHeight(), 4, 4);
				graphics.setColor(Color.WHITE);
				graphics.drawString(label, text.getX(), text.getY());
			}
		}
		return null;
	}
}
