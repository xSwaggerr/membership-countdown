package com.membershipcountdown;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import net.runelite.api.GameState;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.verify;

/**
 * 1.3.0 Batch 6: the one-time welcome for a new installation, decided by the same installed-version check as the
 * update notice (Batch 3.1), so the two can never both appear. Synthetic data only.
 */
public class WelcomeMessageTest extends PluginTestHarness
{
	private static final long T0 = 1898589600L; // 2030-03-01T10:00:00Z
	private static final String MARKER = G + "." + MembershipCountdownConfig.INSTALLED_VERSION_KEY;
	private static final String WELCOME = "Membership Countdown - Welcome!";
	private static final String UPDATED = "Membership Countdown: Updated ";

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC);
	}

	private List<String> chat()
	{
		ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
		verify(client, atLeast(0)).addChatMessage(any(), anyString(), text.capture(), any());
		return text.getAllValues();
	}

	private long welcomes()
	{
		return chat().stream().filter(WELCOME::equals).count();
	}

	private long updates()
	{
		return chat().stream().filter(line -> line.startsWith(UPDATED)).count();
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

	private void loginA()
	{
		login(A);
		advance(Duration.ofSeconds(1));
	}

	@Test
	public void newInstallationIsWelcomedOnceWithAllLinesInOrder()
	{
		startWithMarker(null);
		config.put(G + ".trackingMode", "AUTOMATIC"); // defaults written by RuneLite: not an existing installation
		config.put(G + ".timeZone", "UTC");
		loginA();
		List<String> chat = chat();
		int at = chat.indexOf(WELCOME);
		assertTrue(chat.toString(), at >= 0);
		assertEquals(MembershipCountdownPlugin.welcomeLines(), chat.subList(at, at + MembershipCountdownPlugin.welcomeLines().size()));
		assertEquals(0, updates());
		assertEquals("1.3.1", config.get(MARKER));
		// Every first load saves the default mode for the character (as before 1.3.0); the welcome changes nothing.
		assertEquals("default mode kept", "AUTOMATIC", savedFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY));
		assertNull(savedFor(A, MembershipCountdownConfig.TIME_ZONE_KEY));
		assertEquals("AUTOMATIC", panel(MembershipCountdownConfig.TRACKING_MODE_KEY));
		assertEquals("UTC", panel(MembershipCountdownConfig.TIME_ZONE_KEY));
	}

	@Test
	public void linesAreShortClearAndPrivate()
	{
		List<String> lines = MembershipCountdownPlugin.welcomeLines();
		assertEquals(6, lines.size());
		for (String line : lines)
		{
			assertTrue(line, line.length() <= 64);
			assertFalse("no '|': the game hides text before it", line.contains("|"));
			assertFalse(line, line.contains("rsprofile") || line.contains("http") || line.matches(".*\\d.*"));
		}
		assertTrue(lines.get(1).startsWith("Automatic: "));
		assertTrue(lines.get(2).startsWith("Smart Tracking: ") && lines.get(2).contains("estimated")
			&& lines.get(2).contains("not exact"));
		assertTrue(lines.get(3).startsWith("Manual: "));
		assertTrue(lines.get(4).contains("plugin settings"));
		assertTrue(lines.get(5).contains("Account tab"));
	}

	@Test
	public void waitsForChatAndTheCharacterBeforeUsingTheWelcome()
	{
		startWithMarker(null);
		advance(Duration.ofSeconds(30));
		assertEquals(0, welcomes());
		assertNull("not consumed at the login screen", config.get(MARKER));

		gameState = GameState.LOGGED_IN; // logged in, but the profile key arrives late
		rsProfile = null;
		setGameState(GameState.LOGGED_IN);
		advance(Duration.ofSeconds(1));
		assertEquals(0, welcomes());
		assertNull(config.get(MARKER));
		profileKeyArrives(A);
		advance(Duration.ofSeconds(1));
		assertEquals(1, welcomes());
		assertEquals("1.3.1", config.get(MARKER));
	}

	@Test
	public void existingUsersGetTheUpdateNoticeOrNothingNeverTheWelcome()
	{
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14"); // tracked by 1.2.3
		startWithMarker(null);
		loginA();
		assertEquals(1, updates());
		logout();
		startWithMarker("1.2.0");
		loginA();
		assertEquals(2, updates());
		logout();
		startWithMarker("1.3.1");
		loginA();
		assertEquals(2, updates());
		assertEquals(0, welcomes());
	}

	@Test
	public void unreadableOrNewerRecordsAreNeverTreatedAsNewInstallations()
	{
		for (String marker : new String[]{"abc", "", " ", "1.3.0-beta", "1.4.0"})
		{
			startWithMarker(marker); // no saved character data either
			loginA();
			assertEquals(marker, "1.3.1", config.get(MARKER));
			logout();
		}
		assertEquals(0, welcomes());
		assertEquals(0, updates());
	}

	@Test
	public void shownOnceAcrossEveryOrdinaryEvent()
	{
		startWithMarker(null);
		loginA();
		hop();
		connectionLostAndBack(5, 14);
		logout();
		loginA();
		logout();
		login(B);
		advance(Duration.ofSeconds(1));
		disablePlugin();
		enablePlugin();
		restartPlugin();
		advance(Duration.ofSeconds(1));
		generalReset(true, true);
		generalReset(false);
		restartPlugin();
		advance(Duration.ofMinutes(10));
		assertEquals(1, welcomes());
		assertEquals(0, updates());
	}

	@Test
	public void runeLiteProfileSwitchesNeverRepeatIt()
	{
		startWithMarker(null);
		loginA();
		switchRuneLiteProfile(Collections.emptyMap()); // a profile without a record: recorded silently
		runClientThread();
		assertEquals("1.3.1", config.get(MARKER));
		restartPlugin();
		advance(Duration.ofSeconds(1));
		assertEquals(1, welcomes());
	}

	@Test
	public void masterSwitchOffSuppressesItForGood()
	{
		config.put(G + ".warningsEnabled", "false");
		startWithMarker(null);
		loginA();
		assertEquals(0, welcomes());
		assertEquals("decided: recorded", "1.3.1", config.get(MARKER));
		userSelects("warningsEnabled", "true");
		logout();
		loginA();
		restartPlugin();
		advance(Duration.ofSeconds(1));
		assertEquals(0, welcomes());
	}

	@Test
	public void theUpdateNotificationSettingDoesNotHideTheWelcome()
	{
		config.put(G + ".notifyPluginUpdate", "false");
		startWithMarker(null);
		loginA();
		assertEquals(1, welcomes());
	}

	@Test
	public void testModeNeitherShowsNorConsumesIt()
	{
		startWithMarker(null);
		loginA();
		Map<String, String> before = characterData(A);
		assertTrue(plugin.enterTestMode(new AdjustableClock(Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC), 0), () -> 14));
		plugin.restartTestMode(new AdjustableClock(Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC), 0), () -> 3);
		plugin.exitTestMode();
		assertEquals(1, welcomes());
		assertEquals("1.3.1", config.get(MARKER));
		assertEquals(before, characterData(A));
		for (String key : config.keySet())
		{
			assertTrue(key, !key.endsWith(MembershipCountdownConfig.INSTALLED_VERSION_KEY) || key.equals(MARKER));
		}
	}

	@Test
	public void theWelcomeChangesNoCharacterData()
	{
		startWithMarker("1.3.1");
		loginA();
		logout();
		Map<String, String> before = characterData(A);
		config.remove(MARKER); // as if new: A's data now marks an existing installation, so B is used
		startWithMarker(null);
		login(B);
		advance(Duration.ofSeconds(1));
		assertEquals(1, welcomes());
		assertEquals(before, characterData(A));
		assertEquals("default mode kept", "AUTOMATIC", savedFor(B, MembershipCountdownConfig.TRACKING_MODE_KEY));
		for (String key : new String[]{MembershipCountdownConfig.EXPIRY_DATE_KEY, MembershipCountdownConfig.EXPIRY_TIME_KEY,
			MembershipCountdownConfig.TIME_ZONE_KEY, AccountMembershipStore.SMART_TRACKING_KEY, AccountMembershipStore.ZONE_HINT_SHOWN_KEY})
		{
			assertNull(key, savedFor(B, key));
		}
	}
}
