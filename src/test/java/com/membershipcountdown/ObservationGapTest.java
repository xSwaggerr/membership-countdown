package com.membershipcountdown;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import net.runelite.api.GameState;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

/**
 * 1.3.1: Smart Tracking across offline periods, computer sleep and clock jumps, the preserved live-miss
 * safeguard and the recovery of estimates dropped by a late missed-rollover verdict. Synthetic data only.
 *
 * <p>Model: three live day changes at 17:30:00 UTC (3-5 Feb 2031, synthetic), the latest leaving 9 days, so the
 * estimate is 14 Feb 2031 17:30 UTC. The server lowers the day count at 17:30:00 UTC. {@link #advance} is
 * time passing while the plugin keeps running; {@link #suspendComputer} is the computer sleeping.
 */
public class ObservationGapTest extends PluginTestHarness
{
	private static final long D = 86400L;
	private static final long EXP = t("2031-02-14T17:30:00Z");
	private static final long LATEST = t("2031-02-05T17:30:00Z");
	private static final String ROLLOVERS = "12,11," + (LATEST - 2 * D) + ",1,SESSION,1;11,10," + (LATEST - D)
		+ ",1,SESSION,1;10,9," + LATEST + ",1,SESSION,1";

	private static long t(String iso)
	{
		return Instant.parse(iso).getEpochSecond();
	}

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(LATEST + 3600), ZoneOffset.UTC);
	}

	private long now()
	{
		return clock.instant().getEpochSecond();
	}

	/** The server's whole days at {@code when} (rounded up, as the game shows them). */
	private static int daysAt(long when)
	{
		return (int) Math.max(0, Math.floorDiv(EXP - when + D - 1, D));
	}

	private void seed(String smartData, int lastKnownDays)
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, smartData);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, Integer.toString(lastKnownDays));
	}

	private void seedEstimated()
	{
		seed("1|0|" + ROLLOVERS, 9);
	}

	/** The estimate as 1.3.0 saved it after dropping it at {@code droppedAt}. */
	private void seedDropped(String reason, long droppedAt, int lastKnownDays)
	{
		seed("3|1|0,0|" + reason + "," + droppedAt + ",0,0|" + ROLLOVERS, lastKnownDays);
	}

	private SmartTracker saved()
	{
		return SmartTracker.parse(savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
	}

	/** Moves game time without a refresh (positioning before a login). */
	private void jumpTo(long when)
	{
		clock.advance(Duration.ofSeconds(when - now()));
	}

	/** Off: the server keeps reporting what a test set, instead of the timeline's days. */
	private boolean serverFollowsTimeline = true;

	/** The plugin keeps running until {@code when}; while logged in the server lowers the days on time. */
	private void runUntil(long when, int stepSeconds)
	{
		while (now() < when)
		{
			advance(Duration.ofSeconds(Math.min(stepSeconds, when - now())));
			if (serverFollowsTimeline && gameState == GameState.LOGGED_IN && gameDays > 0 && daysAt(now()) != gameDays)
			{
				serverSetsDays(daysAt(now()));
			}
		}
	}

	private void runUntil(long when)
	{
		runUntil(when, 60);
	}

	private void loginAt(long when, int days)
	{
		jumpTo(when);
		gameDays = days;
		login(A);
	}

	/** Logged in at {@code when} with the server's current days, then settled. */
	private void loginSettled(long when)
	{
		loginAt(when, daysAt(when));
		runUntil(when + 180);
	}

	private static String countdown(long remaining)
	{
		return "~" + remaining / D + "d " + remaining % D / 3600 + "h " + remaining % 3600 / 60 + "m";
	}

	private void assertEstimateKept(String what, int accepted)
	{
		SmartTracker s = saved();
		assertEquals(what, SmartTracker.Confidence.ESTIMATED, s.confidence());
		assertEquals(what + ": the estimated expiration does not move", EXP, s.estimatedExpiry());
		assertEquals(what + ": no fabricated live day changes", accepted, s.acceptedCount());
		assertEquals(what, TrackingStatus.SMART_ESTIMATED, plugin.currentStatus());
		assertTrue(what + ": " + widgetText, widgetText.contains(countdown(EXP - now())));
	}

	private void offline(String what, String closedAt, String backAt)
	{
		seedEstimated();
		long closed = t(closedAt);
		loginSettled(closed - 600);
		runUntil(closed);
		logout();
		restartPlugin();
		jumpTo(t(backAt));
		loginSettled(t(backAt));
		assertEstimateKept(what, 3);
	}

	// --- A. Ordinary offline periods: the estimate is a fixed point in time ---

	@Test
	public void offlineOneHourWithoutADayChange()
	{
		offline("1 h offline", "2031-02-07T08:36:00Z", "2031-02-07T09:36:00Z");
	}

	@Test
	public void offlineEightHoursWithoutADayChange()
	{
		offline("8 h offline", "2031-02-07T00:36:00Z", "2031-02-07T08:36:00Z");
	}

	@Test
	public void offlineEightHoursAcrossADayChange()
	{
		offline("8 h offline across 17:30", "2031-02-07T12:36:00Z", "2031-02-07T20:36:00Z");
	}

	@Test
	public void offlineTwelveHours()
	{
		offline("12 h offline", "2031-02-07T12:36:00Z", "2031-02-08T00:36:00Z");
	}

	@Test
	public void offlineOneDay()
	{
		offline("24 h offline", "2031-02-06T12:36:00Z", "2031-02-07T12:36:00Z");
	}

	@Test
	public void offlineTwoDays()
	{
		offline("48 h offline", "2031-02-06T12:36:00Z", "2031-02-08T12:36:00Z");
	}

	@Test
	public void offlineThreeDaysAcrossSeveralDayChanges()
	{
		offline("72 h offline", "2031-02-06T12:36:00Z", "2031-02-09T12:36:00Z");
	}

	@Test
	public void offlineSevenDaysWithMembershipStillActive()
	{
		offline("7 days offline", "2031-02-05T22:36:00Z", "2031-02-12T22:36:00Z");
	}

	@Test
	public void offlineOvernightAsInTheReport()
	{
		offline("closed in the evening, back at 04:57 Helsinki", "2031-02-07T18:36:00Z", "2031-02-08T02:57:00Z");
	}

	@Test
	public void unexpectedTerminationThenRestart()
	{
		seedEstimated();
		loginSettled(t("2031-02-07T12:36:00Z"));
		gameState = GameState.LOGIN_SCREEN; // the client process is gone: no logout event, no shutDown
		widgetText = NATIVE; // a new client starts with the game's own line
		killAndRestart();
		jumpTo(t("2031-02-08T07:36:00Z"));
		loginSettled(t("2031-02-08T07:36:00Z"));
		assertEstimateKept("after a crash", 3);
	}

	// --- B. Computer sleep and paused execution while logged in ---

	@Test
	public void shortPauseKeepsLiveObservation()
	{
		seedEstimated();
		loginSettled(t("2031-02-07T17:16:00Z"));
		suspendComputer(Duration.ofSeconds(30)); // below the gap threshold
		plugin.scheduleRefresh();
		assertEquals(TrackingStatus.SMART_ESTIMATED, plugin.currentStatus());
		runUntil(t("2031-02-07T17:36:00Z"), 1);
		assertEquals("the 17:30 drop still counts as seen live", 4, saved().acceptedCount());
		assertEquals(SmartTracker.Confidence.ESTIMATED, saved().confidence());
	}

	@Test
	public void tenHourSleepAcrossADayChangeKeepsTheEstimate()
	{
		seedEstimated();
		loginSettled(t("2031-02-07T16:36:00Z"));
		suspendComputer(Duration.ofSeconds(t("2031-02-08T02:57:00Z") - now())); // day change at 17:30 unseen
		plugin.scheduleRefresh(); // first refresh after waking: still LOGGED_IN with yesterday's 8 days
		assertEquals("1.3.0 dropped it here", SmartTracker.Confidence.ESTIMATED, saved().confidence());
		assertEquals("not judged on the stale value", TrackingStatus.WAITING_FOR_GAME_DATA, plugin.currentStatus());
		runUntil(now() + 20);
		assertEquals(SmartTracker.Confidence.ESTIMATED, saved().confidence());

		connectionLostAndBack(5, 7);
		runUntil(now() + 180);
		assertEstimateKept("after the reconnect", 3);
		SmartTracker.Observation last = saved().getObservations().get(saved().getObservations().size() - 1);
		assertEquals("the unseen drop is recorded but not accepted", 7, last.newDays);
		assertTrue(!last.accepted);
	}

	@Test
	public void sleepLongerThanADayWithAnOutdatedDayCount()
	{
		seedEstimated();
		loginSettled(t("2031-02-06T18:36:00Z")); // 8 days
		suspendComputer(Duration.ofHours(30));
		plugin.scheduleRefresh();
		runUntil(now() + 30);
		assertEquals(SmartTracker.Confidence.ESTIMATED, saved().confidence());
		connectionLostAndBack(5, daysAt(now()));
		runUntil(now() + 180);
		assertEstimateKept("after 30 h asleep", 3);
	}

	@Test
	public void sleepOverTwoDaysDoesNotDropTheEstimateOnTheStaleValue()
	{
		seedEstimated();
		loginSettled(t("2031-02-06T18:36:00Z")); // 8 days
		suspendComputer(Duration.ofSeconds(t("2031-02-09T00:36:00Z") - now())); // truth: 6
		plugin.scheduleRefresh();
		serverTicks(10); // the client has not noticed the lost connection yet
		assertEquals("1.3.0 dropped it as a day mismatch", SmartTracker.Confidence.ESTIMATED, saved().confidence());
		assertEquals(null, saved().getInvalidation());
		connectionLostAndBack(5, 6);
		runUntil(now() + 180);
		assertEstimateKept("after 54 h asleep", 3);
	}

	@Test
	public void stillConnectedAfterAPauseResumesAfterLiveServerTicks()
	{
		seedEstimated();
		loginSettled(t("2031-02-07T08:36:00Z"));
		suspendComputer(Duration.ofMinutes(5));
		plugin.scheduleRefresh();
		assertEquals(TrackingStatus.WAITING_FOR_GAME_DATA, plugin.currentStatus());
		runUntil(now() + 300); // refreshes alone are no evidence of a live connection
		assertEquals(TrackingStatus.WAITING_FOR_GAME_DATA, plugin.currentStatus());
		serverTicks(MembershipCountdownPlugin.RESUME_GAME_TICKS - 1);
		assertEquals(TrackingStatus.WAITING_FOR_GAME_DATA, plugin.currentStatus());
		serverTicks(1);
		assertEstimateKept("an unchanged value can be current", 3);
		runUntil(t("2031-02-07T17:36:00Z"), 1);
		assertEquals("a later drop is seen live again", 4, saved().acceptedCount());
	}

	@Test
	public void repeatedPausesThenReconnect()
	{
		seedEstimated();
		loginSettled(t("2031-02-07T07:36:00Z"));
		suspendComputer(Duration.ofHours(3));
		serverTicks(20);
		suspendComputer(Duration.ofHours(4));
		serverTicks(20);
		suspendComputer(Duration.ofHours(5)); // across 17:30
		serverTicks(20);
		assertEquals(SmartTracker.Confidence.ESTIMATED, saved().confidence());
		connectionLostAndBack(5, daysAt(now()));
		runUntil(now() + 180);
		assertEstimateKept("after three pauses", 3);
	}

	@Test
	public void pauseJustBeforeTheVerdictWithTheDropQueued()
	{
		seedEstimated();
		loginSettled(t("2031-02-07T17:16:00Z"));
		runUntil(t("2031-02-07T17:29:00Z"), 1);
		suspendComputer(Duration.ofMinutes(20)); // past 17:30 + 10 min grace
		gameDays = 7; // the server's update, received on waking
		serverSetsDays(7);
		assertEquals(SmartTracker.Confidence.ESTIMATED, saved().confidence());
		serverTicks(MembershipCountdownPlugin.RESUME_GAME_TICKS + 130);
		assertEstimateKept("drop arrived during the pause", 3);
	}

	@Test
	public void pauseRightAfterAnAcceptedDayChange()
	{
		seedEstimated();
		loginSettled(t("2031-02-07T17:16:00Z"));
		runUntil(t("2031-02-07T17:32:00Z"), 1);
		assertEquals(4, saved().acceptedCount());
		long expiry = saved().estimatedExpiry();
		suspendComputer(Duration.ofHours(30));
		plugin.scheduleRefresh();
		connectionLostAndBack(5, daysAt(now()));
		runUntil(now() + 180);
		assertEquals(SmartTracker.Confidence.ESTIMATED, saved().confidence());
		assertEquals(expiry, saved().estimatedExpiry());
		assertEquals(4, saved().acceptedCount());
	}

	@Test
	public void freshDaysThatContradictTheEstimateStillDropIt()
	{
		seedEstimated();
		loginSettled(t("2031-02-07T08:36:00Z"));
		suspendComputer(Duration.ofHours(10));
		plugin.scheduleRefresh();
		serverFollowsTimeline = false;
		connectionLostAndBack(5, 3); // the game really reports 3 days
		runUntil(now() + 30);
		assertEquals(SmartTracker.Confidence.INSUFFICIENT_DATA, saved().confidence());
		assertEquals(SmartTracker.Invalidation.DAY_MISMATCH, saved().getInvalidation());
	}

	// --- C. Time sources ---

	private void assertInterruptedBy(Runnable jump)
	{
		seedEstimated();
		loginSettled(t("2031-02-07T08:36:00Z"));
		jump.run();
		plugin.scheduleRefresh();
		assertEquals(TrackingStatus.WAITING_FOR_GAME_DATA, plugin.currentStatus());
		serverTicks(MembershipCountdownPlugin.RESUME_GAME_TICKS);
		assertEquals(TrackingStatus.SMART_ESTIMATED, plugin.currentStatus());
		assertEquals(EXP, saved().estimatedExpiry());
	}

	@Test
	public void forwardSystemClockJumpIsNotContinuousObservation()
	{
		assertInterruptedBy(() -> adjustSystemClock(Duration.ofHours(2)));
	}

	@Test
	public void backwardSystemClockJumpInterruptsObservation()
	{
		assertInterruptedBy(() -> adjustSystemClock(Duration.ofHours(-2)));
	}

	@Test
	public void sleepCountedByTheMonotonicClockIsDetected()
	{
		assertInterruptedBy(() -> suspendComputer(Duration.ofHours(3), true));
	}

	@Test
	public void monotonicGapAloneIsDetected()
	{
		assertInterruptedBy(() -> executionMonoNanos += Duration.ofMinutes(5).toNanos());
	}

	@Test
	public void smallSchedulingDelayIsNotAGap()
	{
		seedEstimated();
		loginSettled(t("2031-02-07T08:36:00Z"));
		suspendComputer(Duration.ofSeconds(20), true);
		plugin.scheduleRefresh();
		assertEquals(TrackingStatus.SMART_ESTIMATED, plugin.currentStatus());
	}

	@Test
	public void pluginRestartStartsANewBaseline()
	{
		seedEstimated();
		loginSettled(t("2031-02-07T08:36:00Z"));
		disablePlugin();
		suspendComputer(Duration.ofHours(2));
		enablePlugin();
		runUntil(now() + 180);
		assertEstimateKept("re-enabled", 3);
	}

	// --- D. Login timing and delayed data ---

	@Test
	public void delayedDataAtLogin()
	{
		seedEstimated();
		loginAt(t("2031-02-08T02:57:00Z"), 0);
		runUntil(now() + 30);
		serverSetsDays(7);
		runUntil(now() + 300);
		assertEstimateKept("value arrived 30 s late", 3);
	}

	@Test
	public void hopAcrossTheDayChange()
	{
		seedEstimated();
		loginSettled(t("2031-02-07T17:21:00Z"));
		runUntil(t("2031-02-07T17:29:00Z"));
		gameDays = 7;
		hop();
		runUntil(t("2031-02-07T17:51:00Z"));
		assertEstimateKept("hop across 17:30", 3);
	}

	@Test
	public void logoutAcrossTheDayChange()
	{
		seedEstimated();
		loginSettled(t("2031-02-07T17:21:00Z"));
		logout();
		jumpTo(t("2031-02-07T17:56:00Z"));
		loginSettled(t("2031-02-07T17:56:00Z"));
		assertEstimateKept("logout across 17:30", 3);
	}

	@Test
	public void loginJustBeforeTheDayChangeSeesItLive()
	{
		seedEstimated();
		loginAt(t("2031-02-07T17:26:00Z"), 8);
		runUntil(t("2031-02-07T17:46:00Z"), 1);
		assertEquals(4, saved().acceptedCount());
		assertEquals(SmartTracker.Confidence.ESTIMATED, saved().confidence());
	}

	@Test
	public void loginJustAfterTheDayChange()
	{
		seedEstimated();
		loginSettled(t("2031-02-07T17:32:00Z"));
		runUntil(now() + 900);
		assertEstimateKept("login 2 min after 17:30", 3);
	}

	// --- E. A real miss, watched continuously, still drops the estimate on time ---

	@Test
	public void continuouslyWatchedMissIsStillDetectedOnTime()
	{
		seedEstimated();
		loginAt(t("2031-02-07T17:06:00Z"), 8);
		long verdictDue = t("2031-02-07T17:30:00Z") + SmartTracker.CONTRADICTION_GRACE_SECONDS;
		refreshTicks((int) (verdictDue - 1 - now())); // every second, the server never lowers the days
		assertEquals("within the grace period", SmartTracker.Confidence.ESTIMATED, saved().confidence());
		refreshTicks(1);
		// The verdict comes on time. 1.3.1: the established estimate is kept as Provisional (it used to be dropped
		// to whole days here), with the same expiration and the contradiction still recorded.
		assertEquals(SmartTracker.Invalidation.ROLLOVER_MISSED, saved().getInvalidation());
		assertTrue(saved().timingUncertain());
		assertEquals(SmartTracker.Confidence.PROVISIONAL, saved().confidence());
		assertEquals(EXP, saved().estimatedExpiry());
		assertTrue(widgetText, widgetText.contains(countdown(EXP - now())));

		// The next morning the days fit, but an on-time verdict never regains Estimated by itself.
		logout();
		jumpTo(t("2031-02-08T02:57:00Z"));
		loginAt(now(), 7);
		runUntil(now() + 600);
		assertEquals(SmartTracker.Confidence.PROVISIONAL, saved().confidence());
		assertTrue(saved().timingUncertain());
		// Recovery as before: the next live day change.
		runUntil(t("2031-02-08T17:36:00Z"), 1);
		assertEquals(SmartTracker.Confidence.ESTIMATED, saved().confidence());
		assertEquals(4, saved().acceptedCount());
	}

	// --- F. Recovering an estimate dropped by a late (unwatched) verdict ---

	@Test
	public void reportedIncidentLateVerdictIsRecovered()
	{
		// Variant A: dropped at 04:56 Helsinki, 9 h after the 19:30 prediction + 10 min: no live watch does that.
		seedDropped("ROLLOVER_MISSED", t("2031-02-08T02:56:30Z"), 7);
		loginAt(t("2031-02-08T02:57:00Z"), 7);
		runUntil(now() + 60);
		// Before the session settles only the kept Provisional estimate shows; recovery to Estimated comes after.
		assertEquals("not before the session settles", SmartTracker.Confidence.PROVISIONAL, saved().confidence());
		assertTrue(saved().timingUncertain());
		runUntil(now() + 120);
		assertEstimateKept("recovered", 3);
		assertEquals("no observation added", 3, saved().getObservations().size());
		assertEquals("the reason stays as history", SmartTracker.Invalidation.ROLLOVER_MISSED, saved().getInvalidation());
		String tooltip = plugin.currentTooltip();
		for (String line : new String[]{"Status: Estimated", "Learning progress: 2 of 2", "Day changes seen live: 3",
			"Estimated expiration:</br>14 Feb 2031, 17:30 (UTC)", "~ Estimated time, not exact"})
		{
			assertTrue(line + " in " + tooltip, tooltip.contains(line));
		}

		String stored = savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY);
		runUntil(now() + 3600);
		assertEquals("no repeated writes or oscillation", stored, savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
		logout();
		restartPlugin();
		loginSettled(now() + 60);
		assertEstimateKept("after a restart", 3);
	}

	@Test
	public void reportedIncidentOnTimeVerdictIsNotRecovered()
	{
		// Variant B: dropped 1 s after 19:30 + 10 min Helsinki, exactly as live watching drops it.
		seedDropped("ROLLOVER_MISSED", t("2031-02-07T17:40:01Z"), 7);
		loginSettled(t("2031-02-08T02:57:00Z"));
		runUntil(now() + 3600);
		// 1.3.1: kept as Provisional (was Insufficient data), never Estimated by itself.
		assertEquals(SmartTracker.Confidence.PROVISIONAL, saved().confidence());
		assertTrue(saved().timingUncertain());
		assertEquals(TrackingStatus.SMART_PROVISIONAL, plugin.currentStatus());
		assertEquals(EXP, saved().estimatedExpiry());
		runUntil(t("2031-02-08T17:36:00Z"), 1);
		assertEquals("the next live day change restores it, as in 1.3.0", SmartTracker.Confidence.ESTIMATED,
			saved().confidence());
	}

	@Test
	public void ambiguouslyLateVerdictIsNotRecovered()
	{
		seedDropped("ROLLOVER_MISSED", t("2031-02-07T17:55:00Z"), 7); // 15 min late: could be lag
		loginSettled(t("2031-02-08T02:57:00Z"));
		assertEquals("kept as Provisional, not recovered to Estimated", SmartTracker.Confidence.PROVISIONAL,
			saved().confidence());
		assertTrue(saved().timingUncertain());
	}

	@Test
	public void lateVerdictAcrossMidnightAndDaysIsRecovered()
	{
		seedDropped("ROLLOVER_MISSED", t("2031-02-08T01:36:00Z"), 6);
		loginSettled(t("2031-02-09T08:36:00Z"));
		assertEstimateKept("recovered a day later", 3);
	}

	@Test
	public void verdictWholeDaysLateLooksOnTimeAndIsNotRecovered()
	{
		// Two days after the 5 Feb anchor + grace: indistinguishable from a live verdict, so kept dropped.
		seedDropped("ROLLOVER_MISSED", t("2031-02-07T17:40:02Z") + D, 6);
		loginSettled(t("2031-02-09T08:36:00Z"));
		assertEquals("kept as Provisional, not recovered to Estimated", SmartTracker.Confidence.PROVISIONAL,
			saved().confidence());
		assertTrue(saved().timingUncertain());
	}

	@Test
	public void lateVerdictWithIncompatibleDaysIsNotRecovered()
	{
		seedDropped("ROLLOVER_MISSED", t("2031-02-08T02:56:30Z"), 5);
		serverFollowsTimeline = false;
		loginAt(t("2031-02-08T02:57:00Z"), 5); // the timeline says 7
		runUntil(now() + 300);
		assertEquals(SmartTracker.Confidence.INSUFFICIENT_DATA, saved().confidence());
		// 1.3.1: the kept estimate is checked against the game's days, so the mismatch is now the recorded reason.
		assertEquals(SmartTracker.Invalidation.DAY_MISMATCH, saved().getInvalidation());
		assertTrue(widgetText, !widgetText.contains("~"));
	}

	@Test
	public void lateVerdictWithoutGameDaysIsNotRecovered()
	{
		seedDropped("ROLLOVER_MISSED", t("2031-02-08T02:56:30Z"), 7);
		loginAt(t("2031-02-08T02:57:00Z"), 0);
		runUntil(now() + 600);
		assertTrue("still contradicted: not recovered", saved().timingUncertain());
		assertNotEquals(SmartTracker.Confidence.ESTIMATED, saved().confidence());
		assertNotEquals("never shown without game days", TrackingStatus.SMART_PROVISIONAL, plugin.currentStatus());
		assertTrue(widgetText, !widgetText.contains("~"));
	}

	@Test
	public void lateVerdictOnAProvisionalEstimateRecoversOnlyToProvisional()
	{
		seed("3|1|0,0|ROLLOVER_MISSED," + t("2031-02-08T02:56:30Z") + ",0,0|10,9," + LATEST + ",1,SESSION,1", 7);
		loginSettled(t("2031-02-08T02:57:00Z"));
		assertEquals(SmartTracker.Confidence.PROVISIONAL, saved().confidence());
		assertEquals(EXP, saved().estimatedExpiry());
		assertEquals(1, saved().acceptedCount());
	}

	@Test
	public void otherDropReasonsAreNotRecovered()
	{
		long at = t("2031-02-08T02:57:00Z");
		for (String reason : new String[]{"DAY_MISMATCH", "ENDED_WITH_DAYS_LEFT"})
		{
			seedDropped(reason, t("2031-02-08T02:56:30Z"), 7);
			loginSettled(at);
			at += 3600;
			assertEquals(reason, SmartTracker.Confidence.INSUFFICIENT_DATA, saved().confidence());
			assertEquals(reason, reason, saved().getInvalidation().name());
			logout();
		}
	}

	@Test
	public void lateVerdictDoesNotOverrideAConfirmedExpiry()
	{
		seedDropped("ROLLOVER_MISSED", t("2031-02-08T02:56:30Z"), 7);
		saveFor(A, AccountMembershipStore.EXPIRED_AT_KEY, Long.toString(t("2031-02-08T02:36:00Z")));
		loginAt(t("2031-02-08T02:57:00Z"), 0);
		runUntil(now() + 600);
		assertTrue("still contradicted: not recovered", saved().timingUncertain());
		assertEquals(TrackingStatus.EXPIRED, plugin.currentStatus());
		assertTrue(widgetText, !widgetText.contains("~"));
	}

	@Test
	public void lateVerdictThenAnExtensionStartsANewPeriod()
	{
		seedDropped("ROLLOVER_MISSED", t("2031-02-08T02:56:30Z"), 7);
		loginSettled(t("2031-02-08T02:57:00Z"));
		assertEquals(SmartTracker.Confidence.ESTIMATED, saved().confidence());
		serverSetsDays(7 + 14);
		runUntil(now() + 60);
		assertNotEquals("the old period's estimate is not kept", SmartTracker.Confidence.ESTIMATED, saved().confidence());
		assertEquals(0, saved().acceptedCount());
	}

	@Test
	public void lateVerdictInARunningSessionIsRestoredOnceThenJudgedOnTime()
	{
		// Watched in Automatic mode, the server never lowers the days (a real miss); Smart is chosen hours later.
		seedEstimated();
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		serverFollowsTimeline = false;
		loginAt(t("2031-02-07T17:06:00Z"), 8);
		runUntil(t("2031-02-08T02:36:00Z"));
		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		runUntil(now() + 5);
		// The late verdict is indistinguishable from a sleeping computer's: restored once, without repeating.
		assertEquals(SmartTracker.Confidence.ESTIMATED, saved().confidence());
		String stored = savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY);
		runUntil(t("2031-02-08T17:16:00Z"));
		assertEquals("no verdict-restore loop", stored, savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
		// The next predicted day change, watched live, does not come either: dropped again (the days no longer fit
		// either), and it stays dropped.
		runUntil(t("2031-02-08T17:41:00Z"), 1);
		assertEquals(SmartTracker.Confidence.INSUFFICIENT_DATA, saved().confidence());
		runUntil(now() + 3600);
		assertEquals(SmartTracker.Confidence.INSUFFICIENT_DATA, saved().confidence());
	}
}
