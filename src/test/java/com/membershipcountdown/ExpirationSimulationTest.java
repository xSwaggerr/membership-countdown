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
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import net.runelite.api.ChatMessageType;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Runs each Membership Expiration Simulation scenario headlessly, exactly as the TEST MODE plugin does
 * (same ExpirationScenario plans, real plugin logic), on a character whose REAL data is the state after
 * a confirmed expiry. Afterwards the real data and the real Expired display must be unchanged.
 */
public class ExpirationSimulationTest extends PluginTestHarness
{
	private static final long NOW = 1899626400L; // one day after the synthetic expiry
	private static final String REAL_OBSERVATIONS =
		"1|0|14,13,1898416970,0,LOGIN,0;13,12,1898503208,1,SESSION,1;12,11,1898589600,1,SESSION,1";
	private static final String NONE = "Membership: <col=ff0000>None</col>";
	private static final String SIM = MembershipCountdownPlugin.TEST_MODE_GROUP;

	private final int[] simDays = new int[1];
	private ExpirationScenario.Plan plan;
	private Map<String, String> realDataBefore;

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC);
	}

	@Before
	public void realCharacterAfterTheRealExpiry()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, REAL_OBSERVATIONS);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "1");
		saveFor(A, AccountMembershipStore.EXPIRED_AT_KEY, "1899540052"); // 52 s after the synthetic estimate
		gameDays = 0;
		widgetText = NONE;
		login(A);
		assertEquals("Membership: <col=ff0000>Expired</col>", widgetText);
		userSelects("showSmartSeconds", "true");
		realDataBefore = realData();
	}

	@After
	public void realDataAndDisplayAreUntouched()
	{
		plugin.exitTestMode();
		assertEquals(realDataBefore, realData());
		assertEquals("real Expired display back", "Membership: <col=ff0000>Expired</col>", widgetText);
	}

	private Map<String, String> realData()
	{
		Map<String, String> copy = new HashMap<>();
		config.forEach((k, v) ->
		{
			if (k.startsWith(A + "." + G + "."))
			{
				copy.put(k, v);
			}
		});
		return copy;
	}

	/** What the TEST MODE plugin's "Start scenario" does. */
	private void start(ExpirationScenario scenario)
	{
		plan = scenario.prepare(new AccountMembershipStore(configManager, SIM), A, clock.instant().getEpochSecond());
		simDays[0] = plan.days;
		plugin.enterTestMode(clock, () -> simDays[0]);
		clock.advance(Duration.ofSeconds(plan.jumpAfterStart));
		plugin.scheduleRefresh();
	}

	/** One real second: the simulator's tick applies a due day change, then the plugin refreshes. */
	private void second()
	{
		clock.advance(Duration.ofSeconds(1));
		if (plan != null && plan.changeAt > 0 && clock.instant().getEpochSecond() >= plan.changeAt)
		{
			simDays[0] = plan.changeTo;
			plan = null;
		}
		plugin.scheduleRefresh();
	}

	private String simSaved(String key)
	{
		return config.get(A + "." + SIM + "." + key);
	}

	private SmartTracker.Confidence simConfidence()
	{
		return SmartTracker.parse(simSaved(AccountMembershipStore.SMART_TRACKING_KEY)).confidence();
	}

	@Test
	public void scenarioA_delayedExpiry()
	{
		start(ExpirationScenario.A_DELAYED_EXPIRY);
		assertEquals("TEST MODE: <col=ff0000>~0d 0h 1m 0s</col>", widgetText);
		for (int i = 0; i < 59; i++)
		{
			second();
		}
		assertEquals("TEST MODE: <col=ff0000>~0d 0h 0m 1s</col>", widgetText);

		second(); // estimate reached
		assertEquals("TEST MODE: <col=ff0000>Likely expired</col>", widgetText);
		for (int i = 0; i < 51; i++)
		{
			second(); // game still reports 1 day
			assertEquals("never +24 h", "TEST MODE: <col=ff0000>Likely expired</col>", widgetText);
		}
		verify(notifier, times(1)).notify(contains("[TEST MODE] Your membership has likely expired"));

		second(); // 52 s after the estimate the game reports 0
		assertEquals("TEST MODE: <col=ff0000>Expired</col>", widgetText);
		assertNotNull(simSaved(AccountMembershipStore.EXPIRED_AT_KEY));
		verify(notifier, times(1)).notify(contains("likely expired"));
	}

	@Test
	public void scenarioB_renewal()
	{
		start(ExpirationScenario.B_RENEWAL);
		assertEquals("TEST MODE: <col=ff0000>Expired</col>", widgetText);
		for (int i = 0; i < 10; i++)
		{
			second();
		}
		assertEquals("TEST MODE: 14 days left", widgetText);
		assertNull("expired marker cleared", simSaved(AccountMembershipStore.EXPIRED_AT_KEY));
		assertEquals(SmartTracker.Confidence.LEARNING, simConfidence());
		for (int i = 0; i < 5; i++)
		{
			second();
		}
		verify(notifier, times(1)).notify("[TEST MODE] Membership renewed: the game reports 14 days.");
	}

	@Test
	public void scenarioC_wrongEstimateFallsBackToWholeDays()
	{
		start(ExpirationScenario.C_WRONG_ESTIMATE);
		assertEquals("TEST MODE: <col=ff0000>~0d 0h 0m 30s</col>", widgetText);
		for (int i = 0; i < 31; i++)
		{
			second();
		}
		assertEquals("TEST MODE: <col=ff0000>Likely expired</col>", widgetText);
		clock.advance(Duration.ofMinutes(10)); // "Advance clock 10 minutes"
		second();
		assertEquals(SmartTracker.Confidence.INSUFFICIENT_DATA, simConfidence());
		assertEquals("TEST MODE: <col=ff0000>1 day left</col>", widgetText);
	}

	@Test
	public void scenarioC2_lateLoginFallsBackToWholeDays()
	{
		// Fixed in 1.1.5: logged in 60 s before the estimate; the wrong estimate is still discarded.
		start(ExpirationScenario.C2_LATE_LOGIN);
		for (int i = 0; i < 61; i++)
		{
			second();
		}
		assertEquals("TEST MODE: <col=ff0000>Likely expired</col>", widgetText);
		clock.advance(Duration.ofMinutes(9));
		second();
		assertEquals("still within the 10-minute grace", "TEST MODE: <col=ff0000>Likely expired</col>", widgetText);
		clock.advance(Duration.ofMinutes(1)); // "Advance clock 10 minutes" in total
		second();
		assertEquals(SmartTracker.Confidence.INSUFFICIENT_DATA, simConfidence());
		assertEquals("TEST MODE: <col=ff0000>1 day left</col>", widgetText);
	}

	/** The TEST MODE chat echo of a notification. */
	private void verifyChatNotification(int times, String text)
	{
		verify(client, times(times)).addChatMessage(eq(ChatMessageType.GAMEMESSAGE), eq(""),
			contains("[TEST MODE] Notification: " + text), isNull());
	}

	@Test
	public void simulatedNotificationsAreEchoedToChatExactlyOnce()
	{
		start(ExpirationScenario.A_DELAYED_EXPIRY);
		for (int i = 0; i < 120; i++)
		{
			second();
		}
		verifyChatNotification(1, "Your membership has likely expired");

		start(ExpirationScenario.B_RENEWAL);
		for (int i = 0; i < 20; i++)
		{
			second();
		}
		verifyChatNotification(1, "Membership renewed: the game reports 14 days.");
	}

	@Test
	public void disabledNotificationSettingsAreRespected()
	{
		userSelects("notifyLikelyExpired", "false");
		userSelects("notifyExtension", "false");
		start(ExpirationScenario.A_DELAYED_EXPIRY);
		for (int i = 0; i < 61; i++)
		{
			second();
		}
		assertEquals("display unaffected", "TEST MODE: <col=ff0000>Likely expired</col>", widgetText);
		start(ExpirationScenario.B_RENEWAL);
		for (int i = 0; i < 11; i++)
		{
			second();
		}
		assertEquals("TEST MODE: 14 days left", widgetText);
		verify(notifier, never()).notify(anyString());
		verifyChatNotification(0, "");
	}

	@Test
	public void scenarioD_lateDailyRolloverNeverJumpsADay()
	{
		start(ExpirationScenario.D_DELAYED_DAILY_ROLLOVER);
		assertEquals("TEST MODE: ~4d 0h 2m 30s", widgetText);
		for (int i = 0; i < 150; i++)
		{
			second();
		}
		assertEquals("predicted drop now, game still 5 days", "TEST MODE: ~4d 0h 0m 0s", widgetText);
		for (int i = 0; i < 51; i++)
		{
			second();
			assertFalse("never +24 h: " + widgetText, widgetText.contains("~4d 23h"));
		}
		assertEquals("TEST MODE: ~3d 23h 59m 9s", widgetText);
		second(); // the game's late drop arrives (seen live, accepted, re-anchors the estimate)
		assertEquals("TEST MODE: ~4d 0h 0m 0s", widgetText);
		assertEquals("4", simSaved(AccountMembershipStore.LAST_KNOWN_DAYS_KEY));
		assertEquals(3, SmartTracker.parse(simSaved(AccountMembershipStore.SMART_TRACKING_KEY)).acceptedCount());
	}

	@Test
	public void scenarioE_liveActivationIsProvisionalAtOnce()
	{
		start(ExpirationScenario.E_LIVE_ACTIVATION);
		for (int i = 0; i < ExpirationScenario.ACTIVATION_DELAY; i++)
		{
			second();
		}
		assertEquals("TEST MODE: ~14d 0h 0m 0s", widgetText);
		assertEquals(SmartTracker.Confidence.PROVISIONAL, simConfidence());
		second();
		assertEquals("TEST MODE: ~13d 23h 59m 59s", widgetText);
		verify(notifier, never()).notify(anyString());
	}

	@Test
	public void scenarioF_staleObservationsAreCleared()
	{
		start(ExpirationScenario.F_STALE_RECOVERY);
		assertEquals(1, SmartTracker.parse(simSaved(AccountMembershipStore.SMART_TRACKING_KEY)).acceptedCount());
		for (int i = 0; i < ExpirationScenario.ACTIVATION_DELAY; i++)
		{
			second();
		}
		SmartTracker smart = SmartTracker.parse(simSaved(AccountMembershipStore.SMART_TRACKING_KEY));
		assertEquals("old period gone", 0, smart.getObservations().size());
		assertEquals(SmartTracker.Confidence.PROVISIONAL, smart.confidence());
		assertEquals("TEST MODE: ~14d 0h 0m 0s", widgetText);
		verify(notifier, times(1)).notify("[TEST MODE] Membership renewed: the game reports 14 days.");
	}

	@Test
	public void scenarioG_realBondWaitsForTheRelog()
	{
		start(ExpirationScenario.G_REAL_BOND);
		long redeemed = plan.messageAt;
		for (int i = 0; i < ExpirationScenario.ACTIVATION_DELAY; i++)
		{
			second();
		}
		// What the TEST MODE plugin's tick does at messageAt: both copies of the game's line.
		plugin.simulateGameMessage(ChatMessageType.GAMEMESSAGE, "", ExpirationScenario.REDEMPTION_MESSAGE);
		plugin.simulateGameMessage(ChatMessageType.MESBOX, "", ExpirationScenario.REDEMPTION_MESBOX);
		// A real chat line during TEST MODE is ignored.
		plugin.onChatMessage(new net.runelite.api.events.ChatMessage(null, ChatMessageType.GAMEMESSAGE, "",
			ExpirationScenario.REDEMPTION_MESSAGE, null, 0));
		assertEquals(redeemed + ",14", simSaved(AccountMembershipStore.PENDING_ACTIVATION_KEY));
		for (int i = 0; i < 169; i++)
		{
			second(); // the simulated game keeps reporting 0 days
		}
		assertEquals(SmartTracker.Confidence.LEARNING, simConfidence());

		// "Simulate relog": login message, then 14 days.
		plugin.simulateRelog();
		plugin.simulateGameMessage(ChatMessageType.GAMEMESSAGE, "", ExpirationScenario.LOGIN_MESSAGE);
		simDays[0] = 14;
		plugin.scheduleRefresh();
		SmartTracker smart = SmartTracker.parse(simSaved(AccountMembershipStore.SMART_TRACKING_KEY));
		assertEquals(SmartTracker.Confidence.PROVISIONAL, smart.confidence());
		assertEquals("redemption time, not relog time", redeemed, smart.getActivationEpoch());
		assertEquals("TEST MODE: ~13d 23h 57m 11s", widgetText);
		assertNull(simSaved(AccountMembershipStore.PENDING_ACTIVATION_KEY));
	}
}
