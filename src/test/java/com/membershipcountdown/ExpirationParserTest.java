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
			{"2027-02-17", "12", "UTC"},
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

	// --- 1.3.0 Batch 5 ---

	private static ExpirationParser.Problem problem(String date, String time, String zone)
	{
		ExpirationParser.Result r = ExpirationParser.parse(date, time, zone);
		assertFalse(date + " " + time + " " + zone, r.isValid());
		return r.getProblem();
	}

	@Test
	public void previouslyValidValuesKeepTheirExactTimestamps()
	{
		// Golden values for HH:mm:ss inputs that 1.2.3 accepted: unchanged by the new format.
		String[][] golden = {
			{"2027-02-17", "18:30:05", "UTC", "2027-02-17T18:30:05Z"},
			{"2027-02-17", "00:00:00", "", "2027-02-17T00:00:00Z"},
			{"2027-02-17", "23:59:59", "+02:00", "2027-02-17T21:59:59Z"},
			{"2027-02-17", "08:30:00", "-05:00", "2027-02-17T13:30:00Z"},
			{"2027-01-15", "12:00:00", "Europe/Helsinki", "2027-01-15T10:00:00Z"},
			{"2027-07-15", "12:00:00", "Europe/Helsinki", "2027-07-15T09:00:00Z"},
			{"2027-11-07", "01:30:00", "America/New_York", "2027-11-07T05:30:00Z"},
			{"2028-02-29", "12:00:00", "Asia/Tokyo", "2028-02-29T03:00:00Z"},
		};
		for (String[] g : golden)
		{
			assertEquals(String.join(" ", g), Instant.parse(g[3]), ExpirationParser.parse(g[0], g[1], g[2]).getExpiry());
		}
	}

	@Test
	public void hoursAndMinutesMeanZeroSeconds()
	{
		String[] times = {"08:30", "18:54", "00:00", "23:59", "12:00"};
		for (String t : times)
		{
			ExpirationParser.Result short_ = ExpirationParser.parse("2027-02-17", t, "Europe/Helsinki");
			assertTrue(t, short_.isValid());
			assertEquals(t, ExpirationParser.parse("2027-02-17", t + ":00", "Europe/Helsinki").getExpiry(), short_.getExpiry());
		}
		assertEquals(Instant.parse("2027-02-17T18:30:00Z"), ExpirationParser.parse("2027-02-17", "18:30", "UTC").getExpiry());
		assertEquals(Instant.parse("2027-02-17T18:54:27Z"), ExpirationParser.parse("2027-02-17", "18:54:27", "UTC").getExpiry());
		assertEquals("overlap: earlier offset, as before", Instant.parse("2027-11-07T05:30:00Z"),
			ExpirationParser.parse("2027-11-07", "01:30", "America/New_York").getExpiry());
	}

	@Test
	public void invalidTimesAreNeverCorrected()
	{
		String[] bad = {"24:00", "24:00:00", "25:30", "12:60", "12:30:60", "12", "12:", "18:30:", "18:30:00:00",
			"8:30", "8:30:00", "18:5", "6:00 PM", "12:00 AM", "18.30", "abc", "1830"};
		for (String t : bad)
		{
			assertEquals(t, ExpirationParser.Problem.TIME_INVALID, problem("2027-02-17", t, "UTC"));
		}
	}

	@Test
	public void invalidDatesAreNeverAdjusted()
	{
		String[] bad = {"2027-02-30", "2027-13-01", "2027-00-15", "2027-04-31", "2027-02-29", "2100-02-29",
			"2027-2-17", "12/01/2027", "17.02.2027", "tomorrow"};
		for (String d : bad)
		{
			assertEquals(d, ExpirationParser.Problem.DATE_INVALID, problem(d, "12:00", "UTC"));
		}
		assertTrue(ExpirationParser.parse("2028-02-29", "12:00", "UTC").isValid());
		assertTrue(ExpirationParser.parse("2000-02-29", "12:00", "UTC").isValid());
	}

	@Test
	public void eachProblemNamesItsField()
	{
		assertEquals(ExpirationParser.Problem.DATE_MISSING, problem("", "12:00", "UTC"));
		assertEquals(ExpirationParser.Problem.TIME_MISSING, problem("2027-02-17", " ", "UTC"));
		assertEquals(ExpirationParser.Problem.ZONE_INVALID, problem("2027-02-17", "12:00", "Mars/Base"));
		assertEquals(ExpirationParser.Problem.TIME_SKIPPED, problem("2027-03-14", "02:30", "America/New_York"));
		assertEquals("first problem wins: date before time", ExpirationParser.Problem.DATE_INVALID, problem("2027-02-30", "25:00", "Mars"));
		assertEquals(ExpirationParser.Problem.TIME_INVALID, problem("2027-02-17", "25:00", "Mars"));
		assertNull("not configured is not an error", ExpirationParser.parse("", "", "Mars").getProblem());

		assertEquals("Expiration date is missing. Use YYYY-MM-DD.", ExpirationParser.parse("", "12:00", "").getError());
		assertEquals("Expiration time is missing. Use HH:mm or HH:mm:ss.", ExpirationParser.parse("2027-02-17", "", "").getError());
		assertEquals("Invalid expiration date \"2027-02-30\". Use YYYY-MM-DD.", ExpirationParser.parse("2027-02-30", "12:00", "").getError());
		assertEquals("Invalid expiration time \"24:00\". Use 24-hour HH:mm or HH:mm:ss.", ExpirationParser.parse("2027-02-17", "24:00", "").getError());
		assertEquals("Invalid time zone \"Mars/Base\". Use UTC, a region such as Europe/London, or an offset such as +02:00.",
			ExpirationParser.parse("2027-02-17", "12:00", "Mars/Base").getError());
		assertEquals("The time 02:30 on 2027-03-14 does not exist in America/New_York (skipped by a daylight saving change).",
			ExpirationParser.parse("2027-03-14", "02:30", "America/New_York").getError());
	}

	@Test
	public void supportedZoneFormatsStillWork()
	{
		for (String zone : new String[]{"UTC", "Europe/Helsinki", "Europe/London", "America/New_York", "Asia/Tokyo",
			"+02:00", "-05:00", "UTC+02:00", "GMT"})
		{
			assertTrue(zone, ExpirationParser.parse("2027-02-17", "12:00", zone).isValid());
		}
		assertEquals(Instant.parse("2027-02-17T17:00:00Z"), ExpirationParser.parse("2027-02-17", "12:00", "-05:00").getExpiry());
	}
}
