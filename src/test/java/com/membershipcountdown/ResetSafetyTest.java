package com.membershipcountdown;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 1.3.0 Batch 2: RuneLite's general Reset button must reset ordinary preferences without touching any
 * character's tracking data, and "Reset learned observations" must only ever reset the character it was
 * meant for. Synthetic characters and data only.
 */
public class ResetSafetyTest extends PluginTestHarness
{
	private static final long T0 = 1898589600L; // 2030-03-01T10:00:00Z
	private static final long DAY_S = 86400L;
	private static final String MODE = MembershipCountdownConfig.TRACKING_MODE_KEY;
	private static final String DATE = MembershipCountdownConfig.EXPIRY_DATE_KEY;
	private static final String TIME = MembershipCountdownConfig.EXPIRY_TIME_KEY;
	private static final String ZONE = MembershipCountdownConfig.TIME_ZONE_KEY;
	private static final String RESET = MembershipCountdownConfig.RESET_SMART_KEY;
	/** Bond activation plus two consistent live rollovers: Estimated, with an activation time kept. */
	private static final String LEARNED = "2|0|" + (T0 - 3600 - 2 * DAY_S) + ",16|"
		+ "16,15," + (T0 - 3600 - DAY_S) + ",1,SESSION,1;15,14," + (T0 - 3600) + ",1,SESSION,1";

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC);
	}

	/**
	 * Character A: Manual mode (not the default) with a Helsinki expiration matching the game's 14 days, and
	 * learned Smart data with a Bond activation. Character B: Smart Tracking with a pending Bond activation
	 * and an expiry marker. Non-default global preferences. A is logged in and settled.
	 */
	private void setUpCharacters()
	{
		setUpCharacters(14, "2030-03-15");
	}

	/** As {@link #setUpCharacters()}, with the game reporting {@code days} and a matching Manual date. */
	private void setUpCharacters(int days, String manualDate)
	{
		saveFor(A, MODE, "MANUAL");
		saveFor(A, DATE, manualDate);
		saveFor(A, TIME, "10:00:00");
		saveFor(A, ZONE, "Europe/Helsinki");
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, LEARNED);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, Integer.toString(days));
		saveFor(B, MODE, "SMART");
		saveFor(B, AccountMembershipStore.PENDING_ACTIVATION_KEY, (T0 - 100) + ",14");
		saveFor(B, AccountMembershipStore.EXPIRED_AT_KEY, Long.toString(T0 - 5 * DAY_S));
		saveFor(B, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "0");
		config.put(G + ".showSmartSeconds", "true");
		config.put(G + ".dynamicColors", "false");
		config.put(G + ".notifyThreeDays", "false");
		config.put(G + ".notifyExtension", "false");
		config.put(G + ".showEstimate", "false");

		SmartTracker learned = SmartTracker.parse(LEARNED);
		assertEquals("test data is Estimated", SmartTracker.Confidence.ESTIMATED, learned.confidence());
		assertTrue("test data keeps a Bond activation", learned.getActivationEpoch() > 0);

		gameDays = days;
		login(A);
		advance(Duration.ofSeconds(121));
		assertEquals("panel shows A's mode", "MANUAL", panel(MODE));
		assertEquals("Europe/Helsinki", panel(ZONE));
		assertTrue(widgetText, showsManualCountdown());
	}

	private void assertGlobalPreferencesReset()
	{
		assertEquals("false", panel("showSmartSeconds")); // RuneLite saves a false default as "false"
		for (String key : new String[]{"dynamicColors", "notifyExtension", "notifyThreeDays", "showEstimate"})
		{
			assertEquals(key, "true", panel(key));
		}
	}

	private void assertPanelShowsA()
	{
		assertEquals("MANUAL", panel(MODE));
		assertEquals("2030-03-15", panel(DATE));
		assertEquals("10:00:00", panel(TIME));
		assertEquals("Europe/Helsinki", panel(ZONE));
	}

	/**
	 * A's saved data, except the Automatic-mode warning record. If the client thread saved a reset edit before
	 * resetConfiguration() undid it, A was briefly in Automatic mode, which starts that record (no warning sent).
	 */
	private Map<String, String> protectedData(String profile)
	{
		Map<String, String> data = characterData(profile);
		String autoWarnings = data.remove(profile + "." + G + "." + AccountMembershipStore.AUTO_WARNING_STATE_KEY);
		assertTrue("no Automatic warning recorded as sent: " + autoWarnings, autoWarnings == null || autoWarnings.endsWith("|"));
		return data;
	}

	private void generalResetKeepsEverything(boolean deferred, boolean clientThreadBetweenWrites)
	{
		setUpCharacters();
		Map<String, String> a = characterData(A);
		Map<String, String> b = characterData(B);

		deferClientThread = deferred;
		generalReset(clientThreadBetweenWrites);
		runClientThread();
		deferClientThread = false;
		advance(Duration.ofSeconds(1));

		if (deferred && !clientThreadBetweenWrites)
		{
			// The usual case: the reset's edits are withdrawn before they run; nothing at all changes.
			assertEquals("A's data unchanged", a, characterData(A));
		}
		else
		{
			Map<String, String> expected = new java.util.TreeMap<>(a);
			assertEquals("A's data restored", expected, withoutAutoWarnings(characterData(A), a));
		}
		verify(notifier, never()).notify(anyString());
		assertEquals("B's data unchanged", b, characterData(B));
		assertPanelShowsA();
		assertGlobalPreferencesReset();
		assertTrue("still the Manual countdown", showsManualCountdown());
		verify(client, never()).addChatMessage(any(), anyString(), contains("observations reset"), any());
	}

	/** {@code data} with the Automatic warning record as it was in {@code before}, after checking none was sent. */
	private Map<String, String> withoutAutoWarnings(Map<String, String> data, Map<String, String> before)
	{
		String key = A + "." + G + "." + AccountMembershipStore.AUTO_WARNING_STATE_KEY;
		protectedData(A);
		Map<String, String> result = new java.util.TreeMap<>(data);
		result.remove(key);
		if (before.containsKey(key))
		{
			result.put(key, before.get(key));
		}
		return result;
	}

	@Test
	public void generalResetWithQueuedEditsKeepsCharacterData()
	{
		generalResetKeepsEverything(true, false);
	}

	@Test
	public void generalResetKeepsCharacterDataWhenTheClientThreadRunsMidway()
	{
		generalResetKeepsEverything(true, true);
	}

	@Test
	public void generalResetKeepsCharacterDataWhenEditsRunAtOnce()
	{
		generalResetKeepsEverything(false, false);
	}

	@Test
	public void editsAfterAGeneralResetStillWork()
	{
		setUpCharacters();
		deferClientThread = true;
		generalReset(false);
		userSelects(MODE, "AUTOMATIC"); // the user's next action, queued behind the reset
		runClientThread();
		deferClientThread = false;

		assertEquals("AUTOMATIC", savedFor(A, MODE));
		assertEquals("2030-03-15", savedFor(A, DATE));
		userSelects(ZONE, "UTC");
		assertEquals("UTC", savedFor(A, ZONE));
		userSelects(DATE, "");
		assertNull("a deliberate clear still works", savedFor(A, DATE));
	}

	@Test
	public void repeatedGeneralResetsStaySafe()
	{
		setUpCharacters();
		Map<String, String> a = characterData(A);
		for (int i = 0; i < 3; i++)
		{
			generalReset(i == 1);
			runClientThread();
		}
		advance(Duration.ofSeconds(1));
		assertEquals(a, withoutAutoWarnings(characterData(A), a));
		assertPanelShowsA();
		verify(notifier, never()).notify(anyString());
	}

	@Test
	public void generalResetWhileLoggedOutKeepsCharacterData()
	{
		setUpCharacters();
		logout();
		Map<String, String> a = characterData(A);
		generalReset(false);
		assertEquals(a, characterData(A));
		assertPanelShowsA();

		login(A);
		advance(Duration.ofSeconds(1));
		assertEquals("MANUAL", savedFor(A, MODE));
		assertTrue(showsManualCountdown());
	}

	@Test
	public void generalResetDuringACharacterSwitchChangesNeitherCharacter()
	{
		setUpCharacters();
		Map<String, String> a = characterData(A);
		Map<String, String> b = characterData(B);
		deferClientThread = true;
		generalReset(false);
		logout();
		login(B); // the reset's queued edits run only after B is active
		runClientThread();
		deferClientThread = false;
		assertEquals(a, characterData(A));
		// B's own login may legitimately update its tracking data; its settings must not take A's reset.
		assertEquals("SMART", savedFor(B, MODE));
		for (String key : new String[]{DATE, TIME, ZONE})
		{
			assertNull(key, savedFor(B, key));
		}
		assertEquals("panel shows B", "SMART", panel(MODE));
	}

	// --- Reset learned observations ---

	@Test
	public void resetLearnedObservationsAsksForConfirmation() throws NoSuchMethodException
	{
		String warning = MembershipCountdownConfig.class.getMethod("resetSmartTracking")
			.getAnnotation(net.runelite.client.config.ConfigItem.class).warning();
		assertTrue(warning.contains("logged-in character") && warning.contains("cannot be undone"));
	}

	@Test
	public void cancelledConfirmationChangesNothing()
	{
		setUpCharacters();
		Map<String, String> a = characterData(A);
		// "No" in RuneLite's dialog: the panel only redraws; no value is written and no event is posted.
		advance(Duration.ofSeconds(5));
		assertEquals(a, characterData(A));
		assertNull(panel(RESET));
	}

	@Test
	public void confirmedResetDeletesOnlyLearnedDataOnce()
	{
		setUpCharacters();
		Map<String, String> before = characterData(A);
		userSelects(RESET, "true");
		advance(Duration.ofSeconds(1));

		SmartTracker after = SmartTracker.parse(savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
		assertEquals(SmartTracker.Confidence.LEARNING, after.confidence());
		assertEquals(0, after.acceptedCount());
		assertEquals(0, after.getActivationEpoch());
		assertNull("checkbox unticked itself", panel(RESET));
		verify(client, times(1)).addChatMessage(any(), anyString(), contains("observations reset"), any());
		for (String key : new String[]{MODE, DATE, TIME, ZONE, AccountMembershipStore.LAST_KNOWN_DAYS_KEY,
			AccountMembershipStore.WARNING_STATE_KEY, AccountMembershipStore.AUTO_WARNING_STATE_KEY,
			AccountMembershipStore.AUTO_PERIOD_KEY})
		{
			assertEquals(key + " kept", before.get(A + "." + G + "." + key), savedFor(A, key));
		}
		assertEquals("B untouched", "SMART", savedFor(B, MODE));
	}

	@Test
	public void resetDeletesAPendingBondActivationOfTheActiveCharacterOnly()
	{
		setUpCharacters();
		logout();
		saveFor(A, AccountMembershipStore.PENDING_ACTIVATION_KEY, (T0 - 50) + ",14");
		login(A);
		userSelects(RESET, "true");
		assertNull(savedFor(A, AccountMembershipStore.PENDING_ACTIVATION_KEY));
		assertEquals("B's pending activation kept", (T0 - 100) + ",14", savedFor(B, AccountMembershipStore.PENDING_ACTIVATION_KEY));
	}

	@Test
	public void resetWhileLoggedOutDeletesNothing()
	{
		setUpCharacters();
		logout();
		Map<String, String> a = characterData(A);
		userSelects(RESET, "true");
		assertEquals(a, characterData(A));
		assertNull(panel(RESET));
	}

	@Test
	public void resetMeantForOneCharacterNeverResetsAnother()
	{
		setUpCharacters();
		saveFor(B, AccountMembershipStore.SMART_TRACKING_KEY, LEARNED);
		config.remove(B + "." + G + "." + AccountMembershipStore.PENDING_ACTIVATION_KEY); // login would apply it
		config.remove(B + "." + G + "." + AccountMembershipStore.EXPIRED_AT_KEY);
		Map<String, String> a = characterData(A);
		Map<String, String> b = characterData(B);
		deferClientThread = true;
		userSelects(RESET, "true"); // ticked for A...
		logout();
		login(B); // ...but B is active before the client thread gets to it
		runClientThread();
		deferClientThread = false;
		assertEquals("A untouched", a.get(A + "." + G + "." + AccountMembershipStore.SMART_TRACKING_KEY),
			savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
		assertEquals("B untouched", b.get(B + "." + G + "." + AccountMembershipStore.SMART_TRACKING_KEY),
			savedFor(B, AccountMembershipStore.SMART_TRACKING_KEY));
		assertNull(panel(RESET));
	}

	@Test
	public void generalResetNeverResetsLearnedObservations()
	{
		setUpCharacters();
		config.put(G + "." + RESET, "true"); // even a stuck tick is reset to false, never to true
		generalReset(false);
		assertEquals(LEARNED, savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
		assertNotEquals("true", panel(RESET));
	}

	// --- Follow-up: edits wait one Swing turn, and every queued action is bound to its character and store ---

	private static final String SIM = MembershipCountdownPlugin.TEST_MODE_GROUP;

	private String simulated(String profile, String key)
	{
		return config.get(profile + "." + SIM + "." + key);
	}

	private void enterTestMode()
	{
		assertTrue(plugin.enterTestMode(new AdjustableClock(Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC), 0), () -> 14));
	}

	private void verifyNoChat(String containing)
	{
		verify(client, never()).addChatMessage(any(), anyString(), contains(containing), any());
	}

	@Test
	public void generalResetWithThreeDaysLeftLeavesNoTraceEvenIfTheClientThreadRunsMidway()
	{
		setUpCharacters(3, "2030-03-04");
		Map<String, String> a = characterData(A);
		clearInvocations(client, notifier);
		generalReset(true);
		runClientThread();
		advance(Duration.ofSeconds(1));
		assertEquals("no warning record, nothing changed", a, characterData(A));
		verify(notifier, never()).notify(anyString());
		verifyNoChat("Tracking mode for this character");
		verifyNoChat("were kept"); // the fallback undo was not even needed
		assertEquals("MANUAL", panel(MODE));
		assertEquals("2030-03-04", panel(DATE));
		assertEquals("Europe/Helsinki", panel(ZONE));
	}

	@Test
	public void generalResetWhileLoggedOutLeavesNoLoginScreenNotice()
	{
		setUpCharacters();
		logout();
		generalReset(true);
		runClientThread();
		login(A);
		advance(Duration.ofSeconds(1));
		verifyNoChat("was not saved");
		assertEquals("MANUAL", savedFor(A, MODE));
	}

	@Test
	public void generalResetInTestModeShowsNoNotSavedMessage()
	{
		setUpCharacters();
		enterTestMode();
		Map<String, String> a = characterData(A);
		clearInvocations(client);
		generalReset(true);
		runClientThread();
		verifyNoChat("not saved");
		assertEquals(a, characterData(A));
	}

	@Test
	public void resetInTestModeTouchesOnlySimulatedDataAndSaysSo()
	{
		setUpCharacters();
		config.put(A + "." + SIM + "." + AccountMembershipStore.SMART_TRACKING_KEY, LEARNED);
		enterTestMode();
		userSelects(RESET, "true");
		assertEquals("real data untouched", LEARNED, savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
		assertNotEquals("simulated data reset", LEARNED, simulated(A, AccountMembershipStore.SMART_TRACKING_KEY));
		verify(client).addChatMessage(any(), anyString(), contains("simulated Smart Tracking observations"), any());
		assertNull(panel(RESET));
	}

	@Test
	public void resetQueuedInTestModeNeverReachesRealDataAfterTestModeEnds()
	{
		setUpCharacters();
		Map<String, String> a = characterData(A);
		enterTestMode();
		deferClientThread = true;
		userSelects(RESET, "true");
		plugin.exitTestMode(); // TEST MODE ends before the queued reset runs
		runClientThread();
		deferClientThread = false;
		assertEquals(a, characterData(A));
		assertNull(panel(RESET));
	}

	@Test
	public void resetQueuedInOneTestModeSessionIsCancelledInTheNext()
	{
		setUpCharacters();
		Map<String, String> a = characterData(A);
		config.put(A + "." + SIM + "." + AccountMembershipStore.SMART_TRACKING_KEY, LEARNED);
		enterTestMode();
		deferClientThread = true;
		userSelects(RESET, "true");
		plugin.exitTestMode();
		enterTestMode(); // a new session (as a scenario start or an accelerated run does)
		runClientThread();
		deferClientThread = false;
		assertEquals(a, characterData(A));
		assertEquals("next session's data untouched", LEARNED, simulated(A, AccountMembershipStore.SMART_TRACKING_KEY));
	}

	@Test
	public void resetQueuedForRealDataIsCancelledWhenTestModeBegins()
	{
		setUpCharacters();
		config.put(A + "." + SIM + "." + AccountMembershipStore.SMART_TRACKING_KEY, LEARNED);
		deferClientThread = true;
		userSelects(RESET, "true");
		enterTestMode();
		runClientThread();
		deferClientThread = false;
		assertEquals(LEARNED, savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
		assertEquals(LEARNED, simulated(A, AccountMembershipStore.SMART_TRACKING_KEY));
	}

	@Test
	public void simulatedEditNeverBecomesARealEditAfterTestModeEnds()
	{
		setUpCharacters();
		enterTestMode();
		deferClientThread = true;
		userSelects(MODE, "AUTOMATIC");
		plugin.exitTestMode();
		runClientThread();
		deferClientThread = false;
		assertEquals("MANUAL", savedFor(A, MODE));
		assertNull(simulated(A, MODE));
	}

	@Test
	public void realEditQueuedBeforeTestModeBeginsIsSavedAsReal()
	{
		setUpCharacters();
		deferClientThread = true;
		userSelects(ZONE, "UTC");
		enterTestMode();
		runClientThread();
		deferClientThread = false;
		assertEquals("UTC", savedFor(A, ZONE));
		assertNull("simulated data untouched", simulated(A, ZONE));
		verifyNoChat("not saved");
	}

	@Test
	public void editForOneCharacterNeverReachesAnother()
	{
		setUpCharacters();
		deferClientThread = true;
		userSelects(ZONE, "UTC"); // made for A
		logout();
		login(B);
		clearInvocations(client);
		runClientThread();
		deferClientThread = false;
		assertEquals("saved for A", "UTC", savedFor(A, ZONE));
		assertNull("B untouched", savedFor(B, ZONE));
		assertEquals("panel shows B", "SMART", panel(MODE));
		verifyNoChat("Manual expiration");
		verifyNoChat("Tracking mode");
	}

	@Test
	public void multipleQueuedEditsAcrossCharacterSwitchesKeepTheirCharacterAndOrder()
	{
		setUpCharacters();
		deferClientThread = true;
		userSelects(ZONE, "UTC");
		userSelects(ZONE, "Europe/London"); // A's later edit wins
		logout();
		login(B);
		runClientThread();
		userSelects(DATE, "2031-06-01"); // made for B
		userSelects(MODE, "MANUAL");
		logout();
		login(A);
		runClientThread();
		deferClientThread = false;
		assertEquals("Europe/London", savedFor(A, ZONE));
		assertEquals("2030-03-15", savedFor(A, DATE));
		assertEquals("MANUAL", savedFor(A, MODE));
		assertEquals("2031-06-01", savedFor(B, DATE));
		assertEquals("MANUAL", savedFor(B, MODE));
		assertNull(savedFor(B, ZONE));
	}

	@Test
	public void editQueuedBeforeLogoutIsSavedWithoutALoginScreenNotice()
	{
		setUpCharacters();
		deferClientThread = true;
		userSelects(ZONE, "UTC");
		logout();
		runClientThread();
		deferClientThread = false;
		login(A);
		advance(Duration.ofSeconds(1));
		assertEquals("UTC", savedFor(A, ZONE));
		verifyNoChat("was not saved");
	}

	@Test
	public void loginScreenEditIsStillRejectedEvenIfACharacterLogsInFirst()
	{
		setUpCharacters();
		logout();
		deferClientThread = true;
		userSelects(MODE, "SMART"); // made at the login screen
		login(A);
		runClientThread();
		deferClientThread = false;
		advance(Duration.ofSeconds(1));
		assertEquals("MANUAL", savedFor(A, MODE));
		assertEquals("panel shows A's real mode", "MANUAL", panel(MODE));
		verify(client).addChatMessage(any(), anyString(), contains("was not saved"), any());
	}

	@Test
	public void repeatedResetsWithMidwayClientThreadLeaveNoTrace()
	{
		setUpCharacters(3, "2030-03-04");
		Map<String, String> a = characterData(A);
		clearInvocations(client, notifier);
		for (int i = 0; i < 3; i++)
		{
			generalReset(true);
			runClientThread();
		}
		advance(Duration.ofSeconds(1));
		assertEquals(a, characterData(A));
		verify(notifier, never()).notify(anyString());
		verifyNoChat("Tracking mode");
		userSelects(MODE, "SMART"); // a legitimate edit right after still works
		assertEquals("SMART", savedFor(A, MODE));
	}

	@Test
	public void fallbackUndoRestoresDataIfEditsRanBeforeResetConfiguration()
	{
		setUpCharacters();
		Map<String, String> a = characterData(A);
		clearInvocations(client);
		generalReset(true, true); // edits started before resetConfiguration(): only the undo can help
		runClientThread();
		advance(Duration.ofSeconds(1));
		assertEquals(a, withoutAutoWarnings(characterData(A), a));
		assertPanelShowsA();
		assertTrue(showsManualCountdown());
		verify(client).addChatMessage(any(), anyString(), contains("were kept"), any());
		verify(notifier, never()).notify(anyString());
	}

	@Test
	public void fallbackWhileLoggedOutLeavesNoLoginScreenNotice()
	{
		setUpCharacters();
		logout();
		generalReset(true, true);
		runClientThread();
		login(A);
		advance(Duration.ofSeconds(1));
		verifyNoChat("was not saved");
		assertEquals("MANUAL", savedFor(A, MODE));
		assertPanelShowsA();
	}
}
