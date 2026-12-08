package com.membershipcountdown;

import java.time.Instant;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class ExpirationParserTest
{
	@Test
	public void validUtcInput()
	{
		ExpirationParser.Result r = ExpirationParser.parse("2027-02-17", "18:30:05", "UTC");
		assertTrue(r.isValid());
		assertEquals(Instant.parse("2027-02-17T18:30:05Z"), r.getExpiry());
	}

	@Test
	public void blankZoneMeansUtcAndInputIsTrimmed()
	{
		assertEquals(Instant.parse("2027-02-17T00:00:00Z"), ExpirationParser.parse(" 2027-02-17 ", " 00:00:00", " ").getExpiry());
	}

	@Test
	public void offsetAndRegionZones()
	{
		assertEquals(Instant.parse("2027-02-17T16:30:00Z"), ExpirationParser.parse("2027-02-17", "18:30:00", "+02:00").getExpiry());
		// Paris: UTC+1 in winter, UTC+2 in summer (DST)
		assertEquals(Instant.parse("2027-01-15T11:00:00Z"), ExpirationParser.parse("2027-01-15", "12:00:00", "Europe/Paris").getExpiry());
		assertEquals(Instant.parse("2027-07-15T10:00:00Z"), ExpirationParser.parse("2027-07-15", "12:00:00", "Europe/Paris").getExpiry());
		assertEquals(Instant.parse("2027-07-15T16:00:00Z"), ExpirationParser.parse("2027-07-15", "12:00:00", "America/New_York").getExpiry());
	}

	@Test
	public void dstGapIsRejected()
	{
		// 2027-03-14 02:30 does not exist in New York (clocks jump 02:00 -> 03:00)
		ExpirationParser.Result r = ExpirationParser.parse("2027-03-14", "02:30:00", "America/New_York");
		assertFalse(r.isValid());
		assertNotNull(r.getError());
	}

	@Test
	public void dstOverlapUsesEarlierOffset()
	{
		// 2027-11-07 01:30 happens twice in New York; the first occurrence is EDT (UTC-4)
		assertEquals(Instant.parse("2027-11-07T05:30:00Z"), ExpirationParser.parse("2027-11-07", "01:30:00", "America/New_York").getExpiry());
	}

	@Test
	public void missingInputs()
	{
		ExpirationParser.Result none = ExpirationParser.parse("", null, "UTC");
		assertFalse(none.isConfigured());
		assertFalse(none.isValid());
		assertNull(none.getError());

		ExpirationParser.Result noTime = ExpirationParser.parse("2027-02-17", "", "UTC");
		assertTrue(noTime.isConfigured());
		assertFalse(noTime.isValid());
		assertNotNull("never assume a time of day", noTime.getError());

		assertNotNull(ExpirationParser.parse("", "12:00:00", "UTC").getError());
	}

	@Test
	public void invalidInputs()
	{
		String[][] bad = {
			{"2027-02-30", "12:00:00", "UTC"},
			{"2027-13-01", "12:00:00", "UTC"},
			{"17.02.2027", "12:00:00", "UTC"},
			{"2027-2-7", "12:00:00", "UTC"},
			{"2027-02-17", "24:00:00", "UTC"},
			{"2027-02-17", "12:00", "UTC"},
			{"2027-02-17", "6:00:00 PM", "UTC"},
			{"2027-02-17", "12:00:00", "Mars/Olympus"},
		};
		for (String[] b : bad)
		{
			ExpirationParser.Result r = ExpirationParser.parse(b[0], b[1], b[2]);
			assertFalse(String.join(" ", b), r.isValid());
			assertNotNull(String.join(" ", b), r.getError());
		}
	}

	@Test
	public void leapDay()
	{
		assertTrue(ExpirationParser.parse("2028-02-29", "12:00:00", "UTC").isValid());
		assertFalse(ExpirationParser.parse("2027-02-29", "12:00:00", "UTC").isValid());
	}
}
