package com.membershipcountdown;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import org.junit.Before;
import org.junit.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * V1.1.4 expiry handling. Synthetic saved observations (estimate 12 Mar 2030 10:00:00Z) with the
 * game behaviour seen in real-world testing: varp 1780 still 1 for 52 s after it, then 0 while logged in.
 */
public class ExpirationTest extends PluginTestHarness
{
	private static final String REAL_OBSERVATIONS =
		"1|0|14,13,1898416970,0,LOGIN,0;13,12,1898503208,1,SESSION,1;12,11,1898589600,1,SESSION,1";
	/** Latest accepted rollover 1 Mar 2030 10:00:00Z + 11 days = 12 Mar 2030 10:00:00Z. */
	private static final long E = 1898589600L + 11 * 86400L;
	private static final String NONE = "Membership: <col=ff0000>None</col>";
	private static final String LIKELY = "Membership: <col=ff0000>Likely expired</col>";
	private static final String EXPIRED = "Membership: <col=ff0000>Expired</col>";

	private long start = E - 600; // logged in 10 minutes before the estimate

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(start), ZoneOffset.UTC);
	}

	@Before
	public void savedCharacter()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, REAL_OBSERVATIONS);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "1");
		gameDays = 1;
		widgetText = "Membership: <col=ff0000>1 day left</col>";
	}

	/** The game's script rewrites the line when varp 1780 becomes 0. */
	private void gameEndsMembership()
	{
		widgetText = NONE;
		serverSetsDays(0);
	}

	@Test
	public void lateFinalDropShowsLikelyExpiredInsteadOfAnotherDay()
	{
		login(A);
		userSelects("showSmartSeconds", "true");
		advance(Duration.ofSeconds(590));
		assertEquals("Membership: <col=ff0000>~0d 0h 0m 10s</col>", widgetText);

		advance(Duration.ofSeconds(11)); // 1 s past the estimate, game still reports 1 day
		assertEquals(LIKELY, widgetText);
		advance(Duration.ofSeconds(40)); // V1.1.3 showed ~0d 23h 59m here
		assertEquals(LIKELY, widgetText);
		verify(notifier, times(1)).notify(contains("likely expired"));

		advance(Duration.ofSeconds(1)); // 52 s past the estimate
		gameEndsMembership();
		assertEquals(EXPIRED, widgetText);
		assertNotNull(savedFor(A, AccountMembershipStore.EXPIRED_AT_KEY));
		assertEquals("observations untouched", REAL_OBSERVATIONS, savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
		verify(notifier, times(1)).notify(contains("likely expired"));
	}

	@Test
	public void expiredStaysAfterRelog()
	{
		login(A);
		advance(Duration.ofSeconds(652));
		gameEndsMembership();
		logout();
		widgetText = NONE;
		login(A);
		assertEquals(EXPIRED, widgetText);
	}

	@Test
	public void relogAfterTheEstimateConfirmsExpiryOnceDataSettles()
	{
		// Logged out across the expiry; the next login reports 0 days.
		start = E + 3600;
		setUpHarness();
		savedCharacter();
		gameDays = 0;
		widgetText = NONE;
		login(A);
		assertEquals("first minute: maybe just no data yet", NONE, widgetText);
		advance(Duration.ofSeconds(61));
		assertEquals(EXPIRED, widgetText);
		assertNotNull(savedFor(A, AccountMembershipStore.EXPIRED_AT_KEY));
	}

	@Test
	public void renewalAfterExpiryRecovers()
	{
		login(A);
		advance(Duration.ofSeconds(652));
		gameEndsMembership();
		widgetText = "Membership: 14 days left";
		serverSetsDays(14);
		verify(notifier).notify("Membership renewed: the game reports 14 days.");
		// Renewed live in a settled session (V1.2.2): a provisional estimate from the activation.
		assertEquals("Membership: ~14d 0h 0m", widgetText);
		assertNull(savedFor(A, AccountMembershipStore.EXPIRED_AT_KEY));
		SmartTracker saved = SmartTracker.parse(savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
		assertEquals("new purchase: relearn", 0, saved.acceptedCount());
		assertEquals(SmartTracker.Confidence.PROVISIONAL, saved.confidence());

		restartPlugin();
		verify(notifier, times(1)).notify(contains("renewed"));
	}

	@Test
	public void estimateThatNeverArrivesFallsBackToWholeDays()
	{
		login(A);
		advance(Duration.ofMinutes(10).plusSeconds(1));
		assertEquals(LIKELY, widgetText);
		advance(Duration.ofMinutes(10)); // predicted end + 10 min grace, game still says 1 day
		assertEquals(SmartTracker.Confidence.INSUFFICIENT_DATA,
			SmartTracker.parse(savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY)).confidence());
		assertEquals("Membership: <col=ff0000>1 day left</col>", widgetText);
	}

	@Test
	public void lateLoginBeforeTheEstimateStillDiscardsAWrongOne()
	{
		start = E - 60; // logged in only a minute before the estimate (V1.1.4 kept Likely expired forever)
		setUpHarness();
		savedCharacter();
		login(A);
		advance(Duration.ofSeconds(61));
		assertEquals(LIKELY, widgetText);
		advance(Duration.ofMinutes(10));
		assertEquals(SmartTracker.Confidence.INSUFFICIENT_DATA,
			SmartTracker.parse(savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY)).confidence());
		assertEquals("Membership: <col=ff0000>1 day left</col>", widgetText);
		verify(notifier, times(1)).notify(contains("likely expired"));
		verify(client, never()).addChatMessage(any(), anyString(), contains("Notification"), any());
	}

	@Test
	public void loginLongAfterAWrongEstimateIgnoresTheFirstZero()
	{
		start = E + 3600;
		setUpHarness();
		savedCharacter();
		gameDays = 0; // every login starts with 0 before the game sends the real value
		login(A);
		serverSetsDays(1);
		assertNull("a 0 at login is not an expiry", savedFor(A, AccountMembershipStore.EXPIRED_AT_KEY));
		assertEquals("Membership: <col=ff0000>1 day left</col>", widgetText);
		assertEquals(SmartTracker.Confidence.INSUFFICIENT_DATA,
			SmartTracker.parse(savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY)).confidence());
	}

	@Test
	public void lateDailyDropNoLongerAddsADay()
	{
		// The next 11 -> 10 drop, predicted a day later, arrives 20 s late.
		start = 1898676000L - 600;
		setUpHarness();
		savedCharacter();
		gameDays = 11;
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "11");
		widgetText = "Membership: 11 days left";
		login(A);
		advance(Duration.ofSeconds(620));
		assertEquals("V1.1.3 showed ~10d 23h 59m here", "Membership: ~9d 23h 59m", widgetText);
		serverSetsDays(10); // accepted live drop: the newest rollover re-anchors the estimate 20 s later
		assertEquals("Membership: ~10d 0h 0m", widgetText);
	}

	@Test
	public void realNonMembersKeepTheGamesText()
	{
		gameDays = 0;
		widgetText = NONE;
		login(B);
		advance(Duration.ofSeconds(61));
		assertEquals(NONE, widgetText);
		verify(notifier, never()).notify(anyString());
	}

	@Test
	public void testModeExpiryStaysSeparate()
	{
		login(A);
		int[] simDays = {1};
		plugin.enterTestMode(clock, () -> simDays[0]);
		simDays[0] = 0;
		widgetText = NONE;
		plugin.scheduleRefresh();
		plugin.exitTestMode();
		assertNull("real data has no expiry marker", savedFor(A, AccountMembershipStore.EXPIRED_AT_KEY));
		assertFalse(widgetText.contains("TEST MODE"));
	}
}
