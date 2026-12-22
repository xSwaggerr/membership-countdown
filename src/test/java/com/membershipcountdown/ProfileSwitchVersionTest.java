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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.verify;

/**
 * 1.3.0 Batch 7.2 (audit F-01): a RuneLite settings-profile switch before the first real character load must make
 * the installed-version check use the newly active profile's record. Synthetic data only.
 */
public class ProfileSwitchVersionTest extends PluginTestHarness
{
	private static final long T0 = 1898589600L; // 2030-03-01T10:00:00Z
	private static final String KEY = MembershipCountdownConfig.INSTALLED_VERSION_KEY;
	private static final String MARKER = G + "." + KEY;
	private static final String WELCOME = "Membership Countdown - Welcome!";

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
		return chat().stream().filter(l -> l.startsWith("Membership Countdown: Updated ")).count();
	}

	/** RuneLite starts in a profile with this record (null: none), at the login screen. */
	private void startAtLoginScreen(String marker)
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

	private void switchProfile(String marker)
	{
		switchRuneLiteProfile(marker == null ? Collections.emptyMap() : Collections.singletonMap(KEY, marker));
		runClientThread();
	}

	private void loginA()
	{
		login(A);
		advance(Duration.ofSeconds(1));
	}

	@Test
	public void noRecordThenCurrentProfileBeforeLoginSaysNothing()
	{
		startAtLoginScreen(null);
		switchProfile("1.3.1");
		loginA();
		assertEquals(0, welcomes());
		assertEquals(0, updates());
		assertEquals("1.3.1", config.get(MARKER));
	}

	@Test
	public void olderRecordThenCurrentProfileBeforeLoginSaysNothing()
	{
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
		startAtLoginScreen("1.2.0");
		switchProfile("1.3.1");
		loginA();
		assertEquals(0, updates());
		assertEquals(0, welcomes());
	}

	@Test
	public void currentThenOlderProfileBeforeLoginAnnouncesThatProfilesUpdateOnce()
	{
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
		startAtLoginScreen("1.3.1");
		switchProfile("1.2.0");
		loginA();
		assertTrue(chat().contains("Membership Countdown: Updated from v1.2.0 to v1.3.1! Check GitHub for what's new."));
		assertEquals("1.3.1", config.get(MARKER));
		logout();
		loginA();
		restartPlugin();
		advance(Duration.ofSeconds(1));
		assertEquals(1, updates());
		assertEquals(0, welcomes());
	}

	@Test
	public void manySwitchesBeforeLoginUseTheLastProfile()
	{
		startAtLoginScreen(null);
		switchProfile("1.3.1");
		switchProfile("1.2.0");
		switchProfile("1.3.1"); // last: current version
		loginA();
		assertEquals(0, welcomes());
		assertEquals(0, updates());

		startAtLoginScreen("1.3.1");
		switchProfile(null);
		switchProfile("1.3.1");
		switchProfile(null); // last: no record, and A has saved data from the login above
		loginA();
		assertEquals("no stale record left from an earlier profile", 1, updates());
		assertEquals(0, welcomes());
	}

	@Test
	public void switchWhileTheProfileKeyIsLateUsesTheNewProfile()
	{
		startAtLoginScreen(null);
		gameState = GameState.LOGGED_IN;
		rsProfile = null;
		setGameState(GameState.LOGGED_IN);
		advance(Duration.ofSeconds(1));
		switchProfile("1.3.1");
		profileKeyArrives(A);
		advance(Duration.ofSeconds(1));
		assertEquals(0, welcomes());
		assertEquals(0, updates());
	}

	@Test
	public void afterTheCheckASwitchOnlyRecordsSilently()
	{
		startAtLoginScreen(null);
		loginA();
		assertEquals(1, welcomes());
		switchProfile(null);
		assertEquals("recorded silently in the new profile", "1.3.1", config.get(MARKER));
		switchProfile("1.2.0");
		assertEquals("1.3.1", config.get(MARKER));
		assertEquals(1, welcomes());
		assertEquals(0, updates());
	}

	@Test
	public void switchInTestModeNeverAnnouncesOrTouchesData()
	{
		startAtLoginScreen("1.3.1");
		loginA();
		Map<String, String> before = characterData(A);
		assertTrue(plugin.enterTestMode(new AdjustableClock(Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC), 0), () -> 14));
		switchProfile(null);
		switchProfile("1.2.0");
		if (plugin.isTestModeActive())
		{
			plugin.exitTestMode();
		}
		advance(Duration.ofSeconds(1));
		assertEquals(0, welcomes());
		assertEquals(0, updates());
		assertEquals("1.3.1", config.get(MARKER));
		assertEquals(before, characterData(A));
		for (String key : config.keySet())
		{
			assertTrue(key, !key.endsWith(KEY) || key.equals(MARKER));
		}
	}

	@Test
	public void switchesBeforeLoginChangeNoCharacterData()
	{
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		Map<String, String> before = characterData(A);
		startAtLoginScreen(null);
		switchProfile("1.3.1");
		switchProfile(null);
		assertEquals(before, characterData(A));
		assertNull("nothing recorded before a character load", config.get(MARKER));
	}
}
