package com.reasonps.plugin.task;

import java.util.Optional;

public final class TaskManager
{
	private Task activeTask;

	public synchronized boolean start(Task task)
	{
		if (activeTask != null || task == null)
		{
			return false;
		}
		activeTask = task;
		task.start();
		return true;
	}

	public synchronized void tick()
	{
		if (activeTask != null)
		{
			activeTask.tick();
		}
	}

	public synchronized void stop()
	{
		if (activeTask != null)
		{
			Task old = activeTask;
			activeTask = null;
			old.stop();
		}
	}

	public synchronized Optional<String> getActiveTaskName()
	{
		return Optional.ofNullable(activeTask).map(Task::getName);
	}
}
