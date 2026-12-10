package com.reasonps.plugin.task;

public interface Task
{
	String getName();

	void start();

	void tick();

	void stop();
}
