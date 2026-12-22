package com.membershipcountdown;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 1.3.1: an established estimate kept as Provisional after a missed predicted day change. All dates and
 * times are synthetic; only the intervals follow a reported case: latest accepted live day change 5 Feb 2031
 * 17:30 UTC (9 days left), two of three accepted ones consistent, dropped on time at 7 Feb 17:40 UTC,
 * 7 observations, expiration 14 Feb 2031 17:30 UTC (19:30 Helsinki).
 */
public class RetainedEstimateTest extends PluginTestHarness
{
	private static final long D = 86400L;
	private static final long LATEST = t("2031-02-05T17:30:00Z");
	private static final long EXP = t("2031-02-14T17:30:00Z");
	private static final long DROPPED = t("2031-02-07T17:40:00Z");
	private static final String OBSERVATIONS = "13,12," + t("2031-02-02T20:05:43Z") + ",0,LOGIN,0;"
		+ "12,11," + t("2031-02-03T17:15:43Z") + ",1,SESSION,1;" // accepted, at another time of day
		+ "11,10," + (LATEST - D) + ",1,SESSION,1;10,9," + LATEST + ",1,SESSION,1;"
		+ "9,8," + t("2031-02-06T19:35:43Z") + ",0,LOGIN,0;8,8," + t("2031-02-07T13:35:43Z") + ",0,HOP,0;"
		+ "8,7," + t("2031-02-08T03:35:43Z") + ",0,LOGIN,0";
	private static final String INCIDENT = "3|1|0,0|ROLLOVER_MISSED," + DROPPED + ",0,0|" + OBSERVATIONS;
	private static final String BR = "</br>";

	private static long t(String iso)
	{
		return Instant.parse(iso).getEpochSecond();
	}

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.parse("2031-02-08T04:24:18Z"), ZoneOffset.UTC);
	}

	private long now()
	{
		return clock.instant().getEpochSecond();
	}

	private void seed(String smart, int lastKnownDays)
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, smart);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, Integer.toString(lastKnownDays));
	}

	private SmartTracker saved()
	{
		return SmartTracker.parse(savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
	}

	private String stored()
	{
		return savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY);
	}

	private void loginSettled(int days)
	{
		gameDays = days;
		login(A);
		refreshTicks(120);
	}

	/** The incident, logged in at 04:24:18 with the game's 7 days and settled at 04:26:18. */
	private void incident()
	{
		seed(INCIDENT, 7);
		loginSettled(7);
	}

	private void assertRetained(String what)
	{
		SmartTracker s = saved();
		assertTrue(what, s.timingUncertain());
		assertEquals(what, SmartTracker.Confidence.PROVISIONAL, s.confidence());
		assertEquals(what + ": the expiration does not move", EXP, s.estimatedExpiry());
		assertEquals(what, 3, s.acceptedCount());
		assertEquals(what, SmartTracker.Invalidation.ROLLOVER_MISSED, s.getInvalidation());
		assertEquals(what, TrackingStatus.SMART_PROVISIONAL, plugin.currentStatus());
		assertTrue(what + ": " + widgetText, widgetText.contains("~"));
	}

	private static String hms(long remaining)
	{
		return remaining / D + "d " + remaining % D / 3600 + "h " + remaining % 3600 / 60 + "m";
	}

	// --- The reported incident ---

	@Test
	public void reportedIncidentIsKeptAsProvisional()
	{
		config.put(G + ".showSmartSeconds", "true");
		config.put(G + ".membershipLayout", "TWO_LINES");
		seed(INCIDENT, 7);
		gameDays = 7;
		login(A);
		plugin.localZone = () -> ZoneId.of("Europe/Helsinki");
		refreshTicks(120);
		assertEquals(t("2031-02-08T04:26:18Z"), now());
		assertRetained("incident");
		assertEquals("the saved data is not rewritten", INCIDENT, stored());
		assertEquals(7, saved().getObservations().size());
		assertTrue("Two lines and Seconds (Smart): " + widgetText, widgetText.contains("6d 13h 3m 42s"));
		assertEquals(widgetText, 2, widgetText.split("<br>", -1).length);

		String tooltip = plugin.currentTooltip();
		assertTrue(tooltip, tooltip.contains("Mode: Smart Tracking" + BR + "Status: Provisional"));
		assertTrue(tooltip, tooltip.contains("Estimated expiration:" + BR + "14 Feb 2031, 19:30 (UTC+02:00)"));
		assertTrue(tooltip, tooltip.contains("Learning progress: on hold" + BR + "A predicted day change did not come;" + BR
			+ "kept from earlier day changes." + BR + "~ Provisional, not a confirmed expiration" + BR
			+ "Day changes seen live: 3"));
		assertFalse("no next prediction: " + tooltip, tooltip.contains("day change:"));
		assertFalse(tooltip, tooltip.contains("2 of 2"));
		assertFalse(tooltip, tooltip.contains("Previous estimate dropped"));

		refreshTicks(3600);
		assertRetained("an hour later: never Estimated by itself");
		assertEquals(INCIDENT, stored());
	}

	@Test
	public void retainedExpirationIsStableAcrossLifecycleEvents()
	{
		incident();
		restartPlugin();
		assertRetained("restart");
		logout();
		loginSettled(7);
		assertRetained("logout and login");
		disablePlugin();
		enablePlugin();
		refreshTicks(130);
		assertRetained("disable and enable");
		hop();
		refreshTicks(130);
		assertRetained("world hop");
		suspendComputer(Duration.ofHours(5));
		plugin.scheduleRefresh();
		connectionLostAndBack(5, 7);
		refreshTicks(130);
		assertRetained("computer sleep");
		assertEquals("nothing rewritten", INCIDENT, stored());
		assertTrue(widgetText, widgetText.contains(hms(EXP - now())));
	}

	@Test
	public void retainedAcrossAnOrdinaryOfflinePeriod()
	{
		incident();
		logout();
		restartPlugin();
		clock.advance(Duration.ofSeconds(t("2031-02-10T07:35:43Z") - now())); // 2 days later: 5 days
		loginSettled(5);
		assertRetained("2 days offline");
		assertTrue(widgetText, widgetText.contains(hms(EXP - now())));
	}

	// --- Startup ordering and fresh data ---

	@Test
	public void notShownWithoutGameDays()
	{
		seed(INCIDENT, 7);
		loginSettled(0);
		assertFalse(widgetHistory.toString(), String.join("|", widgetHistory).contains("~"));
		serverSetsDays(7);
		assertRetained("once the game's days arrive");
	}

	@Test
	public void incompatibleDaysAtStartupAreNeverShownEvenBriefly()
	{
		seed(INCIDENT, 4);
		gameDays = 4; // the timeline says 7
		login(A);
		refreshTicks(5);
		assertFalse("no brief countdown: " + widgetHistory, String.join("|", widgetHistory).contains("~"));
		assertEquals(SmartTracker.Confidence.INSUFFICIENT_DATA, saved().confidence());
		assertEquals(SmartTracker.Invalidation.DAY_MISMATCH, saved().getInvalidation());
		assertEquals(TrackingStatus.SMART_INSUFFICIENT_DATA, plugin.currentStatus());
	}

	@Test
	public void incompatibleDaysAfterRetentionDropItWhileTheFlagIsSet()
	{
		incident();
		serverSetsDays(5); // two below the timeline
		assertEquals(SmartTracker.Confidence.INSUFFICIENT_DATA, saved().confidence());
		assertEquals(SmartTracker.Invalidation.DAY_MISMATCH, saved().getInvalidation());
		assertEquals("Membership: 5 days left", widgetText);
		assertEquals("observations kept", 3, saved().acceptedCount());
	}

	@Test
	public void dayCheckStillRunsOnARetainedTrackerItself()
	{
		SmartTracker s = SmartTracker.parse(INCIDENT);
		assertTrue(s.timingUncertain());
		assertFalse("fits", s.checkProvisional(7, t("2031-02-08T04:26:18Z")));
		assertTrue("does not fit", s.checkProvisional(9, t("2031-02-08T04:26:18Z")));
		assertEquals(SmartTracker.Confidence.INSUFFICIENT_DATA, s.confidence());
		assertFalse(s.timingUncertain());
	}

	// --- The retained expiration itself ---

	@Test
	public void reachingTheRetainedExpirationNeverClaimsExpiry()
	{
		incident();
		logout();
		clock.advance(Duration.ofSeconds(EXP - 3600 - now()));
		loginSettled(1);
		assertRetained("an hour before");
		refreshTicks((int) (EXP - now()));
		assertEquals("at the expiration: whole days, no countdown", "Membership: <col=ff0000>1 day left</col>", widgetText);
		assertFalse(widgetText.contains("-"));
		assertEquals(TrackingStatus.SMART_PROVISIONAL, plugin.currentStatus());
		refreshTicks((int) SmartTracker.CONTRADICTION_GRACE_SECONDS - 1);
		assertEquals("within the grace period", SmartTracker.Confidence.PROVISIONAL, saved().confidence());
		refreshTicks(1);
		assertEquals("grace passed: dropped", SmartTracker.Confidence.INSUFFICIENT_DATA, saved().confidence());
		assertEquals(SmartTracker.Invalidation.ENDED_WITH_DAYS_LEFT, saved().getInvalidation());
		assertEquals("Membership: <col=ff0000>1 day left</col>", widgetText);
		verify(notifier, never()).notify(contains("likely expired"));
		assertNull("no expiry marker from an estimate", savedFor(A, AccountMembershipStore.EXPIRED_AT_KEY));
		assertTrue(widgetHistory.toString(), !String.join("|", widgetHistory).contains("Likely expired"));
	}

	@Test
	public void theGameEndingMembershipIsStillConfirmed()
	{
		incident();
		logout();
		clock.advance(Duration.ofSeconds(EXP - 600 - now()));
		loginSettled(1);
		refreshTicks(600);
		serverSetsDays(0); // the game itself ends membership, seen live
		assertEquals(TrackingStatus.EXPIRED, plugin.currentStatus());
	}

	// --- New evidence ---

	@Test
	public void liveDayChangeAtTheLearnedTimeRestoresEstimated()
	{
		incident();
		logout();
		clock.advance(Duration.ofSeconds(t("2031-02-08T17:25:43Z") - now()));
		loginSettled(7);
		refreshTicks((int) (LATEST + 3 * D + 20 - now()));
		serverSetsDays(6); // 20 s after the learned time
		assertEquals(SmartTracker.Confidence.ESTIMATED, saved().confidence());
		assertFalse(saved().timingUncertain());
		assertEquals(4, saved().acceptedCount());
		assertEquals("re-anchored to the new evidence", LATEST + 3 * D + 20 + 6 * D, saved().estimatedExpiry());
	}

	@Test
	public void liveDayChangeAtAnotherTimeReanchorsAsProvisional()
	{
		incident();
		logout();
		clock.advance(Duration.ofSeconds(t("2031-02-08T16:35:43Z") - now()));
		loginSettled(7);
		refreshTicks((int) (t("2031-02-08T19:05:43Z") - now())); // past the old prediction: no new verdict
		assertTrue(saved().timingUncertain());
		serverSetsDays(6);
		assertEquals(SmartTracker.Confidence.PROVISIONAL, saved().confidence());
		assertFalse(saved().timingUncertain());
		assertEquals(t("2031-02-08T19:05:43Z") + 6 * D, saved().estimatedExpiry());
		assertTrue(plugin.currentTooltip(), plugin.currentTooltip().contains("Re-anchored to the latest day change"));
	}

	@Test
	public void lateVerdictRecoveryStillRestoresEstimatedOnce()
	{
		seed(INCIDENT.replace("ROLLOVER_MISSED," + DROPPED, "ROLLOVER_MISSED," + t("2031-02-08T02:56:13Z")), 7);
		loginSettled(7);
		assertEquals(SmartTracker.Confidence.ESTIMATED, saved().confidence());
		assertEquals(EXP, saved().estimatedExpiry());
		String afterRecovery = stored();
		refreshTicks(3600);
		assertEquals("no restore/drop loop", afterRecovery, stored());
	}

	// --- Not retained ---

	@Test
	public void onlyEstablishedMissedRolloverEstimatesAreRetained()
	{
		String one = "10,9," + LATEST + ",1,SESSION,1";
		String[][] cases = {
			{"one accepted day change", "3|1|0,0|ROLLOVER_MISSED," + DROPPED + ",0,0|" + one},
			{"day mismatch", "3|1|0,0|DAY_MISMATCH," + DROPPED + ",0,0|" + OBSERVATIONS},
			{"ended with days left", "3|1|0,0|ENDED_WITH_DAYS_LEFT," + DROPPED + ",0,0|" + OBSERVATIONS},
			{"dropped before the latest day change", "3|1|0,0|ROLLOVER_MISSED," + (LATEST - 60) + ",0,0|" + OBSERVATIONS},
			{"Bond estimate dropped", "3|0|0,0|ROLLOVER_MISSED," + DROPPED + "," + (LATEST - D) + ",14|"},
		};
		for (String[] c : cases)
		{
			SmartTracker s = SmartTracker.parse(c[1]);
			assertFalse(c[0], s.timingUncertain());
			assertTrue(c[0] + ": " + s.confidence(), s.confidence() == SmartTracker.Confidence.INSUFFICIENT_DATA
				|| s.confidence() == SmartTracker.Confidence.LEARNING);
			assertEquals(c[0], -1, s.estimatedExpiry());
		}
	}

	@Test
	public void extensionStartsANewPeriod()
	{
		incident();
		serverSetsDays(7 + 14);
		assertEquals(0, saved().acceptedCount());
		assertFalse(saved().timingUncertain());
		verify(notifier, times(1)).notify(contains("increased by 14 days"));
	}

	@Test
	public void pendingActivationTakesPrecedence()
	{
		seed(INCIDENT, 0);
		saveFor(A, AccountMembershipStore.PENDING_ACTIVATION_KEY, t("2031-02-08T03:35:43Z") + ",14");
		loginSettled(14);
		assertFalse("the old period's estimate is not kept", saved().timingUncertain());
		assertNull(savedFor(A, AccountMembershipStore.PENDING_ACTIVATION_KEY));
	}

	// --- Display settings and notifications ---

	@Test
	public void showEstimatedCountdownOffShowsWholeDays()
	{
		config.put(G + ".showEstimate", "false");
		incident();
		assertEquals(TrackingStatus.SMART_PROVISIONAL, plugin.currentStatus());
		assertFalse(widgetText, widgetText.contains("~"));
		assertEquals(EXP, saved().estimatedExpiry());
	}

	@Test
	public void retentionSendsNoNotifications()
	{
		incident();
		restartPlugin();
		logout();
		loginSettled(7);
		refreshTicks(600);
		verify(notifier, never()).notify(anyString());
	}

}
