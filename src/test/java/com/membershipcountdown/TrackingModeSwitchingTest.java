package com.membershipcountdown;

import java.time.LocalDate;
import java.time.ZoneId;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

/**
 * Regression tests for the V1.1.0 bug where a character kept running the Manual countdown while
 * the settings panel showed Automatic. Runs the real plugin headlessly (see PluginTestHarness).
 */
public class TrackingModeSwitchingTest extends PluginTestHarness
{
	@Test
	public void manualToAutomatic()
	{
		saveManualExpiration(A);
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		login(A);
		assertTrue(widgetText, showsManualCountdown());

		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		plugin.scheduleRefresh();
		assertEquals(NATIVE, widgetText);
		assertEquals("AUTOMATIC", savedFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY));
		assertEquals("manual entry kept for later", MANUAL_DATE, savedFor(A, MembershipCountdownConfig.EXPIRY_DATE_KEY));
	}

	@Test
	public void automaticToManual()
	{
		saveManualExpiration(A);
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		login(A);
		assertEquals(NATIVE, widgetText);

		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		assertTrue(widgetText, showsManualCountdown());
	}

	@Test
	public void manualToSmartShowsWholeDaysWhileLearning()
	{
		saveManualExpiration(A);
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		login(A);
		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		plugin.scheduleRefresh();
		assertEquals(NATIVE, widgetText);
	}

	@Test
	public void automaticIgnoresExistingManualExpiration()
	{
		saveManualExpiration(A);
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		login(A);
		assertEquals(NATIVE, widgetText);
		assertFalse(showsManualCountdown());
	}

	@Test
	public void smartIgnoresExistingManualExpiration()
	{
		saveManualExpiration(A);
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		login(A);
		assertEquals(NATIVE, widgetText);
	}

	@Test
	public void automaticFollowsGameDaysAndRestoresNativeWithoutData()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		gameDays = 3;
		widgetText = "Membership: <col=ff0000>3 days left</col>";
		login(A);
		assertEquals("Membership: <col=ffff00>3 days left</col>", widgetText);

		// A 0 that only arrives around a world hop is "no data", not an expiry: native text.
		hop();
		serverSetsDays(0);
		assertEquals("Membership: <col=ff0000>3 days left</col>", widgetText);
	}

	@Test
	public void liveDropToZeroIsAConfirmedExpiryInAutomaticMode()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		gameDays = 3;
		login(A);
		advance(java.time.Duration.ofSeconds(121)); // V1.2.3: only a settled session confirms an end
		serverSetsDays(0); // seen while logged in: the game ended membership
		assertEquals("Membership: <col=ff0000>Expired</col>", widgetText);
		assertTrue(savedFor(A, AccountMembershipStore.EXPIRED_AT_KEY) != null);
	}

	@Test
	public void trackingModeIsPerCharacter()
	{
		saveManualExpiration(A);
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		saveFor(B, MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");

		login(A);
		assertTrue(showsManualCountdown());
		logout();
		assertEquals("logout restores the native text", NATIVE, widgetText);

		login(B);
		assertEquals(NATIVE, widgetText);
		assertEquals("panel shows B's mode", "AUTOMATIC", config.get(G + "." + MembershipCountdownConfig.TRACKING_MODE_KEY));
		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		logout();

		login(A);
		assertTrue(showsManualCountdown());
		assertEquals("SMART", savedFor(B, MembershipCountdownConfig.TRACKING_MODE_KEY));
		assertEquals("MANUAL", savedFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY));
	}

	@Test
	public void migrationKeepsV10ManualUsersOnManual()
	{
		saveManualExpiration(A); // V1.0 data, no tracking mode stored
		login(A);
		assertEquals("MANUAL", savedFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY));
		assertTrue(showsManualCountdown());
		logout();

		login(B); // no data at all
		assertEquals("AUTOMATIC", savedFor(B, MembershipCountdownConfig.TRACKING_MODE_KEY));
		assertEquals(NATIVE, widgetText);
	}

	@Test
	public void panelKeepsLastCharacterValuesWhileLoggedOut()
	{
		// Root cause of the V1.1.0 bug: logging out blanked the panel to "Automatic", so a panel
		// opened at the login screen kept showing Automatic after a Manual character logged in.
		saveManualExpiration(A);
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		login(A);
		logout();
		assertEquals("MANUAL", config.get(G + "." + MembershipCountdownConfig.TRACKING_MODE_KEY));
		assertEquals(MANUAL_DATE, config.get(G + "." + MembershipCountdownConfig.EXPIRY_DATE_KEY));
	}

	@Test
	public void editsWhileLoggedOutAreUndoneAndNeverSaved()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		saveManualExpiration(A);
		login(A);
		logout();
		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		assertEquals("panel value put back", "MANUAL", config.get(G + "." + MembershipCountdownConfig.TRACKING_MODE_KEY));
		assertEquals("MANUAL", savedFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY));
	}

	@Test
	public void shutdownRestoresNativeText()
	{
		saveManualExpiration(A);
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		login(A);
		assertTrue(showsManualCountdown());
		plugin.shutDown();
		assertEquals(NATIVE, widgetText);
	}

	@Test
	public void manualValidationSeesGameDaysThatArriveWithoutAnEvent()
	{
		// Regression case: manual entry ~37 days away, game reports 14 days, and the varp is
		// still 0 when the character loads. No VarbitChanged is delivered for the later value.
		saveFor(A, MembershipCountdownConfig.EXPIRY_DATE_KEY, LocalDate.now(ZoneId.of("Europe/London")).plusDays(37).toString());
		saveFor(A, MembershipCountdownConfig.EXPIRY_TIME_KEY, "18:00:00");
		saveFor(A, MembershipCountdownConfig.TIME_ZONE_KEY, "Europe/London");
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		gameDays = 0;
		login(A);
		assertTrue("no game data yet: manual countdown shown", showsManualCountdown());

		gameDays = 14;
		plugin.scheduleRefresh();
		assertEquals("mismatch detected: original text restored", NATIVE, widgetText);
		assertEquals("14", savedFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY));
	}
}
