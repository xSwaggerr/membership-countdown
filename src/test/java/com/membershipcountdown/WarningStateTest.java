package com.membershipcountdown;

import static com.membershipcountdown.CountdownFormatter.DAY;
import static com.membershipcountdown.CountdownFormatter.HOUR;
import com.membershipcountdown.WarningState.Warning;
import java.util.EnumSet;
import java.util.Set;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class WarningStateTest
{
	private static final Set<Warning> ALL = EnumSet.of(Warning.THREE_DAYS, Warning.TWENTY_FOUR_HOURS, Warning.ONE_HOUR);

	@Test
	public void eachThresholdFiresOnce()
	{
		WarningState s = WarningState.parse(null, 1000);
		assertNull(s.processCountdown(5 * DAY, ALL));
		assertEquals(Warning.THREE_DAYS, s.processCountdown(3 * DAY, ALL));
		assertNull(s.processCountdown(3 * DAY - 1, ALL));
		assertEquals(Warning.TWENTY_FOUR_HOURS, s.processCountdown(DAY - 1, ALL));
		assertNull(s.processCountdown(DAY - 2, ALL));
		assertEquals(Warning.ONE_HOUR, s.processCountdown(HOUR, ALL));
		assertNull(s.processCountdown(10, ALL));
		assertNull(s.processCountdown(0, ALL));
	}

	@Test
	public void crossingSeveralSendsOnlyMostUrgent()
	{
		WarningState s = WarningState.parse(null, 1000);
		assertEquals(Warning.ONE_HOUR, s.processCountdown(30 * 60, ALL));
		assertNull(s.processCountdown(29 * 60, ALL));
	}

	@Test
	public void disabledThresholdIsSkippedNotDeferred()
	{
		WarningState s = WarningState.parse(null, 1000);
		assertNull(s.processCountdown(2 * DAY, EnumSet.of(Warning.ONE_HOUR)));
		// enabling it later must not fire a stale 3-day warning
		assertNull(s.processCountdown(2 * DAY - 1, ALL));
	}

	@Test
	public void dayLevelWarningsFromGameDaysNeverClaimOneHour()
	{
		// Automatic/Smart modes feed whole game days and never enable ONE_HOUR.
		Set<Warning> dayLevel = EnumSet.of(Warning.THREE_DAYS, Warning.TWENTY_FOUR_HOURS);
		WarningState s = WarningState.parse(null, 42);
		assertNull(s.processCountdown(4 * DAY, dayLevel));
		assertEquals(Warning.THREE_DAYS, s.processCountdown(3 * DAY, dayLevel));
		assertNull(s.processCountdown(2 * DAY, dayLevel));
		assertEquals(Warning.TWENTY_FOUR_HOURS, s.processCountdown(DAY, dayLevel));
		assertNull(s.processCountdown(DAY, dayLevel));
	}

	@Test
	public void nothingWhenAlreadyExpired()
	{
		assertNull(WarningState.parse(null, 1000).processCountdown(0, ALL));
	}

	@Test
	public void survivesRestartViaSerialization()
	{
		WarningState s = WarningState.parse(null, 1000);
		s.processCountdown(2 * DAY, ALL);
		assertTrue(s.markOutdated());
		String stored = s.serialize();

		WarningState restored = WarningState.parse(stored, 1000);
		assertNull(restored.processCountdown(2 * DAY - 5, ALL));
		assertFalse(restored.markOutdated());
		assertEquals(stored, restored.serialize());
	}

	@Test
	public void newExpirationResetsState()
	{
		WarningState s = WarningState.parse(null, 1000);
		s.processCountdown(2 * DAY, ALL);
		s.markOutdated();
		WarningState other = WarningState.parse(s.serialize(), 2000);
		assertEquals(Warning.THREE_DAYS, other.processCountdown(2 * DAY, ALL));
		assertTrue(other.markOutdated());
	}

	@Test
	public void garbageStateIsIgnored()
	{
		assertEquals(Warning.THREE_DAYS, WarningState.parse("garbage", 1000).processCountdown(2 * DAY, ALL));
		assertEquals(Warning.THREE_DAYS, WarningState.parse("1000|NOPE,", 1000).processCountdown(2 * DAY, ALL));
	}
}
