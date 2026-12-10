package com.reasonps.plugin.task;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Array;
import java.util.Set;
import net.runelite.api.coords.WorldPoint;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import net.runelite.api.Client;
import net.runelite.api.CollisionData;
import net.runelite.api.GraphicsObject;
import net.runelite.api.MenuAction;
import net.runelite.api.NPC;
import net.runelite.api.Projectile;

/**
 * Calls Client methods by name so the plugin keeps working on forks where return
 * types or signatures differ slightly from upstream RuneLite.
 */
final class ClientCompat
{
	private final Client client;

	ClientCompat(Client client)
	{
		this.client = client;
	}

	@SuppressWarnings("unchecked")
	private <T> List<T> list(String name)
	{
		Object result = call(name, 0);
		if (result == null)
		{
			return Collections.emptyList();
		}
		List<T> out = new ArrayList<>();
		if (result instanceof Iterable)
		{
			for (Object o : (Iterable<Object>) result)
			{
				out.add((T) o);
			}
		}
		else if (result instanceof Object[])
		{
			for (Object o : Arrays.asList((Object[]) result))
			{
				out.add((T) o);
			}
		}
		return out;
	}

	List<Projectile> projectiles()
	{
		return list("getProjectiles");
	}

	List<GraphicsObject> graphicsObjects()
	{
		return list("getGraphicsObjects");
	}

	List<NPC> npcs()
	{
		return list("getNpcs");
	}

	CollisionData[] collisionMaps()
	{
		return (CollisionData[]) call("getCollisionMaps", 0);
	}

	/** Returns world locations for matching scene game objects, using reflection for client-fork compatibility. */
	List<WorldPoint> gameObjectLocations(Set<Integer> ids)
	{
		if (ids == null || ids.isEmpty()) return Collections.emptyList();
		List<WorldPoint> out = new ArrayList<>();
		try
		{
			Object scene = client.getClass().getMethod("getScene").invoke(client);
			if (scene == null) return out;
			Object tiles = scene.getClass().getMethod("getTiles").invoke(scene);
			collectTiles(tiles, ids, out);
		}
		catch (ReflectiveOperationException ignored)
		{
			// A fork without the standard scene tile API simply falls back to the 7x7 local limit.
		}
		return out;
	}

	private void collectTiles(Object value, Set<Integer> ids, List<WorldPoint> out) throws ReflectiveOperationException
	{
		if (value == null || !value.getClass().isArray()) return;
		for (int i = 0; i < Array.getLength(value); i++)
		{
			Object element = Array.get(value, i);
			if (element == null) continue;
			if (element.getClass().isArray())
			{
				collectTiles(element, ids, out);
				continue;
			}
			try
			{
				Object objects = element.getClass().getMethod("getGameObjects").invoke(element);
				if (objects == null || !objects.getClass().isArray()) continue;
				for (int j = 0; j < Array.getLength(objects); j++)
				{
					Object gameObject = Array.get(objects, j);
					if (gameObject == null) continue;
					int id = ((Number) gameObject.getClass().getMethod("getId").invoke(gameObject)).intValue();
					if (!ids.contains(id)) continue;
					WorldPoint location = (WorldPoint) gameObject.getClass().getMethod("getWorldLocation").invoke(gameObject);
					if (location != null) out.add(location);
				}
			}
			catch (NoSuchMethodException ignored)
			{
				// This array level is not a scene tile.
			}
		}
	}

	int plane()
	{
		Object o = call("getPlane", 0);
		return o instanceof Number ? ((Number) o).intValue() : 0;
	}

	void menuAction(int p0, int p1, MenuAction action, int id, int itemId, String option, String target)
	{
		Method upstream = find("menuAction", 7);
		if (upstream != null)
		{
			invoke(upstream, p0, p1, action, id, itemId, option, target);
			return;
		}
		Method old = find("invokeMenuAction", 6);
		if (old != null && old.getParameterTypes()[0] == String.class)
		{
			// invokeMenuAction(option, target, identifier, opcode, param0, param1)
			invoke(old, option, target, id, action.getId(), p0, p1);
			return;
		}
		StringBuilder sb = new StringBuilder("No usable menu action method on Client. Methods with 'menu' in the name: ");
		for (Method m : Client.class.getMethods())
		{
			if (m.getName().toLowerCase().contains("menu"))
			{
				sb.append(m).append("; ");
			}
		}
		throw new IllegalStateException(sb.toString());
	}

	private Object call(String name, int argc, Object... args)
	{
		Method m = find(name, argc);
		if (m == null)
		{
			throw new IllegalStateException("Client has no method " + name + " with " + argc + " args");
		}
		return invoke(m, args);
	}

	private Method find(String name, int argc)
	{
		for (Method m : Client.class.getMethods())
		{
			if (m.getName().equals(name) && m.getParameterCount() == argc)
			{
				return m;
			}
		}
		return null;
	}

	private Object invoke(Method m, Object... args)
	{
		try
		{
			return m.invoke(client, args);
		}
		catch (InvocationTargetException e)
		{
			Throwable c = e.getCause() == null ? e : e.getCause();
			throw new RuntimeException(c);
		}
		catch (IllegalAccessException e)
		{
			throw new RuntimeException(e);
		}
	}
}
