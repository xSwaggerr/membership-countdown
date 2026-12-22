package com.membershipcountdown;

import com.membershipcountdown.SmartTracker.Confidence;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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
 * Phase 1 simulation: days of membership rollovers in milliseconds, using a controllable clock
 * and a fake varp 1780 on the real plugin (see PluginTestHarness). These scenarios check the
 * plugin's logic under the Smart Tracking model; they cannot tell whether the real server behaves
 * that way.
 */
public class SmartTrackingSimulationTest extends PluginTestHarness
{
	/** 2027-01-10T14:20:00Z. An arbitrary time of day: nothing assumes midnight UTC. */
	private static final long T0 = 1799590800L;
	private static final Duration DAY = Duration.ofDays(1);

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC);
	}

	private SmartTracker savedSmart(String profile)
	{
		return SmartTracker.parse(savedFor(profile, AccountMembershipStore.SMART_TRACKING_KEY));
	}

	/** 14 -> 13 -> 12 seen live, 24 h apart, ending exactly at the second rollover. */
	private void reachEstimate()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		login(A);
		advance(Duration.ofMinutes(5));
		serverSetsDays(13);
		advance(DAY);
		serverSetsDays(12);
	}

	@Test
	public void liveRolloversBuildConfidenceAndTheEstimate()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		login(A);
		assertEquals("learning: whole days only", NATIVE, widgetText);
		assertEquals(Confidence.LEARNING, savedSmart(A).confidence());

		advance(Duration.ofMinutes(5));
		serverSetsDays(13);
		assertEquals(Confidence.PROVISIONAL, savedSmart(A).confidence());
		assertEquals("V1.2.3: one observation already gives a provisional countdown", "Membership: ~13d 0h 0m", widgetText);

		advance(DAY);
		serverSetsDays(12);
		assertEquals(Confidence.ESTIMATED, savedSmart(A).confidence());
		assertEquals("Membership: ~12d 0h 0m", widgetText);

		advance(Duration.ofHours(6));
		assertEquals("Membership: ~11d 18h 0m", widgetText);

		advance(Duration.ofHours(18));
		serverSetsDays(11);
		assertEquals(3, savedSmart(A).acceptedCount());
		assertEquals("Membership: ~11d 0h 0m", widgetText);
		assertFalse("estimates never show seconds", widgetText.matches(".*\\d+s.*"));
	}

	@Test
	public void dropNoticedAtLoginIsRejected()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		login(A);
		logout();
		advance(DAY);
		gameDays = 13;
		login(A);
		SmartTracker smart = savedSmart(A);
		assertEquals(1, smart.getObservations().size());
		assertEquals(0, smart.acceptedCount());
		assertEquals("LOGIN", smart.getObservations().get(0).context);
		assertEquals("Membership: 13 days left", widgetText);
	}

	@Test
	public void dropRightAfterAWorldHopIsRejected()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		login(A);
		advance(Duration.ofMinutes(10));
		hop();
		plugin.scheduleRefresh(); // 14 seen again after the hop
		advance(Duration.ofSeconds(30));
		serverSetsDays(13);
		SmartTracker smart = savedSmart(A);
		assertEquals(1, smart.getObservations().size());
		assertTrue("seen live", smart.getObservations().get(0).continuous);
		assertEquals("but within the 2-minute settle time", 0, smart.acceptedCount());
	}

	@Test
	public void missedPredictedRolloverKeepsTheEstimateUntilTheDaysNoLongerFit()
	{
		reachEstimate();
		assertTrue(widgetText.startsWith("Membership: ~"));
		long expiry = savedSmart(A).estimatedExpiry();
		advance(DAY.plusMinutes(11)); // predicted rollover + grace passed, counter still 12
		// 1.3.1: kept as Provisional with the same expiration (until 1.3.0: whole days at once).
		assertEquals(Confidence.PROVISIONAL, savedSmart(A).confidence());
		assertEquals(expiry, savedSmart(A).estimatedExpiry());
		assertTrue(widgetText, widgetText.startsWith("Membership: ~"));
		advance(DAY); // still 12 a day later: two more than the estimate, so it is dropped
		assertEquals(Confidence.INSUFFICIENT_DATA, savedSmart(A).confidence());
		assertEquals("Membership: 12 days left", widgetText);
	}

	@Test
	public void extensionClearsObservationsAndNotifiesOnce()
	{
		reachEstimate();
		serverSetsDays(26);
		verify(notifier).notify("Membership increased by 14 days.");
		assertEquals(0, savedSmart(A).acceptedCount());
		assertEquals("Membership: 26 days left", widgetText);

		restartPlugin();
		logout();
		login(A);
		verify(notifier, times(1)).notify(contains("increased"));
	}

	@Test
	public void extensionNoticedAtLoginReportsAMinimum()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		login(A);
		logout();
		advance(DAY.multipliedBy(3));
		gameDays = 25; // 14 - 3 offline days + 14 from a Bond = 25: only +11 is visible
		login(A);
		// V1.2.3: an increase seen only at login may be an extension or an offline renewal.
		verify(notifier).notify("The game now reports 25 membership days, 11 days more than when this character"
			+ " was last seen (extended or renewed while away).");
	}

	@Test
	public void estimateSurvivesARestart()
	{
		reachEstimate();
		advance(Duration.ofHours(6));
		logout();
		restartPlugin();
		login(A);
		assertEquals(Confidence.ESTIMATED, savedSmart(A).confidence());
		assertEquals("Membership: ~11d 18h 0m", widgetText);
	}

	@Test
	public void simulationOnOneCharacterLeavesOthersUntouched()
	{
		reachEstimate();
		logout();
		login(B);
		assertNull(savedFor(B, AccountMembershipStore.SMART_TRACKING_KEY));
		assertEquals("AUTOMATIC", savedFor(B, MembershipCountdownConfig.TRACKING_MODE_KEY));
		assertEquals("Membership: 12 days left", widgetText);
		assertEquals(Confidence.ESTIMATED, savedSmart(A).confidence());
	}

	@Test
	public void dayWarningsFireOnceAndNeverClaimAnHour()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		gameDays = 4;
		widgetText = "Membership: 4 days left";
		login(A);
		verify(notifier, never()).notify(anyString());

		advance(DAY);
		serverSetsDays(3);
		verify(notifier).notify("The game reports 3 days of membership left.");
		advance(DAY);
		serverSetsDays(2);
		advance(DAY);
		serverSetsDays(1);
		verify(notifier).notify("The game reports 1 day of membership left.");
		verify(notifier, times(2)).notify(anyString());
		verify(notifier, never()).notify(contains("hour"));

		restartPlugin();
		verify(notifier, times(2)).notify(anyString());
	}
}
