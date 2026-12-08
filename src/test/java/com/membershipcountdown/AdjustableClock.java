package com.membershipcountdown;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * A UTC clock that can be moved forward on demand, used by the headless simulation tests and by
 * the developer-only TEST MODE plugin. Test sources only: never part of the release jar.
 */
final class AdjustableClock extends Clock
{
	private final Clock base;
	private volatile long offsetSeconds;

	AdjustableClock(Clock base, long offsetSeconds)
	{
		this.base = base;
		this.offsetSeconds = offsetSeconds;
	}

	void advance(Duration duration)
	{
		offsetSeconds += duration.getSeconds();
	}

	long getOffsetSeconds()
	{
		return offsetSeconds;
	}

	@Override
	public Instant instant()
	{
		return base.instant().plusSeconds(offsetSeconds);
	}

	@Override
	public ZoneId getZone()
	{
		return ZoneOffset.UTC;
	}

	@Override
	public Clock withZone(ZoneId zone)
	{
		return this; // UTC only; the plugin never asks for another zone
	}
}
