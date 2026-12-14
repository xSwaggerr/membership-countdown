package com.membershipcountdown;

import com.membershipcountdown.SmartTracker.Confidence;
import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import net.runelite.api.ChatMessageType;
import net.runelite.api.events.ChatMessage;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * V1.2.3: tracking data must survive turning the plugin off and on (same plugin object), client restarts
 * with the plugin off, character switches, late profile keys and the temporary 0 days of a login, and the
 * countdown must reflect the time that passed meanwhile. Synthetic data only.
 */
public class LifecyclePersistenceTest extends PluginTestHarness
{
	private static final long T0 = 1898589600L; // 2030-03-01T10:00:00Z
	private static final long DAY_S = 86400L;
	private static final Duration SETTLED = Duration.ofSeconds(121);
	private static final long REDEEMED = T0 + 240;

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

	private long now()
	{
		return clock.instant().getEpochSecond();
	}

	/** Remaining time as the plugin shows it without seconds. */
	private static String countdown(long remaining)
	{
		return "Membership: ~" + CountdownFormatter.formatDuration(remaining, false);
	}

	private void smartCharacter(String profile)
	{
		saveFor(profile, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
	}

	/** The 1.2.2 Bond flow: settled non-member session, redemption message at REDEEMED, relog 169 s later. */
	private void bondRedeemedAndRelogged(String profile)
	{
		smartCharacter(profile);
		gameDays = 0;
		login(profile);
		advance(SETTLED);
		advance(Duration.ofSeconds(REDEEMED - now()));
		plugin.onChatMessage(new ChatMessage(null, ChatMessageType.GAMEMESSAGE, "", ExpirationScenario.REDEMPTION_MESSAGE, null, 0));
		advance(Duration.ofSeconds(169));
		logout();
		gameDays = 0;
		login(profile);
		plugin.onChatMessage(new ChatMessage(null, ChatMessageType.GAMEMESSAGE, "", ExpirationScenario.LOGIN_MESSAGE, null, 0));
		serverSetsDays(14);
		assertEquals(REDEEMED, savedSmart(profile).getActivationEpoch());
		assertEquals(countdown(REDEEMED + 14 * DAY_S - now()), widgetText);
	}

	private void assertProvisionalFromRedemption(String profile) throws ReflectiveOperationException
	{
		SmartTracker smart = savedSmart(profile);
		assertEquals(Confidence.PROVISIONAL, smart.confidence());
		assertEquals("original redemption time kept", REDEEMED, smart.getActivationEpoch());
		assertEquals("time passed while off is counted", countdown(REDEEMED + 14 * DAY_S - now()), widgetText);
		assertTrue(tooltip(), tooltip().contains("Based on Bond or membership activation."));
	}

	// ---- the reported lifecycle and its variants ----

	@Test
	public void reportedSequenceRestartWithPluginOffThenEnableWhileLoggedIn() throws Exception
	{
		bondRedeemedAndRelogged(A);
		smartCharacter(B);
		saveFor(B, AccountMembershipStore.SMART_TRACKING_KEY, "1|0|31,30," + (T0 - 5 * 3600) + ",1,SESSION,1");
		saveFor(B, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "30");
		String alt = config.get(B + "." + G + "." + AccountMembershipStore.SMART_TRACKING_KEY);

		advance(Duration.ofHours(2));
		disablePlugin(); // about an hour before the game update
		advance(Duration.ofHours(1));
		logout(); // the update logs everyone out; the plugin, being off, does not see it
		restartClientWithPluginDisabled();
		advance(Duration.ofMinutes(40));
		gameDays = 0;
		login(A); // logged in with the plugin still off
		gameDays = 14;
		advance(Duration.ofMinutes(5));
		enablePlugin(); // turned on while logged in

		assertProvisionalFromRedemption(A);
		assertEquals("other character untouched", alt, config.get(B + "." + G + "." + AccountMembershipStore.SMART_TRACKING_KEY));
		verify(notifier, never()).notify(anyString());
	}

	@Test
	public void sameObjectReenabledAtTheLoginScreenAfterLoggingOutWhileOff() throws Exception
	{
		// The stale-session defect: before V1.2.3 the old "settled" session made the login's 0 days look
		// like a lapse, so the 14 days that followed replaced the redemption time with the login time.
		bondRedeemedAndRelogged(A);
		advance(Duration.ofHours(1));
		disablePlugin();
		logout();
		advance(Duration.ofHours(1));
		enablePlugin(); // at the login screen
		gameDays = 0;
		login(A);
		advance(Duration.ofSeconds(5)); // the 0 every login starts with
		serverSetsDays(14);
		advance(SETTLED);

		assertProvisionalFromRedemption(A);
		assertNull(savedFor(A, AccountMembershipStore.INACTIVE_AT_KEY));
		verify(notifier, never()).notify(anyString());
	}

	@Test
	public void sameObjectReenabledWhileLoggedIn() throws Exception
	{
		bondRedeemedAndRelogged(A);
		disablePlugin();
		advance(Duration.ofHours(1));
		enablePlugin();
		assertProvisionalFromRedemption(A);
	}

	@Test
	public void offFor23HoursAndTwoDaysWithRolloversMissedMeanwhile() throws Exception
	{
		bondRedeemedAndRelogged(A);
		disablePlugin();
		advance(Duration.ofHours(23));
		enablePlugin();
		assertProvisionalFromRedemption(A);

		disablePlugin();
		// The game ticks down at the redemption's time of day while the plugin is off (twice).
		clock.advance(Duration.ofSeconds(REDEEMED + 2 * DAY_S + 7 - now()));
		gameDays = 12;
		advance(Duration.ofHours(3));
		enablePlugin();
		assertProvisionalFromRedemption(A);
		assertEquals("missed drops are not live observations", 0, savedSmart(A).acceptedCount());
		verify(notifier, never()).notify(anyString());
	}

	@Test
	public void earlierDropMissedWhileOffDropsTheEstimateWithAReason() throws Exception
	{
		bondRedeemedAndRelogged(A);
		disablePlugin();
		advance(Duration.ofHours(20));
		gameDays = 13; // dropped 4 h before the redemption's time of day: the estimate cannot be right
		enablePlugin();
		SmartTracker smart = savedSmart(A);
		assertEquals(Confidence.LEARNING, smart.confidence());
		assertEquals(SmartTracker.Invalidation.DAY_MISMATCH, smart.getInvalidation());
		assertEquals("redemption kept as history", REDEEMED, smart.getInvalidatedActivationEpoch());
		assertEquals("Membership: 13 days left", widgetText);
		assertTrue(tooltip(), tooltip().contains("Previous estimate dropped:</br>The game's day count did not match it."));

		disablePlugin();
		enablePlugin();
		assertEquals("never restored automatically", Confidence.LEARNING, savedSmart(A).confidence());
	}

	@Test
	public void longLoginZeroAfterEnablingDoesNotStartANewPeriod() throws Exception
	{
		bondRedeemedAndRelogged(A);
		disablePlugin();
		advance(Duration.ofHours(1));
		gameDays = 0; // value unusually slow while the plugin starts
		enablePlugin();
		advance(Duration.ofSeconds(150)); // past the settle time with 0 days
		serverSetsDays(14);
		assertProvisionalFromRedemption(A);
		verify(notifier, never()).notify(anyString());
	}

	@Test
	public void lateProfileKeyLoadsTheRightCharacter() throws Exception
	{
		bondRedeemedAndRelogged(A);
		disablePlugin();
		restartClientWithPluginDisabled();
		gameDays = 14;
		login(null); // RuneLite does not know the character yet
		enablePlugin();
		assertEquals("nothing shown or saved without a character", NATIVE, widgetText);
		profileKeyArrives(A);
		assertProvisionalFromRedemption(A);
	}

	@Test
	public void switchingCharactersWhileOffKeepsEachCharactersData() throws Exception
	{
		bondRedeemedAndRelogged(A);
		smartCharacter(B);
		saveFor(B, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "30");
		disablePlugin();
		logout();
		gameDays = 30;
		login(B);
		enablePlugin();
		assertEquals("B learns on its own", Confidence.LEARNING, savedSmart(B).confidence());
		assertEquals(NATIVE.replace("14", "30"), widgetText.replace("<col=ffff00>", "").replace("</col>", ""));

		logout();
		gameDays = 0;
		login(A);
		serverSetsDays(14);
		assertProvisionalFromRedemption(A);
	}

	@Test
	public void estimatedLearningManualAndExpiredDataSurviveOffAndRestart()
	{
		String estimated = "1|0|13,12," + (T0 - DAY_S) + ",1,SESSION,1;12,11," + T0 + ",1,SESSION,1";
		smartCharacter(A);
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, estimated);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "11");
		smartCharacter(B);
		saveFor(B, AccountMembershipStore.SMART_TRACKING_KEY, "1|0|");
		saveFor(B, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "1");
		saveFor(B, AccountMembershipStore.EXPIRED_AT_KEY, Long.toString(T0 - 3600));
		gameDays = 11;
		login(A);
		assertEquals(countdown(11 * DAY_S), widgetText);

		disablePlugin();
		restartClientWithPluginDisabled();
		advance(Duration.ofHours(5));
		login(A);
		enablePlugin();
		assertEquals(estimated, savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
		assertEquals(countdown(11 * DAY_S - 5 * 3600), widgetText);

		disablePlugin();
		logout();
		gameDays = 0;
		login(B);
		enablePlugin();
		advance(SETTLED);
		assertEquals("expiry marker kept", Long.toString(T0 - 3600), savedFor(B, AccountMembershipStore.EXPIRED_AT_KEY));
		verify(notifier, never()).notify(anyString());
	}

	@Test
	public void manualModeSurvivesOffAndOn()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		saveManualExpiration(A);
		login(A);
		disablePlugin();
		advance(Duration.ofHours(1));
		enablePlugin();
		assertEquals("MANUAL", savedFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY));
		assertEquals(MANUAL_DATE, savedFor(A, MembershipCountdownConfig.EXPIRY_DATE_KEY));
	}
}
