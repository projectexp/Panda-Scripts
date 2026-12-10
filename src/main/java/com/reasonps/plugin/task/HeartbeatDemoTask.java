package com.reasonps.plugin.task;

public final class HeartbeatDemoTask implements Task
{
	private long pulses;

	@Override
	public String getName()
	{
		return "Heartbeat demo";
	}

	@Override
	public void start()
	{
		pulses = 0;
	}

	@Override
	public void tick()
	{
		pulses++;
	}

	@Override
	public void stop()
	{
	}

	public long getPulses()
	{
		return pulses;
	}
}
