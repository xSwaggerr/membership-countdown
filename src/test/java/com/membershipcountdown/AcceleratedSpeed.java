package com.membershipcountdown;

/** Developer-only: how fast an automated TEST MODE run moves its virtual clock. Test sources only. */
public enum AcceleratedSpeed
{
	NORMAL("Normal (1x)", 1),
	X10("10x", 10),
	X100("100x", 100),
	X1000("1000x", 1000),
	/** Jumps straight from one scripted event to the next. */
	INSTANT("Instant (event-driven)", 0);

	private final String label;
	/** Virtual seconds per real second; 0 for event-driven. */
	final long factor;

	AcceleratedSpeed(String label, long factor)
	{
		this.label = label;
		this.factor = factor;
	}

	@Override
	public String toString()
	{
		return label;
	}
}
