package com.membershipcountdown;

import com.membershipcountdown.SmartTracker.Confidence;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import net.runelite.api.GameState;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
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
 * V1.2.3 pre-release fixes, with realistic event sequences: world hops and reconnects (stale value,
 * cleared 0, delayed value, refresh ticks throughout), genuine expiry and renewal, prolonged zeros,
 * RuneLite profile switches and other characters' config events, Estimated day mismatches, unreadable
 * saved data and Manual validation against a confirmed 0. Synthetic data only.
 */
public class StateTransitionRegressionTest extends PluginTestHarness
{
	private static final long T0 = 1898589600L; // 2030-03-01T10:00:00Z
	private static final long DAY_S = 86400L;
	private static final Duration SETTLED = Duration.ofSeconds(121);

	private static final String ACTIVATION = "2|0|" + (T0 - 3600) + ",14|";
	private static final String ROLLOVER = "1|0|15,14," + (T0 - 3600) + ",1,SESSION,1";
	private static final String ESTIMATED = "1|0|16,15," + (T0 - 3600 - DAY_S) + ",1,SESSION,1;15,14," + (T0 - 3600) + ",1,SESSION,1";
	private static final String INSUFFICIENT = "1|1|15,14," + (T0 - 3600) + ",1,SESSION,1";
	private static final String LEARNING = "1|0|";

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC);
	}

	private SmartTracker savedSmart(String profile)
	{
		return SmartTracker.parse(savedFor(profile, AccountMembershipStore.SMART_TRACKING_KEY));
	}

	private void smartCharacter(String profile, String smart)
	{
		saveFor(profile, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		saveFor(profile, AccountMembershipStore.SMART_TRACKING_KEY, smart);
		saveFor(profile, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
	}

	/** Manual expiration 14 days after T0 (UTC), matching the game's 14 days. */
	private void manualCharacter(String profile)
	{
		saveFor(profile, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		saveFor(profile, MembershipCountdownConfig.EXPIRY_DATE_KEY, "2030-03-15");
		saveFor(profile, MembershipCountdownConfig.EXPIRY_TIME_KEY, "10:00:00");
		saveFor(profile, MembershipCountdownConfig.TIME_ZONE_KEY, "UTC");
		saveFor(profile, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
	}

	/** Everything a false expiry or renewal would change, for before/after comparison. */
	private Map<String, String> tracked(String profile)
	{
		Map<String, String> m = new HashMap<>();
		for (String key : new String[]{AccountMembershipStore.SMART_TRACKING_KEY, AccountMembershipStore.EXPIRED_AT_KEY,
			AccountMembershipStore.INACTIVE_AT_KEY, AccountMembershipStore.AUTO_PERIOD_KEY,
			AccountMembershipStore.AUTO_WARNING_STATE_KEY, AccountMembershipStore.PENDING_ACTIVATION_KEY,
			MembershipCountdownConfig.TRACKING_MODE_KEY, MembershipCountdownConfig.EXPIRY_DATE_KEY,
			MembershipCountdownConfig.EXPIRY_TIME_KEY, MembershipCountdownConfig.TIME_ZONE_KEY})
		{
			m.put(key, savedFor(profile, key));
		}
		return m;
	}

	private void assertNoFalseEnd(String profile, Map<String, String> before)
	{
		assertEquals("tracking data and settings unchanged", before, tracked(profile));
		assertNull("no expiry marker", savedFor(profile, AccountMembershipStore.EXPIRED_AT_KEY));
		verify(notifier, never()).notify(anyString());
	}

	/** Logged in and settled on the character, then a realistic world hop back to the same 14 days. */
	private void hopKeepsEverything(String profile)
	{
		gameDays = 14;
		login(profile);
		advance(SETTLED);
		Map<String, String> before = tracked(profile);
		realisticHop(3, 2, 1, 14);
		advance(SETTLED);
		assertNoFalseEnd(profile, before);
	}

	// ---- F1: world hops, reconnects, logins ----

	@Test
	public void hopKeepsActivationProvisional()
	{
		smartCharacter(A, ACTIVATION);
		hopKeepsEverything(A);
		assertEquals(T0 - 3600, savedSmart(A).getActivationEpoch());
		assertTrue(widgetText, widgetText.startsWith("Membership: ~"));
	}

	@Test
	public void hopKeepsRolloverProvisional()
	{
		smartCharacter(A, ROLLOVER);
		hopKeepsEverything(A);
		assertEquals(Confidence.PROVISIONAL, savedSmart(A).confidence());
	}

	@Test
	public void hopKeepsEstimated()
	{
		smartCharacter(A, ESTIMATED);
		hopKeepsEverything(A);
		assertEquals(Confidence.ESTIMATED, savedSmart(A).confidence());
	}

	@Test
	public void hopKeepsLearning()
	{
		smartCharacter(A, LEARNING);
		hopKeepsEverything(A);
	}

	@Test
	public void hopKeepsManual()
	{
		manualCharacter(A);
		hopKeepsEverything(A);
		assertEquals(TrackingStatus.MANUAL_CONFIGURED, plugin.currentStatus());
	}

	@Test
	public void hopKeepsAutomatic()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
		hopKeepsEverything(A);
	}

	@Test
	public void slowHopWithManyRefreshesAndALateValue()
	{
		smartCharacter(A, ESTIMATED);
		gameDays = 14;
		login(A);
		advance(SETTLED);
		Map<String, String> before = tracked(A);
		realisticHop(15, 10, 60, 14); // value restored a minute after LOGGED_IN
		advance(SETTLED);
		assertNoFalseEnd(A, before);
	}

	@Test
	public void severalHopsInARow()
	{
		smartCharacter(A, ROLLOVER);
		gameDays = 14;
		login(A);
		advance(SETTLED);
		Map<String, String> before = tracked(A);
		for (int i = 0; i < 5; i++)
		{
			realisticHop(2, 1, 0, 14);
			refreshTicks(5);
		}
		advance(SETTLED);
		assertNoFalseEnd(A, before);
	}

	@Test
	public void connectionLostAndBackKeepsEverything()
	{
		smartCharacter(A, ACTIVATION);
		gameDays = 14;
		login(A);
		advance(SETTLED);
		Map<String, String> before = tracked(A);
		connectionLostAndBack(20, 14);
		advance(SETTLED);
		assertNoFalseEnd(A, before);
	}

	@Test
	public void logoutAndLoginWithATemporaryZero()
	{
		smartCharacter(A, ESTIMATED);
		gameDays = 14;
		login(A);
		advance(SETTLED);
		Map<String, String> before = tracked(A);
		logout();
		gameDays = 0;
		login(A);
		refreshTicks(5); // the 0 every login starts with
		serverSetsDays(14);
		advance(SETTLED);
		assertNoFalseEnd(A, before);
	}

	@Test
	public void zeroRightAfterLoginIsNotAnExpiry()
	{
		smartCharacter(A, ROLLOVER);
		gameDays = 14;
		login(A);
		refreshTicks(10);
		serverSetsDays(0); // e.g. a stale value replaced by a cleared one: not settled yet
		refreshTicks(5);
		serverSetsDays(14);
		assertNull(savedFor(A, AccountMembershipStore.EXPIRED_AT_KEY));
		verify(notifier, never()).notify(anyString());
	}

	@Test
	public void genuineExpiryInASettledSessionThenRenewal()
	{
		// One day left; the counter drops to 0 at the predicted end while the player is logged in.
		smartCharacter(A, "1|0|3,2," + (T0 - 3600 - DAY_S) + ",1,SESSION,1;2,1," + (T0 - 3600) + ",1,SESSION,1");
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "1");
		gameDays = 1;
		login(A);
		advance(Duration.ofSeconds(DAY_S - 3600 - 30));
		advance(Duration.ofSeconds(40));
		serverSetsDays(0);
		assertNotNull("confirmed expiry", savedFor(A, AccountMembershipStore.EXPIRED_AT_KEY));
		assertEquals("Membership: <col=ff0000>Expired</col>", widgetText);
		assertEquals("kept until renewal", Confidence.ESTIMATED, savedSmart(A).confidence());

		logout();
		advance(Duration.ofHours(5));
		gameDays = 14; // renewed while away
		login(A);
		assertNull("renewal clears the marker", savedFor(A, AccountMembershipStore.EXPIRED_AT_KEY));
		assertEquals("old period's data cleared", 0, savedSmart(A).acceptedCount());
		verify(notifier, times(1)).notify("Membership renewed: the game reports 14 days.");
	}

	@Test
	public void staleExpiryMarkerContradictedByTheEstimateIsWithdrawn()
	{
		// An expiry marker written by the V1.2.2 world-hop defect, with an estimate that still fits.
		smartCharacter(A, ESTIMATED);
		saveFor(A, AccountMembershipStore.EXPIRED_AT_KEY, Long.toString(T0 - 600));
		gameDays = 14;
		login(A);
		assertNull(savedFor(A, AccountMembershipStore.EXPIRED_AT_KEY));
		assertEquals(ESTIMATED, savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
		verify(notifier, never()).notify(anyString());
	}

	// ---- F5: zero values lasting around the 120 s settle time ----

	private void zeroForSeconds(String smart, int seconds)
	{
		smartCharacter(A, smart);
		gameDays = 0;
		login(A);
		refreshTicks(seconds);
		serverSetsDays(14);
		advance(SETTLED);
	}

	@Test
	public void zeroShorterThanTheSettleTimeChangesNothing()
	{
		for (String smart : new String[]{ESTIMATED, ROLLOVER, INSUFFICIENT})
		{
			config.clear();
			zeroForSeconds(smart, 119);
			assertEquals(smart, savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
			logout();
		}
		verify(notifier, never()).notify(anyString());
	}

	@Test
	public void zeroAtOrBeyondTheSettleTimeKeepsDataThatFitsTheDays()
	{
		for (String smart : new String[]{ESTIMATED, ROLLOVER, ACTIVATION, INSUFFICIENT})
		{
			for (int seconds : new int[]{120, 121, 600})
			{
				config.clear();
				zeroForSeconds(smart, seconds);
				assertEquals(smart + " after " + seconds + " s", smart, savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
				assertNull(savedFor(A, AccountMembershipStore.INACTIVE_AT_KEY));
				logout();
			}
		}
		verify(notifier, never()).notify(anyString());
	}

	@Test
	public void zeroBeyondTheSettleTimeWithLearningStartsANewPeriod()
	{
		// Documented limitation: Learning data has no timeline to tell missing data from a new membership.
		zeroForSeconds(LEARNING, 121);
		assertEquals(Confidence.PROVISIONAL, savedSmart(A).confidence()); // days appeared live: activation
		verify(notifier, times(1)).notify("Membership renewed: the game reports 14 days.");
	}

	// ---- F6: Estimated day mismatch ----

	@Test
	public void estimatedThatNoLongerFitsTheDaysIsDroppedWithAReason()
	{
		smartCharacter(A, ESTIMATED);
		gameDays = 10; // the estimate says 14
		login(A);
		SmartTracker smart = savedSmart(A);
		assertEquals(Confidence.INSUFFICIENT_DATA, smart.confidence());
		assertEquals(SmartTracker.Invalidation.DAY_MISMATCH, smart.getInvalidation());
		assertEquals("observations kept", 2, smart.acceptedCount());
		assertEquals("Membership: 10 days left", widgetText);
		assertEquals(TrackingStatus.SMART_INSUFFICIENT_DATA, plugin.currentStatus());

		advance(Duration.ofHours(3)); // a later live rollover recovers
		serverSetsDays(9);
		assertEquals(Confidence.PROVISIONAL, savedSmart(A).confidence());
		assertTrue(widgetText, widgetText.startsWith("Membership: ~9d"));
	}

	@Test
	public void estimatedWithADropAMinuteEarlierThanPredictedIsKept()
	{
		smartCharacter(A, ESTIMATED); // predicted drops at 09:00 UTC
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
		clock.advance(Duration.ofSeconds(DAY_S - 3600 - 60)); // 08:59 next day: the game already dropped
		gameDays = 13;
		login(A);
		assertEquals(Confidence.ESTIMATED, savedSmart(A).confidence());
		assertNull(savedSmart(A).getInvalidation());
		advance(Duration.ofSeconds(90));
		assertEquals("Membership: ~12d 23h 59m", widgetText); // 13 game days: the last one runs out at the drop
	}

	@Test
	public void estimatedWithAGameValueOneDayBehindIsKept()
	{
		smartCharacter(A, ESTIMATED);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "15");
		gameDays = 15; // the counter may lag a predicted drop by a day
		login(A);
		assertEquals(Confidence.ESTIMATED, savedSmart(A).confidence());
		assertNull(savedSmart(A).getInvalidation());
	}

	// ---- F2/F3: RuneLite profile switches and other characters' config events ----

	private Map<String, String> emptyPanel()
	{
		return new HashMap<>();
	}

	@Test
	public void profileSwitchWhileLoggedInKeepsTheCharactersSettings()
	{
		manualCharacter(A);
		gameDays = 14;
		login(A);
		Map<String, String> before = tracked(A);
		switchRuneLiteProfile(emptyPanel()); // the other profile never configured this plugin
		assertEquals(before, tracked(A));
		assertEquals("panel shows the character's values again", "MANUAL", config.get(G + "." + MembershipCountdownConfig.TRACKING_MODE_KEY));
		verify(client, never()).addChatMessage(any(), anyString(), contains("Tracking mode for this character"), any());
	}

	@Test
	public void automaticProfileSwitchDuringLoginGivesNoFalseWarning()
	{
		smartCharacter(A, ROLLOVER);
		gameDays = 14;
		login(A); // an earlier session, so only the profile switch could change anything below
		logout();
		Map<String, String> before = tracked(A);
		gameState = GameState.LOGGING_IN;
		rsProfile = A;
		Map<String, String> other = new HashMap<>();
		other.put(MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		switchRuneLiteProfile(other);
		gameDays = 14;
		login(A);
		assertEquals(before, tracked(A));
		assertEquals("SMART", config.get(G + "." + MembershipCountdownConfig.TRACKING_MODE_KEY));
		verify(client, never()).addChatMessage(any(), anyString(), contains("not saved"), any());
	}

	@Test
	public void profileSwitchAtTheLoginScreenGivesNoFalseWarning()
	{
		manualCharacter(A);
		switchRuneLiteProfile(emptyPanel());
		gameDays = 14;
		login(A);
		assertEquals("2030-03-15", savedFor(A, MembershipCountdownConfig.EXPIRY_DATE_KEY));
		verify(client, never()).addChatMessage(any(), anyString(), contains("not saved"), any());
	}

	@Test
	public void genuineLoggedOutEditStillWarns()
	{
		manualCharacter(A);
		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		gameDays = 14;
		login(A);
		assertEquals("MANUAL", savedFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY));
		verify(client, times(1)).addChatMessage(any(), anyString(), contains("not saved"), any());
	}

	@Test
	public void deferredProfileSwitchThenAGenuineEditKeepsTheEdit()
	{
		manualCharacter(A);
		gameDays = 14;
		login(A);
		deferClientThread = true;
		switchRuneLiteProfile(emptyPanel());
		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART"); // the user's own change, queued after
		runClientThread();
		deferClientThread = false;
		assertEquals("the user's edit is saved", "SMART", savedFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY));
		assertEquals("manual date untouched", "2030-03-15", savedFor(A, MembershipCountdownConfig.EXPIRY_DATE_KEY));
	}

	@Test
	public void anotherCharactersConfigEventNeverChangesTheActiveCharacter()
	{
		manualCharacter(A);
		smartCharacter(B, ROLLOVER);
		gameDays = 14;
		login(A);
		Map<String, String> before = tracked(A);
		otherCharacterValueChanges(B, MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		otherCharacterValueChanges(B, MembershipCountdownConfig.EXPIRY_DATE_KEY, "2031-01-01");
		otherCharacterValueChanges(B, MembershipCountdownConfig.RESET_SMART_KEY, "true");
		assertEquals(before, tracked(A));
		assertEquals(ROLLOVER, savedFor(B, AccountMembershipStore.SMART_TRACKING_KEY));
	}

	@Test
	public void legitimateEditWhileLoggedInIsStillSaved()
	{
		manualCharacter(A);
		gameDays = 14;
		login(A);
		userSelects(MembershipCountdownConfig.EXPIRY_DATE_KEY, "2030-03-16");
		assertEquals("2030-03-16", savedFor(A, MembershipCountdownConfig.EXPIRY_DATE_KEY));
	}

	@Test
	public void charactersStayIndependentAcrossAProfileSwitch()
	{
		manualCharacter(A);
		smartCharacter(B, ROLLOVER);
		gameDays = 14;
		login(A);
		switchRuneLiteProfile(emptyPanel());
		logout();
		login(B);
		assertEquals("SMART", savedFor(B, MembershipCountdownConfig.TRACKING_MODE_KEY));
		assertEquals(ROLLOVER, savedFor(B, AccountMembershipStore.SMART_TRACKING_KEY));
		assertNull(savedFor(B, MembershipCountdownConfig.EXPIRY_DATE_KEY));
		assertEquals("MANUAL", savedFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY));
		assertEquals("2030-03-15", savedFor(A, MembershipCountdownConfig.EXPIRY_DATE_KEY));
	}

	// ---- F9: unreadable saved data ----

	@Test
	public void unreadableDataIsKeptAndNeverSavedOver() throws Exception
	{
		String future = "9|0|something,a,newer,version|wrote";
		smartCharacter(A, future);
		gameDays = 14;
		login(A);
		assertEquals(future, savedFor(A, AccountMembershipStore.SMART_TRACKING_UNREADABLE_KEY));
		assertTrue(plugin.currentTooltip(), plugin.currentTooltip().contains("Saved data could not be read; a copy was kept."));
		assertEquals("Membership: 14 days left", widgetText);

		advance(SETTLED);
		serverSetsDays(13); // a live rollover: new data is saved, the copy stays
		assertEquals(Confidence.PROVISIONAL, savedSmart(A).confidence());
		assertEquals(future, savedFor(A, AccountMembershipStore.SMART_TRACKING_UNREADABLE_KEY));

		logout();
		login(A);
		assertTrue("readable again: no warning", !plugin.currentTooltip().contains("could not be read"));
	}

	@Test
	public void anExistingCopyIsNeverReplaced()
	{
		smartCharacter(A, "1|0|truncated,");
		saveFor(A, AccountMembershipStore.SMART_TRACKING_UNREADABLE_KEY, "earlier copy");
		gameDays = 14;
		login(A);
		assertEquals("earlier copy", savedFor(A, AccountMembershipStore.SMART_TRACKING_UNREADABLE_KEY));
	}

	@Test
	public void missingOrValidDataMakesNoCopy()
	{
		for (String smart : new String[]{null, ROLLOVER, ACTIVATION, ESTIMATED, "3|1|0,0|DAY_MISMATCH,1,2,3|" + ROLLOVER.substring(4)})
		{
			config.clear();
			saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
			if (smart != null)
			{
				saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, smart);
			}
			gameDays = 14;
			login(A);
			assertNull(String.valueOf(smart), savedFor(A, AccountMembershipStore.SMART_TRACKING_UNREADABLE_KEY));
			logout();
		}
	}

	// ---- F10: Manual validation against a confirmed 0 ----

	@Test
	public void manualDateAfterAConfirmedEndIsFlaggedOnce()
	{
		manualCharacter(A);
		gameDays = 0;
		login(A);
		refreshTicks(30);
		assertEquals("temporary 0: no warning yet", TrackingStatus.MANUAL_CONFIGURED, plugin.currentStatus());
		advance(SETTLED);
		assertEquals(TrackingStatus.MANUAL_OUTDATED, plugin.currentStatus());
		refreshTicks(5);
		verify(notifier, times(1)).notify(contains("fewer membership days"));
		assertEquals("date untouched", "2030-03-15", savedFor(A, MembershipCountdownConfig.EXPIRY_DATE_KEY));
		assertEquals("mode untouched", "MANUAL", savedFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY));
	}

	@Test
	public void manualValidationOffNeverFlags()
	{
		config.put(G + ".validateMembership", "false");
		manualCharacter(A);
		gameDays = 0;
		login(A);
		advance(SETTLED);
		assertEquals(TrackingStatus.MANUAL_CONFIGURED, plugin.currentStatus());
	}

	/** Validation on/off x outdated notification on/off, on the plugin itself. */
	@Test
	public void manualConfirmedZeroForEachValidationAndNotificationSetting()
	{
		for (boolean validate : new boolean[]{true, false})
		{
			for (boolean notify : new boolean[]{true, false})
			{
				config.clear();
				org.mockito.Mockito.clearInvocations(notifier);
				config.put(G + ".validateMembership", String.valueOf(validate));
				config.put(G + ".notifyOutdated", String.valueOf(notify));
				manualCharacter(A);
				gameDays = 0;
				login(A);
				advance(SETTLED);
				refreshTicks(3);
				String combo = "validate " + validate + ", notify " + notify;
				assertEquals(combo, validate ? TrackingStatus.MANUAL_OUTDATED : TrackingStatus.MANUAL_CONFIGURED,
					plugin.currentStatus());
				verify(notifier, times(validate && notify ? 1 : 0)).notify(contains("fewer membership days"));
				assertEquals(combo, "2030-03-15", savedFor(A, MembershipCountdownConfig.EXPIRY_DATE_KEY));
				logout();
			}
		}
	}

	@Test
	public void manualIsNotFlaggedByAHopZero()
	{
		manualCharacter(A);
		gameDays = 14;
		login(A);
		advance(SETTLED);
		realisticHop(3, 2, 30, 14);
		assertEquals(TrackingStatus.MANUAL_CONFIGURED, plugin.currentStatus());
		verify(notifier, never()).notify(anyString());
	}
}
