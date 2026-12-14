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
		assertEquals("<col=ff981f>Membership Countdown v1.3.0</col></br></br>Mode: Smart Tracking</br>Status: Learning"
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
}
