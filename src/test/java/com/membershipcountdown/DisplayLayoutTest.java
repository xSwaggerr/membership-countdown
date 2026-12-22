package com.membershipcountdown;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Before;
import org.junit.Test;

/**
 * V1.1.3 display settings (Smart Tracking seconds, two-line layout) on the real plugin, starting from
 * a saved Smart Tracking state (synthetic, realistic intervals), to prove an update keeps it working.
 */
public class DisplayLayoutTest extends PluginTestHarness
{
	/** Synthetic saved observations: login drop (rejected), then live drops 28 Feb 10:00:08Z and 1 Mar 2030 10:00:00Z. */
	private static final String REAL_OBSERVATIONS =
		"1|0|14,13,1898416970,0,LOGIN,0;13,12,1898503208,1,SESSION,1;12,11,1898589600,1,SESSION,1";
	/** 2030-03-01T13:42:00Z (synthetic): 3 h 42 min after the last saved rollover. */
	private static final long NOW = 1898602920L;

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC);
	}

	@Before
	public void savedCharacterFromVersion112()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, REAL_OBSERVATIONS);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "11");
		// manual entry matching the estimate (12 Mar 2030 10:00 UTC), kept for Manual mode
		saveFor(A, MembershipCountdownConfig.EXPIRY_DATE_KEY, "2030-03-12");
		saveFor(A, MembershipCountdownConfig.EXPIRY_TIME_KEY, "10:00:00");
		saveFor(A, MembershipCountdownConfig.TIME_ZONE_KEY, "Europe/London");
		gameDays = 11;
		widgetText = "Membership: 11 days left";
	}

	private void select(String key, String value)
	{
		userSelects(key, value);
		plugin.scheduleRefresh();
	}

	private void assertNativeGeometry()
	{
		assertEquals(3, widgetY);
		assertEquals(22, widgetHeight);
		assertEquals(18, widgetLineHeight);
	}

	@Test
	public void updateKeepsLearnedObservationsAndEstimateImmediately()
	{
		login(A);
		assertEquals("Membership: ~10d 20h 18m", widgetText);
		assertEquals("observations untouched", REAL_OBSERVATIONS, savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
		assertEquals("11", savedFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY));
		assertEquals("SMART", savedFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY));
		assertEquals("2030-03-12", savedFor(A, MembershipCountdownConfig.EXPIRY_DATE_KEY));
		assertEquals(SmartTracker.Confidence.ESTIMATED, SmartTracker.parse(REAL_OBSERVATIONS).confidence());
	}

	@Test
	public void smartSecondsCanBeSwitchedOnAndOff()
	{
		login(A);
		select("showSmartSeconds", "true");
		assertEquals("Membership: ~10d 20h 18m 0s", widgetText);
		advance(Duration.ofSeconds(1));
		assertEquals("updates every second", "Membership: ~10d 20h 17m 59s", widgetText);
		select("showSmartSeconds", "false");
		assertEquals("Membership: ~10d 20h 17m", widgetText);
	}

	@Test
	public void manualSecondsAreUnaffectedBySmartSeconds()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		login(A);
		assertEquals("Membership: 10d 20h 18m 0s", widgetText);
		select("showSmartSeconds", "true");
		assertEquals("Membership: 10d 20h 18m 0s", widgetText);
		select("showSeconds", "false");
		assertEquals("Membership: 10d 20h 18m", widgetText);
	}

	@Test
	public void secondsFallBackToMinutesWhenTooWide()
	{
		font = fixedWidthFont(6); // "Membership: ~10d 20h 18m 0s" = 162 px, minutes version = 144 px
		widgetWidth = 150;
		login(A);
		select("showSmartSeconds", "true");
		assertEquals("Membership: ~10d 20h 18m", widgetText);
	}

	@Test
	public void twoLinesInEveryModeWithinTheSpaceAboveTheStoreButton()
	{
		select("membershipLayout", "TWO_LINES");
		login(A);
		assertEquals("Membership:<br>~10d 20h 18m", widgetText);
		assertEquals("moved to the top of the layer", 0, widgetY);
		assertEquals("2 x 11 px, ends above the store button at 23", 22, widgetHeight);
		assertEquals(11, widgetLineHeight);

		select(MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		assertEquals("Membership:<br>11 days left", widgetText);
		select(MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		assertEquals("Membership:<br>10d 20h 18m 0s", widgetText);
		assertTrue(widgetY + widgetHeight <= storeButtonY);
	}

	@Test
	public void dynamicColorsOnlyColourTheTime()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		gameDays = 3;
		widgetText = "Membership: <col=ff0000>3 days left</col>";
		select("membershipLayout", "TWO_LINES");
		login(A);
		assertEquals("label keeps the native orange", "Membership:<br><col=ffff00>3 days left</col>", widgetText);
		select("dynamicColors", "false");
		assertEquals("Membership:<br>3 days left", widgetText);
	}

	@Test
	public void twoLinesAllowSecondsThatDoNotFitOnOneLine()
	{
		font = fixedWidthFont(6);
		widgetWidth = 150; // each line ("Membership:" 66 px, "~10d 20h 18m 0s" 90 px) fits
		select("membershipLayout", "TWO_LINES");
		select("showSmartSeconds", "true");
		login(A);
		assertEquals("Membership:<br>~10d 20h 18m 0s", widgetText);
	}

	@Test
	public void tooLittleHeightKeepsASingleLineAndNativeGeometry()
	{
		storeButtonY = 20; // only 10 px per line: too cramped
		select("membershipLayout", "TWO_LINES");
		login(A);
		assertEquals("Membership: ~10d 20h 18m", widgetText);
		assertNativeGeometry();
	}

	@Test
	public void switchingLayoutWhileLoggedInAppliesAndRestoresGeometry()
	{
		login(A);
		select("membershipLayout", "TWO_LINES");
		assertEquals("Membership:<br>~10d 20h 18m", widgetText);
		select("membershipLayout", "SINGLE_LINE");
		assertEquals("Membership: ~10d 20h 18m", widgetText);
		assertNativeGeometry();
	}

	@Test
	public void disablingThePluginRestoresTextAndGeometry()
	{
		select("membershipLayout", "TWO_LINES");
		login(A);
		plugin.shutDown();
		assertEquals("Membership: 11 days left", widgetText);
		assertNativeGeometry();
	}

	@Test
	public void testModeLabelAlsoSplits()
	{
		select("membershipLayout", "TWO_LINES");
		login(A);
		plugin.enterTestMode(new AdjustableClock(baseClock(), 0), () -> 14);
		assertEquals("TEST MODE:<br>14 days left", widgetText);
		plugin.exitTestMode();
		assertEquals(REAL_OBSERVATIONS, savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
	}

	@Test
	public void layoutHelpers()
	{
		assertEquals("Membership:<br>~1d 2h", MembershipLayout.split("Membership: ~1d 2h"));
		assertEquals("Membership:<br><col=ff0000>1 day left</col>", MembershipLayout.split("Membership: <col=ff0000>1 day left</col>"));
		assertEquals(null, MembershipLayout.split("Membership expired"));
		assertEquals(11, MembershipLayout.twoLineHeight(23, 18));
		assertEquals(18, MembershipLayout.twoLineHeight(60, 18));
		assertEquals(-1, MembershipLayout.twoLineHeight(21, 18));
	}
}
