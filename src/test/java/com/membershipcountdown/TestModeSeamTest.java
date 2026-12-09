package com.membershipcountdown;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;
import static org.mockito.Mockito.verify;

/**
 * TEST MODE (Phase 2) isolation: simulated days and observations must never reach the real
 * per-character data, real varp changes must not leak into the simulation, and everything shown
 * must be labelled.
 */
public class TestModeSeamTest extends PluginTestHarness
{
	private static final long T0 = 1799590800L; // 2027-01-10T14:20:00Z
	private static final String SIM = MembershipCountdownPlugin.TEST_MODE_GROUP;

	private AdjustableClock simClock;
	private int simDays = 14;

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC);
	}

	private Map<String, String> realData(String profile)
	{
		Map<String, String> copy = new HashMap<>();
		config.forEach((k, v) ->
		{
			if (k.startsWith(profile + "." + G + "."))
			{
				copy.put(k, v);
			}
		});
		return copy;
	}

	private String simSaved(String key)
	{
		return config.get(A + "." + SIM + "." + key);
	}

	private void enterTestMode()
	{
		simClock = new AdjustableClock(Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC), 0);
		assertTrue(plugin.enterTestMode(simClock, () -> simDays));
	}

	/** What the TEST MODE plugin's "Simulate daily rollover" does, then one refresh tick. */
	private void simulatedRollover(Duration wait)
	{
		simClock.advance(wait);
		simDays--;
		plugin.scheduleRefresh();
	}

	@Test
	public void refusesWithoutALoggedInCharacter()
	{
		assertFalse(plugin.enterTestMode(new AdjustableClock(Clock.systemUTC(), 0), () -> 14));
		assertFalse(plugin.isTestModeActive());
	}

	@Test
	public void simulatedRolloversShowALabelledEstimateAndLeaveRealDataAlone()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		login(A);
		Map<String, String> before = realData(A);

		enterTestMode();
		assertEquals("TEST MODE: 14 days left", widgetText);
		simulatedRollover(Duration.ofMinutes(3));
		assertEquals("one rollover: provisional countdown", "TEST MODE: ~13d 0h 0m", widgetText);
		simulatedRollover(Duration.ofDays(1));
		assertEquals("TEST MODE: ~12d 0h 0m", widgetText);
		simClock.advance(Duration.ofHours(1));
		plugin.scheduleRefresh();
		assertEquals("TEST MODE: ~11d 23h 0m", widgetText);

		assertEquals("real per-character data untouched", before, realData(A));
		assertEquals(2, SmartTracker.parse(simSaved(AccountMembershipStore.SMART_TRACKING_KEY)).acceptedCount());
		assertNull(savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
	}

	@Test
	public void realGameValueChangesAreIgnoredWhileSimulating()
	{
		login(A);
		enterTestMode();
		serverSetsDays(5); // real varp 1780 changes
		assertEquals("TEST MODE: 14 days left", widgetText);
		assertEquals("14", savedFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY));
	}

	@Test
	public void exitRestoresRealDisplayAndKeepsSimulationSeparate()
	{
		login(A);
		enterTestMode();
		simulatedRollover(Duration.ofMinutes(3));
		plugin.exitTestMode();
		assertFalse(plugin.isTestModeActive());
		assertEquals(NATIVE, widgetText);
		assertEquals("13", simSaved(AccountMembershipStore.LAST_KNOWN_DAYS_KEY));
		assertEquals("14", savedFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY));
	}

	@Test
	public void simulatedNotificationsAreLabelled()
	{
		login(A);
		enterTestMode();
		simDays = 28;
		plugin.scheduleRefresh();
		verify(notifier).notify("[TEST MODE] Membership increased by 14 days.");
	}

	@Test
	public void simulatedHopRejectsTheNextQuickDrop()
	{
		login(A);
		enterTestMode();
		simClock.advance(Duration.ofMinutes(10));
		plugin.simulateWorldHop();
		simulatedRollover(Duration.ofSeconds(30));
		SmartTracker smart = SmartTracker.parse(simSaved(AccountMembershipStore.SMART_TRACKING_KEY));
		assertEquals(1, smart.getObservations().size());
		assertEquals(0, smart.acceptedCount());
	}

	@Test
	public void logoutLeavesTestModeAndClearOnlyRemovesSimulatedData()
	{
		login(A);
		enterTestMode();
		simulatedRollover(Duration.ofMinutes(3));
		assertNotNull(simSaved(AccountMembershipStore.SMART_TRACKING_KEY));
		Map<String, String> real = realData(A);
		plugin.clearTestModeData();
		assertNull(simSaved(AccountMembershipStore.SMART_TRACKING_KEY));
		assertEquals(real, realData(A));

		logout();
		assertFalse(plugin.isTestModeActive());
	}
}
