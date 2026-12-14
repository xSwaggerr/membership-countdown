package com.membershipcountdown;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;

/** 1.3.0 Batch 5: Manual input formats, field-specific feedback and the local time-zone suggestion. Synthetic data. */
public class ManualInputTest extends PluginTestHarness
{
	private static final long T0 = 1898589600L; // 2030-03-01T10:00:00Z
	private static final String BR = "</br>";
	private static final String HINT = "Membership Countdown: Your local time zone is Europe/Helsinki. "
		+ "You can enter it in Manual Settings.";
	private static final String ZONE = MembershipCountdownConfig.TIME_ZONE_KEY;
	private static final String MARKER = AccountMembershipStore.ZONE_HINT_SHOWN_KEY;

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC);
	}

	private List<String> chat()
	{
		ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
		verify(client, org.mockito.Mockito.atLeast(0)).addChatMessage(any(), anyString(), text.capture(), any());
		return text.getAllValues();
	}

	private long count(String line)
	{
		return chat().stream().filter(line::equals).count();
	}

	private void loggedInHelsinki(String profile)
	{
		plugin.localZone = () -> ZoneId.of("Europe/Helsinki");
		login(profile);
		advance(Duration.ofSeconds(121));
	}

	// --- local time-zone suggestion ---

	@Test
	public void suggestedOnceWhenNoTimeZoneWasEverSavedAndNothingIsChanged()
	{
		loggedInHelsinki(A);
		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		assertEquals(1, count(HINT));
		assertNull("the time zone is not written", savedFor(A, ZONE));
		assertEquals("UTC", panel(ZONE));
		assertEquals("1", savedFor(A, MARKER));

		userSelects(MembershipCountdownConfig.EXPIRY_DATE_KEY, "2030-03-15");
		userSelects(MembershipCountdownConfig.EXPIRY_TIME_KEY, "18:54");
		advance(Duration.ofMinutes(5));
		hop();
		connectionLostAndBack(5, 14);
		logout();
		login(A);
		restartPlugin();
		advance(Duration.ofSeconds(1));
		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		assertEquals("never repeated", 1, count(HINT));
		assertNull(savedFor(A, ZONE));
	}

	@Test
	public void noSuggestionWhenAZoneIsSaved()
	{
		for (String saved : new String[]{"UTC", "Europe/London", "+02:00"})
		{
			saveFor(A, ZONE, saved);
			loggedInHelsinki(A);
			userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
			userSelects(MembershipCountdownConfig.EXPIRY_DATE_KEY, "2030-03-15");
			assertEquals(saved, saved, savedFor(A, ZONE));
			userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
			logout();
		}
		assertEquals(0, count(HINT));
	}

	@Test
	public void noSuggestionOutsideManualOrWhenLocalTimeIsUtc()
	{
		loggedInHelsinki(A);
		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		userSelects(MembershipCountdownConfig.EXPIRY_DATE_KEY, "2030-03-15");
		assertEquals(0, count(HINT));
		plugin.localZone = () -> ZoneId.of("UTC");
		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		assertTrue(chat().stream().noneMatch(line -> line.contains("local time zone")));
		assertNull(savedFor(A, MARKER));
	}

	@Test
	public void eachCharacterIsToldOnceAndResetKeepsTheRecord()
	{
		loggedInHelsinki(A);
		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		generalReset(true, true);
		generalReset(false);
		assertEquals("1", savedFor(A, MARKER));
		logout();
		loggedInHelsinki(B);
		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		assertEquals(2, count(HINT));
		logout();
		loggedInHelsinki(A);
		userSelects(MembershipCountdownConfig.EXPIRY_DATE_KEY, "2030-03-16");
		assertEquals(2, count(HINT));
	}

	@Test
	public void testModeNeverSuggestsOrRecords()
	{
		loggedInHelsinki(A);
		Map<String, String> before = characterData(A);
		assertTrue(plugin.enterTestMode(new AdjustableClock(Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC), 0), () -> 14));
		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		assertEquals(0, count(HINT));
		for (String key : config.keySet())
		{
			assertTrue(key, !key.endsWith(MARKER));
		}
		plugin.exitTestMode();
		assertEquals(before, characterData(A));
	}

	// --- validation feedback and tooltip ---

	@Test
	public void eachFieldProblemIsExplainedOnceAndRecovers()
	{
		saveFor(A, ZONE, "UTC");
		loggedInHelsinki(A);
		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		assertTrue(plugin.currentTooltip(), plugin.currentTooltip().contains("Status: Missing expiration" + BR + BR
			+ "No expiration entered." + BR + "Enter a date and time in Manual Settings."));

		userSelects(MembershipCountdownConfig.EXPIRY_TIME_KEY, "18:54");
		assertEquals(1, count("Membership Countdown: Expiration date is missing. Use YYYY-MM-DD."));
		assertTrue(plugin.currentTooltip(), plugin.currentTooltip().contains("Status: Missing expiration" + BR + BR
			+ "Expiration date is missing." + BR + "Enter a date in YYYY-MM-DD format."));

		userSelects(MembershipCountdownConfig.EXPIRY_DATE_KEY, "2030-02-30");
		String dateError = "Membership Countdown: Invalid expiration date \"2030-02-30\". Use YYYY-MM-DD.";
		assertEquals(1, count(dateError));
		assertTrue(plugin.currentTooltip(), plugin.currentTooltip().contains("Status: Invalid expiration" + BR + BR
			+ "Invalid expiration date." + BR + "Use YYYY-MM-DD, for example 2027-02-17."));
		advance(Duration.ofMinutes(10));
		hop();
		connectionLostAndBack(5, 14);
		restartPlugin();
		plugin.localZone = () -> ZoneId.of("Europe/Helsinki"); // a restart creates a new plugin
		advance(Duration.ofSeconds(1));
		userSelects(MembershipCountdownConfig.EXPIRY_DATE_KEY, "2030-02-30"); // unchanged: no new message
		assertEquals("never repeated by refreshes, hops, reconnects or restarts", 1, count(dateError));

		userSelects(MembershipCountdownConfig.EXPIRY_DATE_KEY, "2030-03-15");
		userSelects(MembershipCountdownConfig.EXPIRY_TIME_KEY, "24:00");
		assertEquals(1, count("Membership Countdown: Invalid expiration time \"24:00\". Use 24-hour HH:mm or HH:mm:ss."));
		assertTrue(plugin.currentTooltip().contains("Invalid expiration time." + BR + "Use HH:mm or HH:mm:ss."));

		userSelects(MembershipCountdownConfig.EXPIRY_TIME_KEY, "18:54");
		assertTrue(chat().contains("Membership Countdown: Manual expiration saved for this character."));
		assertEquals("stored as entered, never rewritten", "18:54", savedFor(A, MembershipCountdownConfig.EXPIRY_TIME_KEY));
		assertEquals(Long.toString(Instant.parse("2030-03-15T18:54:00Z").getEpochSecond()),
			savedFor(A, AccountMembershipStore.EXPIRY_TIMESTAMP_KEY));
		assertTrue(plugin.currentTooltip(), plugin.currentTooltip().contains("Status: Configured" + BR + BR + "Expiration:"
			+ BR + "15 Mar 2030, 18:54:00" + BR + "Time zone: UTC" + BR + "Your time: 15 Mar 2030, 20:54:00 (UTC+02:00)"));

		userSelects(ZONE, "Mars/Base");
		assertTrue(plugin.currentTooltip().contains("Status: Invalid expiration" + BR + BR + "Invalid time zone."));
		assertEquals("an invalid entry is kept for the user to fix", "Mars/Base", savedFor(A, ZONE));
	}

	@Test
	public void existingManualSettingsKeepTheirTimestamps()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		saveFor(A, MembershipCountdownConfig.EXPIRY_DATE_KEY, "2030-03-15");
		saveFor(A, MembershipCountdownConfig.EXPIRY_TIME_KEY, "18:30:05");
		saveFor(A, ZONE, "Europe/Helsinki");
		saveFor(A, AccountMembershipStore.EXPIRY_TIMESTAMP_KEY, Long.toString(Instant.parse("2030-03-15T16:30:05Z").getEpochSecond()));
		Map<String, String> before = manualData();
		loggedInHelsinki(A);
		restartPlugin();
		advance(Duration.ofSeconds(1));
		assertEquals("nothing rewritten or migrated", before, manualData());
		assertTrue(plugin.currentTooltip().contains("Status: Configured"));
		assertEquals(0, count(HINT));
		List<String> errors = chat().stream().filter(l -> l.contains("Invalid") || l.contains("missing")).collect(Collectors.toList());
		assertTrue(errors.toString(), errors.isEmpty());
	}

	/** The character's Manual inputs, its computed timestamp and the zone-hint record. */
	private Map<String, String> manualData()
	{
		return characterData(A).entrySet().stream()
			.filter(e -> e.getKey().matches(".*\\.(trackingMode|expiryDate|expiryTime|timeZone|expiryTimestamp|"
				+ MARKER + ")"))
			.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
	}

	@Test
	public void gameDayMismatchIsNotAnInputError()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		saveFor(A, MembershipCountdownConfig.EXPIRY_DATE_KEY, "2030-07-01"); // ~122 days; the game reports 14
		saveFor(A, MembershipCountdownConfig.EXPIRY_TIME_KEY, "12:00");
		saveFor(A, ZONE, "UTC");
		loggedInHelsinki(A);
		String tooltip = plugin.currentTooltip();
		assertTrue(tooltip, tooltip.contains("Status: Expiration may be outdated" + BR + "The game's days conflict with your entry."));
		assertTrue(tooltip, !tooltip.contains("Invalid"));
	}
}
