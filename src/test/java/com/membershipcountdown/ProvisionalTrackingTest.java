package com.membershipcountdown;

import com.membershipcountdown.SmartTracker.Confidence;
import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * V1.2.2: provisional Smart Tracking from a live membership activation, and new membership periods
 * after unobserved inactivity. All data is synthetic.
 */
public class ProvisionalTrackingTest extends PluginTestHarness
{
	/** 2030-03-01T10:00:00Z. */
	private static final long T0 = 1898589600L;
	private static final Duration DAY = Duration.ofDays(1);
	/** Past the 2-minute settle time: a 0 now means no membership, not missing data. */
	private static final Duration SETTLED = Duration.ofSeconds(121);
	private static final long ACTIVATION = T0 + SETTLED.getSeconds();
	private static final String NONE = "Membership: <col=ff0000>None</col>";
	/** A previous membership period: one rejected login drop and one accepted rollover, 40 days ago. */
	private static final String OLD_OBSERVATIONS =
		"1|0|22,21,1895040000,0,LOGIN,0;21,20,1895130000,1,SESSION,1";

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC);
	}

	private SmartTracker savedSmart(String profile)
	{
		return SmartTracker.parse(savedFor(profile, AccountMembershipStore.SMART_TRACKING_KEY));
	}

	private String tooltip() throws ReflectiveOperationException
	{
		Field field = MembershipCountdownPlugin.class.getDeclaredField("tooltipText");
		field.setAccessible(true);
		return (String) field.get(plugin);
	}

	private void smartCharacter(String profile)
	{
		saveFor(profile, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
	}

	/** A character whose earlier membership lapsed while the plugin was not watching. */
	private void lapsedCharacter(String profile)
	{
		smartCharacter(profile);
		saveFor(profile, AccountMembershipStore.SMART_TRACKING_KEY, OLD_OBSERVATIONS);
		saveFor(profile, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "20");
		saveFor(profile, AccountMembershipStore.AUTO_PERIOD_KEY, "1894000000");
	}

	/** Logs in as a non-member and waits until the session is settled. */
	private void loginWithoutMembership(String profile)
	{
		gameDays = 0;
		widgetText = NONE;
		login(profile);
		advance(SETTLED);
	}

	/** The player redeems a Bond: the game's day count goes from 0 to 14 and rewrites the line. */
	private void redeemBond()
	{
		widgetText = NATIVE;
		serverSetsDays(14);
	}

	@Test
	public void firstEverLiveActivationShowsAProvisionalCountdownAtOnce() throws Exception
	{
		smartCharacter(A);
		userSelects("showSmartSeconds", "true");
		loginWithoutMembership(A);
		assertEquals("a non-member keeps the game's text", NONE, widgetText);

		redeemBond();
		assertEquals("Membership: ~14d 0h 0m 0s", widgetText);
		SmartTracker smart = savedSmart(A);
		assertEquals(Confidence.PROVISIONAL, smart.confidence());
		assertEquals("activation timestamp saved", ACTIVATION, smart.getActivationEpoch());
		assertEquals("activation is not a rollover", 0, smart.getObservations().size());
		assertEquals(ACTIVATION + 14 * 86400L, smart.estimatedExpiry());
		assertEquals(Long.toString(ACTIVATION), savedFor(A, AccountMembershipStore.AUTO_PERIOD_KEY));
		verify(notifier, never()).notify(anyString()); // first-ever membership: nothing was "renewed"

		advance(Duration.ofSeconds(1));
		assertEquals("Membership: ~13d 23h 59m 59s", widgetText);
		assertEquals("<col=ff981f>Membership Countdown v1.3.1</col></br></br>Mode: Smart Tracking</br>Status: Provisional"
			+ "</br></br>Estimated expiration:</br>15 Mar 2030, 10:02 (UTC)"
			+ "</br></br>Next expected day change:</br>2 Mar 2030, 10:02 (UTC)"
			+ "</br></br>Learning progress: 0 of 2</br>Based on Bond or membership activation."
			+ "</br>~ Provisional, not a confirmed expiration</br>Day changes seen live: 0", tooltip());
	}

	@Test
	public void provisionalRespectsDisplaySettings()
	{
		smartCharacter(A);
		loginWithoutMembership(A);
		redeemBond();
		advance(Duration.ofSeconds(1));
		assertEquals("no seconds by default", "Membership: ~13d 23h 59m", widgetText);
		userSelects("membershipLayout", "TWO_LINES");
		assertEquals("Membership:<br>~13d 23h 59m", widgetText);
		userSelects("membershipLayout", "SINGLE_LINE");
		userSelects("dynamicColors", "false");
		assertEquals("Membership: ~13d 23h 59m", widgetText);
	}

	@Test
	public void liveBondAfterAnUnobservedExpiryClearsStaleObservations()
	{
		lapsedCharacter(A);
		loginWithoutMembership(A);
		assertEquals(Long.toString(ACTIVATION), savedFor(A, AccountMembershipStore.INACTIVE_AT_KEY));

		redeemBond();
		SmartTracker smart = savedSmart(A);
		assertEquals("old rollovers gone", 0, smart.getObservations().size());
		assertEquals(Confidence.PROVISIONAL, smart.confidence());
		assertEquals("Membership: ~14d 0h 0m", widgetText);
		assertNull(savedFor(A, AccountMembershipStore.INACTIVE_AT_KEY));
		assertEquals("14", savedFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY));
		assertEquals("new period for the day warnings", Long.toString(ACTIVATION), savedFor(A, AccountMembershipStore.AUTO_PERIOD_KEY));
		verify(notifier, times(1)).notify("Membership renewed: the game reports 14 days.");
	}

	@Test
	public void renewalNoticedOnlyAtLoginStartsANewPeriodWithoutAnEstimate()
	{
		// The reported bug: 20 days saved, expired offline, later 14 days. V1.2.1 saw a 6-day "decrease".
		lapsedCharacter(A);
		loginWithoutMembership(A);
		logout();
		advance(Duration.ofHours(3)); // Bond redeemed elsewhere
		gameDays = 14;
		widgetText = NATIVE;
		login(A);
		SmartTracker smart = savedSmart(A);
		assertEquals(0, smart.getObservations().size());
		assertEquals("not seen live: no provisional estimate", Confidence.LEARNING, smart.confidence());
		assertEquals(NATIVE, widgetText);
		assertNull(savedFor(A, AccountMembershipStore.INACTIVE_AT_KEY));
		verify(notifier, times(1)).notify("Membership renewed: the game reports 14 days.");
	}

	@Test
	public void activationFirstSeenAtLoginGivesNoProvisionalEstimate()
	{
		smartCharacter(A);
		gameDays = 14;
		login(A);
		advance(SETTLED);
		assertEquals(Confidence.LEARNING, savedSmart(A).confidence());
		assertEquals(NATIVE, widgetText);
	}

	@Test
	public void provisionalSurvivesARestartAndACharacterSwitch()
	{
		smartCharacter(A);
		loginWithoutMembership(A);
		redeemBond();
		advance(Duration.ofHours(1));
		restartPlugin();
		assertEquals("Membership: ~13d 23h 0m", widgetText);

		logout();
		smartCharacter(B);
		saveFor(B, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
		login(B);
		advance(SETTLED);
		assertEquals("B is learning on its own", Confidence.LEARNING, savedSmart(B).confidence());
		assertEquals(NATIVE, widgetText);

		logout();
		advance(Duration.ofHours(1));
		login(A);
		assertEquals("2 h 2 min after the activation", "Membership: ~13d 21h 57m", widgetText);
		assertEquals(ACTIVATION, savedSmart(A).getActivationEpoch());
		assertEquals(Confidence.PROVISIONAL, savedSmart(A).confidence());
	}

	@Test
	public void firstRolloverAtTheActivationTimeKeepsTheEstimate()
	{
		smartCharacter(A);
		loginWithoutMembership(A);
		redeemBond();
		advance(DAY);
		serverSetsDays(13);
		SmartTracker smart = savedSmart(A);
		assertEquals(1, smart.acceptedCount());
		assertEquals(Confidence.PROVISIONAL, smart.confidence());
		assertEquals(ACTIVATION + 14 * 86400L, smart.estimatedExpiry());
		assertEquals("Membership: ~13d 0h 0m", widgetText);
	}

	@Test
	public void firstRolloverAtAnotherTimeReanchorsTheEstimate() throws Exception
	{
		smartCharacter(A);
		loginWithoutMembership(A);
		redeemBond();
		advance(Duration.ofHours(5)); // the counter really ticks 5 h after the activation's time of day
		serverSetsDays(13);
		assertEquals(ACTIVATION + 5 * 3600 + 13 * 86400L, savedSmart(A).estimatedExpiry());
		assertEquals("Membership: ~13d 0h 0m", widgetText);
		assertTrue(tooltip().contains("re-anchored to a day change"));

		advance(DAY); // second rollover at the same, corrected time
		serverSetsDays(12);
		assertEquals(Confidence.ESTIMATED, savedSmart(A).confidence());
		assertEquals("Membership: ~12d 0h 0m", widgetText);
	}

	@Test
	public void twoAcceptedRolloversMakeItEstimated()
	{
		smartCharacter(A);
		loginWithoutMembership(A);
		redeemBond();
		advance(DAY);
		serverSetsDays(13);
		advance(DAY);
		serverSetsDays(12);
		assertEquals(Confidence.ESTIMATED, savedSmart(A).confidence());
		assertEquals("Membership: ~12d 0h 0m", widgetText);
	}

	@Test
	public void missingFirstRolloverDropsTheProvisionalEstimate()
	{
		smartCharacter(A);
		loginWithoutMembership(A);
		redeemBond();
		advance(DAY.plusMinutes(11)); // watched past the predicted drop + 10 min grace: still 14
		assertEquals(Confidence.LEARNING, savedSmart(A).confidence());
		assertEquals(0, savedSmart(A).getActivationEpoch());
		assertEquals("Membership: 14 days left", widgetText);

		advance(Duration.ofHours(2)); // learning continues normally
		serverSetsDays(13);
		assertEquals("V1.2.3: one live rollover gives a new provisional estimate",
			Confidence.PROVISIONAL, savedSmart(A).confidence());
		assertEquals("the dropped activation is kept as history", ACTIVATION, savedSmart(A).getInvalidatedActivationEpoch());
		assertEquals(SmartTracker.Invalidation.ROLLOVER_MISSED, savedSmart(A).getInvalidation());
	}

	@Test
	public void earlierDropNoticedAtLoginDropsTheProvisionalEstimate()
	{
		smartCharacter(A);
		loginWithoutMembership(A);
		redeemBond();
		logout();
		advance(Duration.ofHours(20));
		gameDays = 13; // dropped while offline, before the predicted time
		widgetText = "Membership: 13 days left";
		login(A);
		assertEquals(Confidence.LEARNING, savedSmart(A).confidence());
		assertEquals("never a countdown that contradicts the game", "Membership: 13 days left", widgetText);
	}

	@Test
	public void provisionalEndNeverClaimsLikelyExpiredOrExpired()
	{
		smartCharacter(A);
		loginWithoutMembership(A);
		widgetText = NATIVE;
		serverSetsDays(1);
		assertEquals("Membership: <col=ffff00>~1d 0h 0m</col>", widgetText);

		advance(DAY); // estimate runs out, game still reports 1 day
		assertEquals("Membership: <col=ff0000>1 day left</col>", widgetText);
		verify(notifier, never()).notify(contains("likely expired"));
		assertNull(savedFor(A, AccountMembershipStore.EXPIRED_AT_KEY));

		advance(Duration.ofMinutes(30)); // still no drop: never wraps to another day
		assertEquals("Membership: <col=ff0000>1 day left</col>", widgetText);

		widgetText = NONE;
		serverSetsDays(0); // only the game confirms the end
		assertEquals("Membership: <col=ff0000>Expired</col>", widgetText);
		assertNotNull(savedFor(A, AccountMembershipStore.EXPIRED_AT_KEY));
	}

	@Test
	public void extensionOfActiveMembershipIsNotAnActivation()
	{
		smartCharacter(A);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
		login(A);
		advance(SETTLED);
		serverSetsDays(28);
		verify(notifier).notify("Membership increased by 14 days.");
		assertEquals(Confidence.LEARNING, savedSmart(A).confidence());
		assertEquals("Membership: 28 days left", widgetText);
	}

	@Test
	public void zeroDuringAWorldHopKeepsObservations()
	{
		smartCharacter(A);
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, "1|0|15,14,1898500000,1,SESSION,1");
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
		login(A);
		advance(SETTLED);
		hop();
		serverSetsDays(0); // the new world has not sent the value yet
		advance(Duration.ofSeconds(30));
		serverSetsDays(14);
		advance(SETTLED);
		assertEquals(Confidence.PROVISIONAL, savedSmart(A).confidence());
		assertEquals(1, savedSmart(A).acceptedCount());
		assertNull(savedFor(A, AccountMembershipStore.INACTIVE_AT_KEY));
		verify(notifier, never()).notify(anyString());
	}

	@Test
	public void zeroDuringLoginKeepsObservations()
	{
		lapsedCharacter(A);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
		gameDays = 0;
		login(A);
		advance(Duration.ofSeconds(60)); // data still arriving: not settled
		serverSetsDays(14);
		advance(SETTLED);
		String saved = savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY);
		assertTrue("observations kept: " + saved,
			saved.endsWith(OLD_OBSERVATIONS.substring(OLD_OBSERVATIONS.lastIndexOf('|'))));
		assertNull(savedFor(A, AccountMembershipStore.INACTIVE_AT_KEY));
	}

	@Test
	public void delayedDataThatFitsTheEstimateIsNotANewPeriod()
	{
		// Estimate: latest accepted rollover 1 Mar 2030 10:00Z + 11 days.
		String estimated = "1|0|13,12,1898503208,1,SESSION,1;12,11,1898589600,1,SESSION,1";
		smartCharacter(A);
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, estimated);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "11");
		loginWithoutMembership(A); // the value is unusually late
		widgetText = "Membership: 11 days left";
		serverSetsDays(11);
		assertEquals(estimated, savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
		assertEquals(Confidence.ESTIMATED, savedSmart(A).confidence());
		assertNull(savedFor(A, AccountMembershipStore.INACTIVE_AT_KEY));
	}

	@Test
	public void manualSettingsSurviveANewPeriod()
	{
		lapsedCharacter(A);
		saveManualExpiration(A);
		loginWithoutMembership(A);
		redeemBond();
		assertEquals(MANUAL_DATE, savedFor(A, MembershipCountdownConfig.EXPIRY_DATE_KEY));
		assertEquals("18:00:00", savedFor(A, MembershipCountdownConfig.EXPIRY_TIME_KEY));
	}

	@Test
	public void v121DataLoadsUnchanged()
	{
		String v121 = "1|0|14,13,1898416970,0,LOGIN,0;13,12,1898503208,1,SESSION,1;12,11,1898589600,1,SESSION,1";
		smartCharacter(A);
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, v121);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "11");
		gameDays = 11;
		login(A);
		advance(SETTLED);
		assertEquals(v121, savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
		assertEquals("Membership: ~10d 23h 57m", widgetText);
	}
}
