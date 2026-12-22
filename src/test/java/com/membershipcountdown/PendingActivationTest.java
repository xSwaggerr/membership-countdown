package com.membershipcountdown;

import com.membershipcountdown.SmartTracker.Confidence;
import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import net.runelite.api.ChatMessageType;
import net.runelite.api.GameState;
import net.runelite.api.events.ChatMessage;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * V1.2.2: a real Bond redemption. The game confirms it in chat at once but reports the new days only
 * after a relog; the plugin keeps the message time as a pending activation and checks it against the
 * game's days. Synthetic times; message texts as the real game sends them.
 */
public class PendingActivationTest extends PluginTestHarness
{
	/** 2030-03-01T10:00:00Z. */
	private static final long T0 = 1898589600L;
	private static final long DAY_S = 86400L;
	private static final Duration SETTLED = Duration.ofSeconds(121);
	/** Redemption 4 minutes into the session, like the real test. */
	private static final long REDEEMED = T0 + 240;
	private static final String NONE = "Membership: <col=ff0000>None</col>";
	private static final String OLD_OBSERVATIONS = "1|0|21,20,1895130000,1,SESSION,1";

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC);
	}

	private void chat(ChatMessageType type, String name, String message)
	{
		plugin.onChatMessage(new ChatMessage(null, type, name, message, null, 0));
	}

	/** The game's two copies of the redemption confirmation. */
	private void gameConfirmsRedemption()
	{
		chat(ChatMessageType.GAMEMESSAGE, "", ExpirationScenario.REDEMPTION_MESSAGE);
		chat(ChatMessageType.MESBOX, "", ExpirationScenario.REDEMPTION_MESBOX);
	}

	private SmartTracker savedSmart(String profile)
	{
		return SmartTracker.parse(savedFor(profile, AccountMembershipStore.SMART_TRACKING_KEY));
	}

	private String pending(String profile)
	{
		return savedFor(profile, AccountMembershipStore.PENDING_ACTIVATION_KEY);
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

	/** Non-member session settled, then the Bond is redeemed at {@link #REDEEMED}; days stay 0. */
	private void redeemInSettledSession(String profile)
	{
		gameDays = 0;
		widgetText = NONE;
		login(profile);
		advance(SETTLED);
		advance(Duration.ofSeconds(REDEEMED - T0 - SETTLED.getSeconds()));
		gameConfirmsRedemption();
	}

	/** Logout and login: the game's login message, then the new day count. */
	private void relogWithDays(String profile, int days, String loginMessage)
	{
		logout();
		gameDays = 0;
		login(profile);
		if (loginMessage != null)
		{
			chat(ChatMessageType.GAMEMESSAGE, "", loginMessage);
		}
		widgetText = "Membership: " + days + " days left";
		serverSetsDays(days);
	}

	private void relogWith14(String profile)
	{
		relogWithDays(profile, 14, ExpirationScenario.LOGIN_MESSAGE);
	}

	@Test
	public void realBondTimelineGivesProvisionalFromTheRedemptionTime() throws Exception
	{
		smartCharacter(A);
		redeemInSettledSession(A);
		assertEquals(REDEEMED + ",14", pending(A));
		advance(Duration.ofSeconds(150)); // the game still reports 0 days
		assertEquals(NONE, widgetText);
		assertTrue(tooltip().contains("Status: Membership activation pending</br>Log out and back in to apply it."));

		advance(Duration.ofSeconds(19)); // relog 169 s after the redemption
		relogWith14(A);
		SmartTracker smart = savedSmart(A);
		assertEquals(Confidence.PROVISIONAL, smart.confidence());
		assertEquals("anchored on the redemption message, not the relog", REDEEMED, smart.getActivationEpoch());
		assertEquals(REDEEMED + 14 * DAY_S, smart.estimatedExpiry());
		assertEquals("Membership: ~13d 23h 57m", widgetText); // 169 s gone
		assertNull("pending used up", pending(A));
		verify(notifier, never()).notify(anyString()); // first-ever membership
	}

	@Test
	public void renewalAfterAnEarlierMembershipNotifiesOnce()
	{
		smartCharacter(A);
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, OLD_OBSERVATIONS);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "20");
		redeemInSettledSession(A);
		relogWith14(A);
		SmartTracker smart = savedSmart(A);
		assertEquals("old period cleared", 0, smart.acceptedCount());
		assertEquals(REDEEMED, smart.getActivationEpoch());
		verify(notifier, times(1)).notify(anyString());
		verify(notifier).notify("Membership renewed: the game reports 14 days.");
	}

	@Test
	public void pendingSurvivesHopsRestartsAndOtherCharacters()
	{
		smartCharacter(A);
		redeemInSettledSession(A);
		hop();
		serverSetsDays(0);
		advance(SETTLED);
		restartPlugin();
		logout();
		smartCharacter(B);
		saveFor(B, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
		gameDays = 14;
		login(B);
		assertNull("B has no pending activation", pending(B));
		assertEquals(Confidence.LEARNING, savedSmart(B).confidence());
		assertEquals(REDEEMED + ",14", pending(A));

		advance(Duration.ofHours(2));
		relogWith14(A);
		assertEquals(REDEEMED, savedSmart(A).getActivationEpoch());
		assertEquals(Confidence.PROVISIONAL, savedSmart(A).confidence());
	}

	@Test
	public void repeatedAndMesboxMessagesDoNotAddDays()
	{
		smartCharacter(A);
		redeemInSettledSession(A);
		advance(Duration.ofSeconds(3));
		chat(ChatMessageType.GAMEMESSAGE, "", ExpirationScenario.REDEMPTION_MESSAGE);
		assertEquals(REDEEMED + ",14", pending(A));
	}

	@Test
	public void aSecondBondLaterKeepsTheFirstTime()
	{
		smartCharacter(A);
		redeemInSettledSession(A);
		advance(Duration.ofMinutes(1));
		gameConfirmsRedemption();
		assertEquals(REDEEMED + ",28", pending(A));
		relogWithDays(A, 28, "@mes_hl_gre@You have gained 28 days of membership since you last logged in!</col>");
		assertEquals(REDEEMED + 28 * DAY_S, savedSmart(A).estimatedExpiry());
	}

	@Test
	public void playerAndLookalikeMessagesAreIgnored()
	{
		smartCharacter(A);
		gameDays = 0;
		login(A);
		advance(SETTLED);
		String text = ExpirationScenario.REDEMPTION_MESSAGE;
		chat(ChatMessageType.PUBLICCHAT, "Someone", text);
		chat(ChatMessageType.PRIVATECHAT, "Someone", text);
		chat(ChatMessageType.FRIENDSCHAT, "Someone", text);
		chat(ChatMessageType.GAMEMESSAGE, "Someone", text);
		chat(ChatMessageType.MESBOX, "", text);
		chat(ChatMessageType.GAMEMESSAGE, "", "Someone: You've gained 14 days of membership.");
		chat(ChatMessageType.GAMEMESSAGE, "", "You've gained 14 days of membership. Free bonds here!");
		chat(ChatMessageType.GAMEMESSAGE, "", "You've gained lots of days of membership.");
		chat(ChatMessageType.GAMEMESSAGE, "", ExpirationScenario.LOGIN_MESSAGE); // never a redemption time
		assertNull(pending(A));
	}

	@Test
	public void singularDayIsRecognised()
	{
		smartCharacter(A);
		gameDays = 0;
		login(A);
		advance(SETTLED);
		chat(ChatMessageType.GAMEMESSAGE, "", "You've gained 1 day of membership.");
		assertEquals((T0 + SETTLED.getSeconds()) + ",1", pending(A));
	}

	@Test
	public void messageBeforeTheSessionSettledIsNotUsed()
	{
		smartCharacter(A);
		gameDays = 0;
		login(A);
		advance(Duration.ofSeconds(30));
		gameConfirmsRedemption();
		assertNull(pending(A));
	}

	@Test
	public void messageWhileAlreadyAMemberIsNotAnActivation()
	{
		smartCharacter(A);
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, OLD_OBSERVATIONS);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "20");
		gameDays = 20;
		login(A);
		advance(SETTLED);
		gameConfirmsRedemption();
		assertNull(pending(A));
		serverSetsDays(34);
		verify(notifier).notify("Membership increased by 14 days.");
		assertEquals("extension: relearn, no provisional estimate", Confidence.LEARNING, savedSmart(A).confidence());
	}

	@Test
	public void loginMessageWithoutARedemptionGivesNoEstimate() throws Exception
	{
		smartCharacter(A);
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, OLD_OBSERVATIONS);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "20");
		gameDays = 0;
		widgetText = NONE;
		login(A);
		advance(SETTLED);
		logout();
		advance(Duration.ofHours(3)); // bought while logged out
		relogWith14(A);
		assertEquals(Confidence.LEARNING, savedSmart(A).confidence());
		assertEquals(0, savedSmart(A).getObservations().size());
		assertEquals("Membership: 14 days left", widgetText);
		assertEquals("<col=ff981f>Membership Countdown v1.3.1</col></br></br>Mode: Smart Tracking</br>Status: Learning"
			+ "</br></br>Learning progress: 0 of 2</br>Waiting for a live day change.</br>Day changes seen live: 0", tooltip());
		verify(notifier, times(1)).notify("Membership renewed: the game reports 14 days.");
	}

	@Test
	public void pendingThatDisagreesWithTheGameIsNotUsed()
	{
		smartCharacter(A);
		redeemInSettledSession(A);
		// Another 14 days were added elsewhere before the relog: the game reports 28.
		relogWithDays(A, 28, "@mes_hl_gre@You have gained 28 days of membership since you last logged in!</col>");
		assertEquals(Confidence.LEARNING, savedSmart(A).confidence());
		assertNull(pending(A));
	}

	@Test
	public void loginMessageThatDisagreesWithPendingIsNotUsed()
	{
		smartCharacter(A);
		redeemInSettledSession(A);
		relogWithDays(A, 14, "@mes_hl_gre@You have gained 7 days of membership since you last logged in!</col>");
		assertEquals(Confidence.LEARNING, savedSmart(A).confidence());
	}

	@Test
	public void stalePendingExpires()
	{
		smartCharacter(A);
		redeemInSettledSession(A);
		logout();
		advance(Duration.ofDays(15)); // its 14 days would have run out
		gameDays = 0;
		login(A);
		assertNull(pending(A));
		advance(SETTLED);
		widgetText = "Membership: 14 days left";
		serverSetsDays(14); // a later, live activation is used instead
		assertTrue(savedSmart(A).getActivationEpoch() > REDEEMED + 14 * DAY_S);
	}

	@Test
	public void temporaryZeroAfterTheRelogDoesNotLosePending()
	{
		smartCharacter(A);
		redeemInSettledSession(A);
		logout();
		gameDays = 0;
		login(A); // the usual 0 before the game sends the days
		advance(Duration.ofSeconds(1));
		assertEquals(REDEEMED + ",14", pending(A));
		chat(ChatMessageType.GAMEMESSAGE, "", ExpirationScenario.LOGIN_MESSAGE);
		serverSetsDays(14);
		assertEquals(REDEEMED, savedSmart(A).getActivationEpoch());
	}

	@Test
	public void rolloversRefineTheRedemptionEstimate()
	{
		smartCharacter(A);
		redeemInSettledSession(A);
		relogWith14(A);
		advance(Duration.ofSeconds(REDEEMED + DAY_S - clock.instant().getEpochSecond()));
		serverSetsDays(13);
		assertEquals(Confidence.PROVISIONAL, savedSmart(A).confidence());
		assertEquals(1, savedSmart(A).acceptedCount());
		assertEquals("Membership: ~13d 0h 0m", widgetText);
		advance(Duration.ofDays(1));
		serverSetsDays(12);
		assertEquals(Confidence.ESTIMATED, savedSmart(A).confidence());
	}

	@Test
	public void resetClearsPending()
	{
		smartCharacter(A);
		redeemInSettledSession(A);
		userSelects(MembershipCountdownConfig.RESET_SMART_KEY, "true");
		assertNull(pending(A));
	}

	@Test
	public void manualModeKeepsItsCountdownAndStillRecordsPending()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		saveManualExpiration(A);
		redeemInSettledSession(A);
		assertEquals(REDEEMED + ",14", pending(A));
		assertEquals("MANUAL", savedFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY));
	}

	@Test
	public void settingChangedAtTheLoginScreenIsExplainedAtTheNextLogin()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART"); // no character logged in
		login(A);
		assertEquals("AUTOMATIC", savedFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY));
		verify(client, times(1)).addChatMessage(any(), anyString(),
			contains("A setting change made while logged out was not saved"), any());
		verify(client, times(1)).addChatMessage(any(), anyString(), contains("uses the Automatic tracking mode"), any());

		logout();
		login(A);
		verify(client, times(1)).addChatMessage(any(), anyString(), contains("was not saved"), any());
	}

	// --- 1.3.1: redemption before the session settled, on a character whose membership is confirmed expired ---

	private static final long EXPIRED_AT = T0 - 1500;

	/** Six accepted live day changes of the ended period, its last known day and the expiry marker. */
	private void expiredCharacter(String profile)
	{
		smartCharacter(profile);
		StringBuilder old = new StringBuilder("1|0|");
		for (int left = 6; left >= 1; left--)
		{
			old.append(left < 6 ? ";" : "").append(left + 1).append(',').append(left).append(',')
				.append(EXPIRED_AT - left * DAY_S).append(",1,SESSION,1");
		}
		saveFor(profile, AccountMembershipStore.SMART_TRACKING_KEY, old.toString());
		saveFor(profile, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "1");
		saveFor(profile, AccountMembershipStore.EXPIRED_AT_KEY, Long.toString(EXPIRED_AT));
	}

	private void redeemAfterExpiry(int secondsIntoSession)
	{
		expiredCharacter(A);
		gameDays = 0;
		widgetText = NONE;
		login(A);
		refreshTicks(secondsIntoSession);
		gameConfirmsRedemption();
	}

	@Test
	public void reportedBondRedeemed92SecondsAfterStartAfterExpiry()
	{
		expiredCharacter(A);
		restartPlugin(); // the full client restart before the redemption
		gameDays = 0;
		widgetText = NONE;
		login(A);
		refreshTicks(92);
		assertEquals(TrackingStatus.EXPIRED, plugin.currentStatus());
		assertEquals(6, savedSmart(A).acceptedCount());
		gameConfirmsRedemption();
		assertEquals((T0 + 92) + ",14", pending(A));
		assertEquals(TrackingStatus.MEMBERSHIP_PENDING, plugin.currentStatus());
		assertEquals("no countdown before the game confirms the days", NONE, widgetText);
		assertEquals("old period kept until then", 6, savedSmart(A).acceptedCount());

		refreshTicks(61); // the session settles meanwhile; relog a minute after the redemption
		relogWith14(A);
		refreshTicks(125);
		assertEquals(TrackingStatus.SMART_PROVISIONAL, plugin.currentStatus());
		assertEquals("from the redemption, not the login", T0 + 92, savedSmart(A).getActivationEpoch());
		assertEquals(T0 + 92 + 14 * DAY_S, savedSmart(A).estimatedExpiry());
		assertEquals(0, savedSmart(A).acceptedCount());
		assertNull(savedFor(A, AccountMembershipStore.EXPIRED_AT_KEY));
		assertNull(pending(A));
		assertEquals("Membership: ~13d 23h 56m", widgetText);
	}

	@Test
	public void redemptionAfterExpiryIsUsedOnceDaysHadTimeToArrive()
	{
		for (int seconds : new int[] {60, 119, 120, 200})
		{
			long start = clock.instant().getEpochSecond();
			redeemAfterExpiry(seconds);
			assertEquals(seconds + " s", (start + seconds) + ",14", pending(A));
			relogWith14(A);
			assertEquals(seconds + " s", Confidence.PROVISIONAL, savedSmart(A).confidence());
			assertEquals(seconds + " s", start + seconds + 14 * DAY_S, savedSmart(A).estimatedExpiry());
			logout();
		}
	}

	@Test
	public void earlyRedemptionAfterExpirySurvivesARestartBeforeTheDaysArrive()
	{
		redeemAfterExpiry(92);
		logout();
		restartPlugin();
		advance(Duration.ofMinutes(30));
		assertEquals((T0 + 92) + ",14", pending(A));
		relogWith14(A);
		assertEquals(T0 + 92 + 14 * DAY_S, savedSmart(A).estimatedExpiry());
		assertEquals(TrackingStatus.SMART_PROVISIONAL, plugin.currentStatus());
	}

	@Test
	public void earlyRedemptionAfterExpiryThatDisagreesWithTheGameIsNotUsed()
	{
		redeemAfterExpiry(92);
		relogWithDays(A, 28, null);
		assertEquals(Confidence.LEARNING, savedSmart(A).confidence());
		assertEquals("Membership: 28 days left", widgetText);
		assertNull(pending(A));
	}

	@Test
	public void staleExpiryMarkerWithDaysStillLoadingIsNotAnActivation()
	{
		// Renewed elsewhere for 14 days: the marker is stale and the login's 0 is only missing data.
		redeemAfterExpiry(59);
		assertNull(pending(A));
		serverSetsDays(14); // the other purchase arrives; it would have matched the message's 14 days
		assertEquals(Confidence.LEARNING, savedSmart(A).confidence());
		assertEquals(-1, savedSmart(A).estimatedExpiry());
	}

	@Test
	public void staleExpiryMarkerIsClearedByTheGamesDaysBeforeTheRedemption()
	{
		expiredCharacter(A);
		gameDays = 0;
		login(A);
		serverSetsDays(14); // renewed elsewhere, reported normally right after the login
		refreshTicks(92);
		gameConfirmsRedemption();
		assertNull("already a member: an extension, not an activation", pending(A));
		assertEquals(Confidence.LEARNING, savedSmart(A).confidence());
	}

	@Test
	public void earlyRedemptionWithoutAnExpiryMarkerIsStillNotUsed()
	{
		smartCharacter(A);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "1");
		gameDays = 0;
		login(A);
		refreshTicks(119);
		gameConfirmsRedemption();
		assertNull(pending(A));
	}

	@Test
	public void redemptionAfterExpiryInAnInterruptedOrFreshSessionIsNotUsed()
	{
		expiredCharacter(A);
		gameDays = 0;
		login(A);
		refreshTicks(92);
		setGameState(GameState.CONNECTION_LOST);
		gameConfirmsRedemption();
		assertNull("connection lost", pending(A));
		setGameState(GameState.LOGGED_IN);
		refreshTicks(59);
		gameConfirmsRedemption();
		assertNull("the wait starts again after a reconnect", pending(A));
		refreshTicks(10);
		suspendComputer(Duration.ofMinutes(5));
		plugin.scheduleRefresh();
		gameConfirmsRedemption();
		assertNull("computer sleep", pending(A));
	}

	@Test
	public void duplicateEarlyRedemptionMessagesNeverMoveTheActivation()
	{
		redeemAfterExpiry(92);
		refreshTicks(9);
		gameConfirmsRedemption();
		assertEquals("repeat of the same message", (T0 + 92) + ",14", pending(A));
		refreshTicks(60);
		gameConfirmsRedemption();
		assertEquals("a later one is another Bond: more days, same start", (T0 + 92) + ",28", pending(A));
	}

	@Test
	public void earlyRedemptionStaysWithItsCharacter()
	{
		redeemAfterExpiry(92);
		logout();
		expiredCharacter(B);
		relogWith14(B);
		assertNull(pending(B));
		assertEquals("B redeemed nothing", Confidence.LEARNING, savedSmart(B).confidence());
		assertEquals((T0 + 92) + ",14", pending(A));
		relogWith14(A);
		assertEquals(T0 + 92, savedSmart(A).getActivationEpoch());
	}

	@Test
	public void testModeMessagesNeverTouchTheExpiredCharactersRealData()
	{
		expiredCharacter(A);
		String smart = savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY);
		gameDays = 0;
		login(A);
		refreshTicks(92);
		assertTrue(plugin.enterTestMode(clock, () -> 0));
		gameConfirmsRedemption();
		refreshTicks(130);
		plugin.simulateGameMessage(ChatMessageType.GAMEMESSAGE, "", ExpirationScenario.REDEMPTION_MESSAGE);
		plugin.exitTestMode();
		assertNull(pending(A));
		assertEquals(Long.toString(EXPIRED_AT), savedFor(A, AccountMembershipStore.EXPIRED_AT_KEY));
		assertEquals(smart, savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
	}
}
