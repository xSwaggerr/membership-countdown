package com.membershipcountdown;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

/**
 * 1.3.0 Batch 4: the Account-tab tooltip. Presentation only: it shows what the status and Smart Tracking already
 * know. Times are shown in the harness's local zone (UTC) unless a test sets another. Synthetic data only.
 */
public class TooltipTest extends PluginTestHarness
{
	private static final long T0 = 1898589600L; // 2030-03-01T10:00:00Z
	private static final long D = 86400L;
	private static final String BR = "</br>";
	private static final String HEADER = "<col=ff981f>Membership Countdown v" + MembershipCountdownConfig.VERSION + "</col>";

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC);
	}

	/** The current tooltip, checked to be readable RuneLite tooltip text. */
	private String tooltip()
	{
		String tooltip = plugin.currentTooltip();
		assertTrue(tooltip, tooltip.startsWith(HEADER + BR));
		String[] lines = tooltip.split(BR, -1);
		Set<String> seen = new HashSet<>();
		for (int i = 0; i < lines.length; i++)
		{
			String visible = lines[i].replaceAll("<col=[0-9a-f]{6}>|</col>", "");
			assertFalse("only </br> and <col> markup: " + lines[i], visible.contains("<") || visible.contains(">"));
			assertTrue("short line: " + visible, visible.length() <= 50);
			assertFalse("no blank line at the end or twice in a row: " + tooltip,
				visible.isEmpty() && (i == lines.length - 1 || lines[i + 1].isEmpty()));
			assertTrue("no repeated line: " + visible, visible.isEmpty() || seen.add(visible));
		}
		return tooltip;
	}

	private void assertShows(String... parts)
	{
		String tooltip = tooltip();
		for (String part : parts)
		{
			assertTrue("'" + part + "' in " + tooltip, tooltip.contains(part));
		}
	}

	private void assertHides(String... parts)
	{
		String tooltip = tooltip();
		for (String part : parts)
		{
			assertFalse("no '" + part + "' in " + tooltip, tooltip.contains(part));
		}
	}

	private static String rollover(int from, long at)
	{
		return from + "," + (from - 1) + "," + at + ",1,SESSION,1";
	}

	private void smartCharacter(String smartData, int days)
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, smartData);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, Integer.toString(days));
		gameDays = days;
		login(A);
		advance(Duration.ofSeconds(121));
	}

	private void manualCharacter(String date, String time, String zone)
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		saveFor(A, MembershipCountdownConfig.EXPIRY_DATE_KEY, date);
		saveFor(A, MembershipCountdownConfig.EXPIRY_TIME_KEY, time);
		saveFor(A, MembershipCountdownConfig.TIME_ZONE_KEY, zone);
		login(A);
		advance(Duration.ofSeconds(121));
	}

	// --- modes ---

	@Test
	public void automaticShowsTheGamesDays()
	{
		login(A);
		advance(Duration.ofSeconds(121));
		assertEquals(HEADER + BR + BR + "Mode: Automatic" + BR + "Status: Game days available" + BR + "Membership: 14 days left"
			+ BR + BR + "Based on the game's day counter.", tooltip());
		serverSetsDays(1);
		assertShows("Membership: 1 day left");
		assertHides("Learning progress", "Day changes seen live");
	}

	@Test
	public void manualShowsTheEnteredExpirationInItsZone()
	{
		manualCharacter("2030-03-15", "10:00:00", "UTC");
		assertEquals(HEADER + BR + BR + "Mode: Manual" + BR + "Status: Configured" + BR + BR + "Expiration:"
			+ BR + "15 Mar 2030, 10:00:00" + BR + "Time zone: UTC", tooltip());
	}

	@Test
	public void manualInAnotherZoneAlsoShowsLocalTimeAcrossDaylightSaving()
	{
		config.put(G + ".validateMembership", "false");
		manualCharacter("2030-03-15", "12:00:00", "Europe/Helsinki"); // winter: UTC+2
		assertShows("Expiration:" + BR + "15 Mar 2030, 12:00:00" + BR + "Time zone: Europe/Helsinki"
			+ BR + "Your time: 15 Mar 2030, 10:00:00 (UTC)");
		logout();
		manualCharacter("2030-07-01", "12:00:00", "Europe/Helsinki"); // summer: UTC+3
		assertShows("1 Jul 2030, 12:00:00" + BR + "Time zone: Europe/Helsinki" + BR + "Your time: 1 Jul 2030, 09:00:00 (UTC)");

		plugin.localZone = () -> ZoneId.of("Europe/Helsinki");
		advance(Duration.ofSeconds(1));
		assertHides("Your time"); // the same time for the user
	}

	@Test
	public void manualMismatchAndMissingValues()
	{
		manualCharacter("2030-07-01", "12:00:00", "UTC"); // ~122 days; the game reports 14
		assertShows("Status: Expiration may be outdated" + BR + "The game's days conflict with your entry." + BR + BR
			+ "Entered expiration:" + BR + "1 Jul 2030, 12:00:00");
		logout();
		manualCharacter("2030-03-15", "12:00:00", "Mars/Base");
		assertShows("Status: Invalid expiration" + BR + BR + "Invalid time zone." + BR + "Use UTC or a valid region/offset.");
		assertHides("Expiration:", "Time zone");
	}

	// --- Smart Tracking states ---

	@Test
	public void learningShowsNoTimes()
	{
		smartCharacter("1|0|", 14);
		assertEquals(HEADER + BR + BR + "Mode: Smart Tracking" + BR + "Status: Learning" + BR + BR + "Learning progress: 0 of 2"
			+ BR + "Waiting for a live day change." + BR + "Day changes seen live: 0", tooltip());
	}

	@Test
	public void provisionalFromTheFirstDayChange()
	{
		smartCharacter("1|0|" + rollover(15, T0 - 3600), 14);
		assertEquals(HEADER + BR + BR + "Mode: Smart Tracking" + BR + "Status: Provisional"
			+ BR + BR + "Estimated expiration:" + BR + "15 Mar 2030, 09:00 (UTC)"
			+ BR + BR + "Next expected day change:" + BR + "2 Mar 2030, 09:00 (UTC)"
			+ BR + BR + "Learning progress: 1 of 2" + BR + "Based on the first observed day change."
			+ BR + "~ Provisional, not a confirmed expiration" + BR + "Day changes seen live: 1", tooltip());
	}

	@Test
	public void provisionalFromABondActivation()
	{
		smartCharacter("2|0|" + (T0 - 3600) + ",14|", 14);
		assertShows("Status: Provisional", "Estimated expiration:" + BR + "15 Mar 2030, 09:00 (UTC)",
			"Next expected day change:" + BR + "2 Mar 2030, 09:00 (UTC)",
			"Learning progress: 0 of 2" + BR + "Based on Bond or membership activation.", "Day changes seen live: 0");
	}

	@Test
	public void estimatedProgressNeverExceedsTheThreshold()
	{
		smartCharacter("1|0|" + rollover(17, T0 - 3600 - 2 * D) + ";" + rollover(16, T0 - 3600 - D) + ";"
			+ rollover(15, T0 - 3600), 14);
		assertShows("Status: Estimated", "Estimated expiration:" + BR + "15 Mar 2030, 09:00 (UTC)",
			"Learning progress: 2 of 2" + BR + "~ Estimated time, not exact", "Day changes seen live: 3");
		assertHides("3 of 2");
	}

	@Test
	public void reanchoredEstimateCountsOnlyConsistentDayChanges()
	{
		smartCharacter("1|0|" + rollover(16, T0 - 2 * D) + ";" + rollover(15, T0 - D + 4 * 3600), 14);
		assertShows("Status: Provisional", "Estimated expiration:" + BR + "14 Mar 2030, 14:00 (UTC)",
			"Next expected day change:" + BR + "1 Mar 2030, 14:00 (UTC)", "Learning progress: 1 of 2"
			+ BR + "Re-anchored to the latest day change;" + BR + "an earlier one was at a different time.",
			"Day changes seen live: 2");
	}

	@Test
	public void droppedEstimateShowsWhyAndNoPrediction()
	{
		// Dropped as live watching drops it: 1 s after the predicted day change + 10 min grace (1.3.1: a later
		// verdict could not have been watched live and would be restored).
		smartCharacter("3|1|0,0|ROLLOVER_MISSED," + (T0 - 3600 + 601) + ",0,0|" + rollover(15, T0 - 3600 - D), 14);
		assertShows("Status: Insufficient data", "Learning progress: on hold" + BR + "Previous estimate dropped:" + BR
			+ "A predicted rollover did not happen." + BR + "Waiting for a live day change.", "Day changes seen live: 1");
		assertHides("Estimated expiration", "day change:", "expected at");
	}

	@Test
	public void likelyExpiredShowsThePassedEstimate()
	{
		long last = T0 - 120 - D;
		smartCharacter("1|0|" + rollover(3, last - D) + ";" + rollover(2, last), 1);
		assertShows("Status: Likely expired" + BR + BR + "Estimated expiration passed:" + BR + "1 Mar 2030, 09:58 (UTC)"
			+ BR + "The game still reports days;" + BR + "not a confirmed expiry.", "Learning progress: 2 of 2");
		assertHides("Next expected", "Status: Likely expired (");
	}

	@Test
	public void confirmedExpired()
	{
		saveFor(A, AccountMembershipStore.EXPIRED_AT_KEY, Long.toString(T0 - 3 * D));
		smartCharacter("1|0|", 0);
		assertShows("Status: Membership expired" + BR + "Confirmed by the game.");
		assertHides("Estimated expiration", "Learning progress");
	}

	// --- next expected day change ---

	@Test
	public void dueDayChangeWaitsForTheGameWithinTheGracePeriodOnly()
	{
		smartCharacter("1|0|" + rollover(16, T0 - 2 * D + 1800) + ";" + rollover(15, T0 - D + 1800), 14);
		assertShows("Next expected day change:" + BR + "1 Mar 2030, 10:30 (UTC)");
		advance(Duration.ofMinutes(30)); // 10:32, the game has not changed yet
		assertShows("Status: Estimated", "Day change expected at 10:30 (UTC)" + BR + "Waiting for the game to update.");
		advance(Duration.ofMinutes(10)); // past the existing grace period: contradicted
		// 1.3.1: the established estimate is kept as Provisional (was Insufficient data), without a prediction.
		assertShows("Status: Provisional", "Estimated expiration:", "Learning progress: on hold" + BR
			+ "A predicted day change did not come;" + BR + "kept from earlier day changes." + BR
			+ "~ Provisional, not a confirmed expiration", "Day changes seen live: 2");
		assertHides("expected at", "day change:", "2 of 2");
	}

	@Test
	public void dayChangeDuringTheGracePeriodMovesThePredictionToTomorrow()
	{
		smartCharacter("1|0|" + rollover(16, T0 - 2 * D + 1800) + ";" + rollover(15, T0 - D + 1800), 14);
		advance(Duration.ofMinutes(29)); // 10:31
		serverSetsDays(13);
		assertShows("Status: Estimated", "Next expected day change:" + BR + "2 Mar 2030, 10:31 (UTC)",
			"Learning progress: 2 of 2", "Day changes seen live: 3");
		assertHides("Waiting for the game");
	}

	@Test
	public void localZoneDateChangesAtLocalMidnight()
	{
		smartCharacter("1|0|" + rollover(16, T0 - 2 * D + 1800) + ";" + rollover(15, T0 - D + 1800), 14);
		plugin.localZone = () -> ZoneId.of("Pacific/Kiritimati"); // UTC+14: 10:30 UTC is 00:30 the next day
		advance(Duration.ofSeconds(1));
		assertShows("Estimated expiration:" + BR + "15 Mar 2030, 00:30 (UTC+14:00)",
			"Next expected day change:" + BR + "2 Mar 2030, 00:30 (UTC+14:00)");
	}

	@Test
	public void daylightSavingUsesTheOffsetOfEachMoment()
	{
		plugin.localZone = () -> ZoneId.of("Europe/Helsinki"); // summer time from 31 Mar 2030
		smartCharacter("1|0|" + rollover(41, T0 - 3600), 40);
		assertShows("Estimated expiration:" + BR + "10 Apr 2030, 12:00 (UTC+03:00)",
			"Next expected day change:" + BR + "2 Mar 2030, 11:00 (UTC+02:00)");
	}

	@Test
	public void noPredictionOnTheLastDay()
	{
		smartCharacter("1|0|" + rollover(3, T0 - 3600 - D) + ";" + rollover(2, T0 - 3600), 1);
		assertShows("Estimated expiration:" + BR + "2 Mar 2030, 09:00 (UTC)");
		assertHides("day change:"); // the next day change is the expiration itself
	}

	// --- Show estimated countdown off ---

	@Test
	public void hiddenEstimateIsNotPresentedButLearningIsShown()
	{
		config.put(G + ".showEstimate", "false");
		smartCharacter("1|0|" + rollover(16, T0 - 3600 - D) + ";" + rollover(15, T0 - 3600), 14);
		assertShows("Status: Estimated" + BR + BR + "Estimated countdown is off:" + BR + "the Account tab shows the game's days.",
			"Learning progress: 2 of 2", "Day changes seen live: 2");
		assertHides("Estimated expiration", "day change:", "(UTC)");
		assertFalse(widgetText, widgetText.contains("~"));
	}

	// --- TEST MODE ---

	@Test
	public void testModeUsesTheSimulatedClockAndDataOnly()
	{
		smartCharacter("1|0|" + rollover(16, T0 - 3600 - D) + ";" + rollover(15, T0 - 3600), 14);
		Map<String, String> real = characterData(A);
		long sim = T0 + 700 * D; // far from the real clock
		AdjustableClock simClock = new AdjustableClock(Clock.fixed(Instant.ofEpochSecond(sim), ZoneOffset.UTC), 0);
		int[] simDays = {14};
		assertTrue(plugin.enterTestMode(simClock, () -> simDays[0]));
		assertShows("<col=ffff00>TEST MODE - simulated data, not your membership</col>", "Status: Learning");

		simClock.advance(Duration.ofMinutes(4));
		simDays[0] = 13;
		plugin.scheduleRefresh();
		DateTimeFormatter format = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH).withZone(ZoneOffset.UTC);
		long change = sim + 240;
		assertShows("TEST MODE", "Status: Provisional", "Learning progress: 1 of 2",
			"Estimated expiration:" + BR + format.format(Instant.ofEpochSecond(change + 13 * D)) + " (UTC)",
			"Next expected day change:" + BR + format.format(Instant.ofEpochSecond(change + D)) + " (UTC)");
		assertHides("2030");
		plugin.exitTestMode();
		assertEquals(real, characterData(A));
		assertShows("Status: Estimated");
		assertHides("TEST MODE");
	}

	@Test
	public void trackerAccessorsAreReadOnlyAndFollowConfidence()
	{
		String saved = "1|0|" + rollover(17, T0 - 2 * D) + ";" + rollover(16, T0 - D) + ";" + rollover(15, T0 - 3600);
		SmartTracker smart = SmartTracker.parse(saved);
		assertEquals("re-anchored: only the latest counts", 1, smart.consistentRollovers());
		assertEquals(SmartTracker.Confidence.PROVISIONAL, smart.confidence());
		assertEquals(T0 - 3600 + D, smart.expectedDayChange(T0, T0));
		assertEquals("due, not yet seen", T0 - 3600, smart.expectedDayChange(T0 - 2 * 3600, T0));
		assertEquals(saved, smart.serialize());

		assertEquals(-1, SmartTracker.parse("1|0|").expectedDayChange(T0, T0));
		assertEquals("contradicted: no prediction", -1, SmartTracker.parse("1|1|" + rollover(15, T0 - 3600)).expectedDayChange(T0, T0));
		assertEquals(3, SmartTracker.parse("1|0|" + rollover(17, T0 - 3600 - 2 * D) + ";" + rollover(16, T0 - 3600 - D)
			+ ";" + rollover(15, T0 - 3600)).consistentRollovers());
	}
}
