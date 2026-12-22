package com.membershipcountdown;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Map;
import net.runelite.api.GameState;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 1.3.0 Batch 3.1: a one-time chat message when the installed plugin version goes up, detected only from the
 * locally recorded version. Synthetic data only; no network.
 */
public class PluginUpdateNoticeTest extends PluginTestHarness
{
	private static final long T0 = 1898589600L; // 2030-03-01T10:00:00Z
	private static final String MARKER = G + "." + MembershipCountdownConfig.INSTALLED_VERSION_KEY;
	private static final String FROM_123 = "Membership Countdown: Updated from v1.2.3 to v1.3.1! Check GitHub for what's new.";
	private static final String UNKNOWN_PREVIOUS = "Membership Countdown: Updated to v1.3.1! Check GitHub for what's new.";

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC);
	}

	/** RuneLite restart with this installed-version record (null: none), at the login screen. */
	private void startWithMarker(String marker)
	{
		if (marker == null)
		{
			config.remove(MARKER);
		}
		else
		{
			config.put(MARKER, marker);
		}
		gameState = GameState.LOGIN_SCREEN;
		restartPlugin();
	}

	/** Data that only this plugin writes: the character was tracked by an earlier version. */
	private void existingCharacter(String profile)
	{
		saveFor(profile, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
	}

	private void verifyNotices(int count)
	{
		verify(client, times(count)).addChatMessage(any(), anyString(), contains("Updated "), any());
	}

	private void loginA()
	{
		gameDays = 14;
		login(A);
		advance(Duration.ofSeconds(1));
	}

	@Test
	public void upgradeFromARecordedVersionNamesBothVersionsOnce()
	{
		existingCharacter(A);
		startWithMarker("1.2.3");
		verifyNotices(0);
		loginA();
		verify(client).addChatMessage(any(), eq(""), eq(FROM_123), any());
		verifyNotices(1);
		assertEquals("1.3.1", config.get(MARKER));
	}

	@Test
	public void upgradeFrom123WithoutARecordIsAnnouncedWithoutInventingAVersion()
	{
		existingCharacter(A);
		startWithMarker(null);
		loginA();
		verify(client).addChatMessage(any(), eq(""), eq(UNKNOWN_PREVIOUS), any());
		verifyNotices(1);
		assertEquals("1.3.1", config.get(MARKER));
	}

	@Test
	public void freshInstallationGetsNoUpdateMessage()
	{
		startWithMarker(null);
		config.put(G + ".trackingMode", "AUTOMATIC"); // RuneLite writes defaults itself: not evidence
		config.put(G + ".notifyPluginUpdate", "true");
		loginA();
		verifyNotices(0);
		assertEquals("recorded silently", "1.3.1", config.get(MARKER));
	}

	@Test
	public void sameVersionRestartsSayNothing()
	{
		existingCharacter(A);
		startWithMarker("1.3.1");
		loginA();
		restartPlugin();
		advance(Duration.ofSeconds(1));
		verifyNotices(0);
	}

	@Test
	public void deliveredOnceAcrossLoginsHopsReconnectsSwitchesAndPluginToggles()
	{
		existingCharacter(A);
		existingCharacter(B);
		startWithMarker("1.2.3");
		loginA();
		logout();
		loginA();
		hop();
		connectionLostAndBack(5, 14);
		logout();
		login(B);
		advance(Duration.ofSeconds(1));
		disablePlugin();
		enablePlugin();
		restartPlugin();
		advance(Duration.ofSeconds(1));
		verifyNotices(1);
	}

	@Test
	public void waitsForChatAndForTheCharacterWithoutRepeating()
	{
		existingCharacter(A);
		startWithMarker("1.2.3");
		advance(Duration.ofSeconds(30)); // login screen: no chat yet
		verifyNotices(0);
		assertEquals("not consumed before it could be shown", "1.2.3", config.get(MARKER));

		gameState = GameState.LOGGED_IN; // logged in, but the character's profile key arrives late
		rsProfile = null;
		setGameState(GameState.LOGGED_IN);
		advance(Duration.ofSeconds(1));
		verifyNotices(0);
		profileKeyArrives(A);
		advance(Duration.ofSeconds(1));
		verifyNotices(1);
	}

	@Test
	public void masterSwitchOffRecordsSilentlyAndNeverShowsItLater()
	{
		existingCharacter(A);
		config.put(G + ".warningsEnabled", "false");
		startWithMarker("1.2.3");
		loginA();
		assertEquals("1.3.1", config.get(MARKER));
		userSelects("warningsEnabled", "true");
		logout();
		loginA();
		restartPlugin();
		advance(Duration.ofSeconds(1));
		verifyNotices(0);
	}

	@Test
	public void updateNotificationOffRecordsSilently()
	{
		existingCharacter(A);
		config.put(G + ".notifyPluginUpdate", "false");
		startWithMarker("1.2.3");
		loginA();
		verifyNotices(0);
		assertEquals("1.3.1", config.get(MARKER));
		userSelects("notifyPluginUpdate", "true");
		restartPlugin();
		advance(Duration.ofSeconds(1));
		verifyNotices(0);
	}

	@Test
	public void downgradeAndUnreadableRecordsAreNeverCalledUpdates()
	{
		existingCharacter(A);
		for (String marker : new String[]{"1.4.0", "1.10.0", "2", "abc", "1..2", "1.3.0-beta", "v1.2.3", " "})
		{
			startWithMarker(marker);
			loginA();
			assertEquals(marker, "1.3.1", config.get(MARKER));
			logout();
		}
		verifyNotices(0);
	}

	@Test
	public void versionsCompareAsNumbers()
	{
		assertTrue(MembershipCountdownPlugin.compareVersions(new int[]{1, 9, 0}, new int[]{1, 10, 0}) < 0);
		assertTrue(MembershipCountdownPlugin.compareVersions(new int[]{1, 10, 0}, new int[]{1, 9, 9}) > 0);
		assertEquals(0, MembershipCountdownPlugin.compareVersions(new int[]{1, 3}, new int[]{1, 3, 0}));
		assertEquals(3, MembershipCountdownPlugin.parseVersion("1.10.0")[0] + MembershipCountdownPlugin.parseVersion("1.10.0")[2] + 2);
		assertEquals(10, MembershipCountdownPlugin.parseVersion("1.10.0")[1]);
		assertNull(MembershipCountdownPlugin.parseVersion("1.3.0-beta"));
		assertNull(MembershipCountdownPlugin.parseVersion(""));
		assertNull(MembershipCountdownPlugin.parseVersion(null));
		assertEquals("Updated from v1.2.10 to v1.3.1! Check GitHub for what's new.",
			MembershipCountdownPlugin.updateNotice("1.2.10", false));
		assertNull("1.10.0 is newer than 1.3.1", MembershipCountdownPlugin.updateNotice("1.10.0", true));
		assertNull("the current version itself", MembershipCountdownPlugin.updateNotice("1.3.1", true));
		assertEquals("a short record is compared part by part (1.3 = 1.3.0, older than 1.3.1)",
			"Updated from v1.3 to v1.3.1! Check GitHub for what's new.", MembershipCountdownPlugin.updateNotice("1.3", true));
		assertNull("no record, new installation", MembershipCountdownPlugin.updateNotice(null, false));
		assertNull("an empty record is unreadable, not missing", MembershipCountdownPlugin.updateNotice("", true));
	}

	@Test
	public void generalResetKeepsTheRecordAndCannotRepeatOrLoseTheNotice()
	{
		existingCharacter(A);
		startWithMarker("1.2.3");
		generalReset(false); // before the notice could be shown
		assertEquals("1.2.3", config.get(MARKER));
		loginA();
		verifyNotices(1);
		generalReset(true, true);
		restartPlugin();
		advance(Duration.ofSeconds(1));
		assertEquals("1.3.1", config.get(MARKER));
		verifyNotices(1);
	}

	@Test
	public void runeLiteProfileSwitchesNeverRepeatIt()
	{
		existingCharacter(A);
		startWithMarker("1.2.3");
		loginA();
		switchRuneLiteProfile(Collections.emptyMap()); // another settings profile, with no version record
		runClientThread();
		assertEquals("recorded silently in that profile", "1.3.1", config.get(MARKER));
		switchRuneLiteProfile(Collections.singletonMap(MembershipCountdownConfig.INSTALLED_VERSION_KEY, "1.2.3"));
		restartPlugin();
		advance(Duration.ofSeconds(1));
		verifyNotices(1);
	}

	@Test
	public void testModeNeitherConsumesNorWritesTheRecord()
	{
		existingCharacter(A);
		startWithMarker("1.3.1");
		loginA();
		assertTrue(plugin.enterTestMode(new AdjustableClock(Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC), 0), () -> 14));
		plugin.restartTestMode(new AdjustableClock(Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC), 0), () -> 3);
		plugin.exitTestMode();
		verifyNotices(0);
		assertEquals("1.3.1", config.get(MARKER));
		assertNull("no record in the TEST MODE data", config.get(A + "." + MembershipCountdownPlugin.TEST_MODE_GROUP + "."
			+ MembershipCountdownConfig.INSTALLED_VERSION_KEY));
		for (String key : config.keySet())
		{
			assertTrue("the record is never per character: " + key,
				!key.endsWith(MembershipCountdownConfig.INSTALLED_VERSION_KEY) || key.equals(MARKER));
		}
	}

	@Test
	public void theNoticeChangesNoCharacterData()
	{
		existingCharacter(A);
		startWithMarker("1.3.1");
		loginA();
		Map<String, String> before = characterData(A);
		config.put(MARKER, "1.2.3");
		restartPlugin(); // logged in: shown at once
		verify(client).addChatMessage(any(), eq(""), eq(FROM_123), any());
		assertEquals(before, characterData(A));
		verify(client, never()).addChatMessage(any(), anyString(), contains("rsprofile"), any());
	}
}
