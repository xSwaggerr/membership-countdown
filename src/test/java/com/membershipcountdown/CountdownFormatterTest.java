package com.membershipcountdown;

import static com.membershipcountdown.CountdownFormatter.DAY;
import static com.membershipcountdown.CountdownFormatter.HOUR;
import static com.membershipcountdown.CountdownFormatter.MINUTE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import org.junit.Test;

public class CountdownFormatterTest
{
	@Test
	public void formatsWithAndWithoutSeconds()
	{
		long t = 84 * DAY + 12 * HOUR + 36 * MINUTE + 52;
		assertEquals("84d 12h 36m 52s", CountdownFormatter.formatDuration(t, true));
		assertEquals("84d 12h 36m", CountdownFormatter.formatDuration(t, false));
	}

	@Test
	public void transitions()
	{
		assertEquals("1d 0h 0m 0s", CountdownFormatter.formatDuration(DAY, true));
		assertEquals("0d 23h 59m 59s", CountdownFormatter.formatDuration(DAY - 1, true));
		assertEquals("0d 1h 0m 0s", CountdownFormatter.formatDuration(HOUR, true));
		assertEquals("0d 0h 59m 59s", CountdownFormatter.formatDuration(HOUR - 1, true));
		assertEquals("0d 0h 1m 0s", CountdownFormatter.formatDuration(MINUTE, true));
		assertEquals("0d 0h 0m 1s", CountdownFormatter.formatDuration(1, true));
		assertEquals("400d 0h 0m 0s", CountdownFormatter.formatDuration(400 * DAY, true));
	}

	@Test
	public void neverNegative()
	{
		assertEquals("0d 0h 0m 0s", CountdownFormatter.formatDuration(-5000, true));
	}

	@Test
	public void colors()
	{
		assertNull(CountdownFormatter.colorFor(3 * DAY + 1));
		assertEquals(CountdownFormatter.YELLOW, CountdownFormatter.colorFor(3 * DAY));
		assertEquals(CountdownFormatter.YELLOW, CountdownFormatter.colorFor(DAY));
		assertEquals(CountdownFormatter.RED, CountdownFormatter.colorFor(DAY - 1));
		assertEquals(CountdownFormatter.RED, CountdownFormatter.colorFor(0));
	}

	@Test
	public void dayLinesNeverInventTimeOfDay()
	{
		assertEquals("Membership: 84 days left", CountdownFormatter.dayLine(84, true));
		assertEquals("Membership: <col=ffff00>3 days left</col>", CountdownFormatter.dayLine(3, true));
		assertEquals("Membership: <col=ffff00>2 days left</col>", CountdownFormatter.dayLine(2, true));
		assertEquals("Membership: <col=ff0000>1 day left</col>", CountdownFormatter.dayLine(1, true));
		assertEquals("Membership: 1 day left", CountdownFormatter.dayLine(1, false));
	}

	@Test
	public void estimatedLinesHaveTildeAndNoSeconds()
	{
		long t = 83 * DAY + 12 * HOUR + 36 * MINUTE + 52;
		assertEquals("Membership: ~83d 12h 36m", CountdownFormatter.estimatedLine(t, false, true));
		assertEquals("Membership: ~83d 12h", CountdownFormatter.estimatedLine(t, false, false));
		assertEquals("Membership: <col=ffff00>~2d 0h 0m</col>", CountdownFormatter.estimatedLine(2 * DAY, true, true));
		assertEquals("Membership: <col=ff0000>~0d 5h 0m</col>", CountdownFormatter.estimatedLine(5 * HOUR, true, true));
	}

	@Test
	public void membershipLines()
	{
		assertEquals("Membership: 84d 0h 0m 0s", CountdownFormatter.membershipLine(84 * DAY, true, true));
		assertEquals("Membership: <col=ffff00>2d 0h 0m</col>", CountdownFormatter.membershipLine(2 * DAY, false, true));
		assertEquals("Membership: 2d 0h 0m", CountdownFormatter.membershipLine(2 * DAY, false, false));
		assertEquals("<col=ff0000>Membership expired</col>", CountdownFormatter.membershipLine(0, true, true));
		assertEquals("Membership expired", CountdownFormatter.membershipLine(-1, true, false));
	}
}
