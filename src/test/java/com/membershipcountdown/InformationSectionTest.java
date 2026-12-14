package com.membershipcountdown;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.runelite.client.events.ConfigChanged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 1.3.0 Batch 3: installed version, the Information actions (fixed pages, opened only by the user's own tick) and
 * the privacy-safe diagnostic summary. No browser is started: the plugin's LinkBrowser call is captured.
 * Synthetic data only.
 */
public class InformationSectionTest extends PluginTestHarness
{
	private static final long T0 = 1898589600L; // 2030-03-01T10:00:00Z
	private static final long DAY_S = 86400L;
	private static final String GITHUB = MembershipCountdownConfig.OPEN_GITHUB_KEY;
	private static final String REPORT = MembershipCountdownConfig.REPORT_BUG_KEY;
	private static final String ESTIMATED = "1|0|16,15," + (T0 - 3600 - DAY_S) + ",1,SESSION,1;15,14," + (T0 - 3600) + ",1,SESSION,1";

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC);
	}

	private void smartCharacterLoggedIn()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, ESTIMATED);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
		gameDays = 14;
		login(A);
		advance(Duration.ofSeconds(121));
	}

	private List<String> chatLines()
	{
		ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
		verify(client, atLeastOnce()).addChatMessage(any(), anyString(), text.capture(), any());
		return text.getAllValues();
	}

	/** Nothing that could identify a player or reveal exact times may appear in a summary. */
	private static void assertPrivate(String summary)
	{
		assertFalse(summary, summary.contains("rsprofile") || summary.contains(A) || summary.contains(B));
		assertFalse("no epoch values or long numbers: " + summary, summary.matches(".*\\d{5,}.*"));
		assertFalse("no dates: " + summary, summary.matches(".*\\d{4}-\\d{2}-\\d{2}.*"));
		assertFalse("no clock times: " + summary, summary.matches(".*\\d{1,2}:\\d{2}.*"));
		assertFalse("no paths or URLs: " + summary, summary.contains("/") || summary.contains("\\") || summary.contains("http"));
		assertFalse("no raw saved data: " + summary, summary.contains("SESSION") || summary.contains("|0|"));
	}

	/**
	 * What the game's chat box shows for a dispatched game message. Observed in the real client (Batch 3.2): a game
	 * message containing '|' was shown without everything up to its first '|'. The headless client mock only
	 * records the dispatched text, so tests must apply this explicitly.
	 */
	static String visibleInGameChat(String dispatched)
	{
		int bar = dispatched.indexOf('|');
		return bar < 0 ? dispatched : dispatched.substring(bar + 1).trim();
	}

	@Test
	public void theVersionIsVisibleInTheGameChatNotJustDispatched()
	{
		smartCharacterLoggedIn();
		userSelects(REPORT, "true");
		List<String> visible = chatLines().stream().map(InformationSectionTest::visibleInGameChat).collect(Collectors.toList());
		assertTrue(visible.toString(), visible.stream().anyMatch(line -> line.contains("Plugin version: " + MembershipCountdownConfig.VERSION)));
		for (String line : chatLines())
		{
			assertFalse("no '|' in any chat message: " + line, line.contains("|"));
		}
	}

	// --- version ---

	@Test
	public void buildVersionMatchesTheVersionConstant() throws Exception
	{
		String gradle = new String(Files.readAllBytes(Paths.get("build.gradle")), StandardCharsets.UTF_8);
		assertTrue(gradle.contains("version = '" + MembershipCountdownConfig.VERSION + "'"));
		assertEquals("1.3.0", MembershipCountdownConfig.VERSION);
		assertEquals("TEST MODE reports use the same constant", MembershipCountdownConfig.VERSION, TestReport.PLUGIN_VERSION);
	}

	@Test
	public void productionCodeHasOneVersionSourceAndNoGitNetworkOrProcessAccess() throws Exception
	{
		List<Path> sources;
		try (Stream<Path> files = Files.walk(Paths.get("src/main/java")))
		{
			sources = files.filter(f -> f.toString().endsWith(".java")).collect(Collectors.toList());
		}
		int versionLiterals = 0;
		for (Path file : sources)
		{
			String code = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
			versionLiterals += code.split("\"" + MembershipCountdownConfig.VERSION.replace(".", "\\.") + "\"", -1).length - 1;
			for (String forbidden : new String[]{"ProcessBuilder", "Runtime.getRuntime", "HttpURLConnection", "URLConnection",
				"HttpClient", "OkHttp", "java.net.Socket", "Desktop.", "LinkBrowser.open", "getResource", "git "})
			{
				assertFalse(file + " uses " + forbidden, code.contains(forbidden));
			}
		}
		assertEquals("the version literal appears once, in the constant", 1, versionLiterals);
	}

	// --- Information actions ---

	@Test
	public void openGitHubOpensTheFixedPageOnceAndUnticks()
	{
		smartCharacterLoggedIn();
		userSelects(GITHUB, "true");
		assertEquals(Collections.singletonList("https://github.com/xSwaggerr/membership-countdown"), openedLinks);
		assertNull("unticked", config.get(G + "." + GITHUB));
	}

	private static final String HEADER = "Membership Countdown - Diagnostic Summary";

	/** The expected summary lines: header, version, TEST MODE, then {@code middle}, then the footer. */
	private static List<String> summary(boolean testMode, String... middle)
	{
		List<String> lines = new java.util.ArrayList<>();
		lines.add(HEADER);
		lines.add("Plugin version: " + MembershipCountdownConfig.VERSION);
		lines.add(testMode ? "TEST MODE: On (simulated data)" : "TEST MODE: Off");
		lines.addAll(java.util.Arrays.asList(middle));
		lines.add("Nothing was sent automatically.");
		return lines;
	}

	/**
	 * Report a bug as the user does it, then the summary exactly as dispatched to the game's chat (from the last
	 * header on), each line checked to be shown in full by the game's chat box.
	 */
	private List<String> reportBugSummaryInChat()
	{
		org.mockito.Mockito.clearInvocations(client);
		userSelects(REPORT, "true");
		List<String> chat = chatLines();
		List<String> lines = chat.subList(chat.lastIndexOf(HEADER), chat.size());
		for (String line : lines)
		{
			assertEquals("shown in full by the game", line, visibleInGameChat(line));
			assertTrue("short enough for one chat line: " + line, line.length() <= 80);
			assertPrivate(line);
		}
		return lines;
	}

	@Test
	public void reportBugShowsTheSummaryThenOpensIssuesOnce()
	{
		smartCharacterLoggedIn();
		Map<String, String> before = characterData(A);
		String tooltip = plugin.currentTooltip();
		assertEquals(summary(false, "Tracking mode: Smart Tracking", "Tracking status: Estimated", "Live rollovers observed: 2"),
			reportBugSummaryInChat());
		assertEquals(Collections.singletonList("https://github.com/xSwaggerr/membership-countdown/issues"), openedLinks);
		assertNull("unticked", config.get(G + "." + REPORT));
		assertEquals("read-only", before, characterData(A));
		assertEquals("read-only", tooltip, plugin.currentTooltip());
	}

	@Test
	public void bothUrlsAreFixedHttpsPages()
	{
		assertTrue(MembershipCountdownPlugin.GITHUB_URL.startsWith("https://github.com/xSwaggerr/"));
		assertEquals(MembershipCountdownPlugin.GITHUB_URL + "/issues", MembershipCountdownPlugin.ISSUES_URL);
		assertFalse("no query string", MembershipCountdownPlugin.ISSUES_URL.contains("?"));
	}

	@Test
	public void reportBugWhileLoggedOutOpensThePageWithoutChatOrQueuedMessages()
	{
		smartCharacterLoggedIn();
		logout();
		userSelects(REPORT, "true");
		assertEquals(Collections.singletonList(MembershipCountdownPlugin.ISSUES_URL), openedLinks);
		assertNull(config.get(G + "." + REPORT));
		login(A);
		advance(Duration.ofSeconds(1));
		verify(client, never()).addChatMessage(any(), anyString(), contains("Diagnostic"), any());
		verify(client, never()).addChatMessage(any(), anyString(), contains("Plugin version"), any());
	}

	@Test
	public void loggedOutSummarySaysWhatIsUnavailable()
	{
		assertEquals(summary(false, "Tracking mode: unavailable (not logged in)"), plugin.diagnosticSummary());
	}

	@Test
	public void staleTicksNeverOpenAPage()
	{
		config.put(G + "." + GITHUB, "true"); // saved by an earlier session
		config.put(G + "." + REPORT, "true");
		restartPlugin();
		smartCharacterLoggedIn();
		assertTrue(openedLinks.isEmpty());
		assertNull(config.get(G + "." + GITHUB));
		assertNull(config.get(G + "." + REPORT));
	}

	@Test
	public void profileSwitchGeneralResetAndProgrammaticUntickNeverOpenAPage()
	{
		smartCharacterLoggedIn();
		switchRuneLiteProfile(Collections.singletonMap(GITHUB, "true"));
		generalReset(false);
		generalReset(true, true);
		ConfigChanged untick = new ConfigChanged();
		untick.setGroup(G);
		untick.setKey(REPORT);
		untick.setNewValue(null);
		plugin.onConfigChanged(untick);
		ConfigChanged fromAnotherThread = new ConfigChanged();
		fromAnotherThread.setGroup(G);
		fromAnotherThread.setKey(REPORT);
		fromAnotherThread.setNewValue("true");
		plugin.onConfigChanged(fromAnotherThread); // not the Swing thread: not the user's tick
		runSwingQueue();
		assertTrue(openedLinks.isEmpty());
	}

	@Test
	public void oneClickReportedTwiceOpensOnePage()
	{
		smartCharacterLoggedIn();
		ConfigChanged tick = new ConfigChanged();
		tick.setGroup(G);
		tick.setKey(GITHUB);
		tick.setNewValue("true");
		swingEvent = new Object();
		userEditing = true;
		plugin.onConfigChanged(tick);
		plugin.onConfigChanged(tick);
		userEditing = false;
		runSwingQueue();
		assertEquals(1, openedLinks.size());
		userSelects(GITHUB, "true"); // a new click opens it again
		assertEquals(2, openedLinks.size());
	}

	@Test
	public void testModeSummaryIsMarkedSimulatedAndRealDataIsUntouched()
	{
		smartCharacterLoggedIn();
		Map<String, String> before = characterData(A);
		assertTrue(plugin.enterTestMode(new AdjustableClock(Clock.fixed(Instant.ofEpochSecond(T0), ZoneOffset.UTC), 0), () -> 14));
		List<String> lines = reportBugSummaryInChat();
		assertEquals("TEST MODE: On (simulated data)", lines.get(2));
		assertEquals(before, characterData(A));
		assertEquals(Collections.singletonList(MembershipCountdownPlugin.ISSUES_URL), openedLinks);
	}

	@Test
	public void automaticAndManualSummaries()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
		saveFor(A, MembershipCountdownConfig.EXPIRY_DATE_KEY, "2030-03-15"); // 14 days after the test clock
		saveFor(A, MembershipCountdownConfig.EXPIRY_TIME_KEY, "10:00:00");
		saveFor(A, MembershipCountdownConfig.TIME_ZONE_KEY, "UTC");
		login(A);
		advance(Duration.ofSeconds(121));
		assertEquals(summary(false, "Tracking mode: Manual", "Tracking status: Configured"), reportBugSummaryInChat());

		userSelects(MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
		advance(Duration.ofSeconds(1));
		assertEquals(summary(false, "Tracking mode: Automatic", "Tracking status: Game days available"),
			reportBugSummaryInChat());
	}

	/** A Smart Tracking character with this saved data and these game days, logged in and settled. */
	private void smartCharacter(String smartData, int days)
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, smartData);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, Integer.toString(days));
		gameDays = days;
		login(A);
		advance(Duration.ofSeconds(121));
	}

	@Test
	public void smartLearningSummary()
	{
		smartCharacter("1|0|", 14);
		assertEquals(summary(false, "Tracking mode: Smart Tracking", "Tracking status: Learning", "Live rollovers observed: 0"),
			reportBugSummaryInChat());
	}

	@Test
	public void smartProvisionalSummary()
	{
		smartCharacter("1|0|15,14," + (T0 - 3600) + ",1,SESSION,1", 14);
		assertEquals(summary(false, "Tracking mode: Smart Tracking", "Tracking status: Provisional", "Live rollovers observed: 1"),
			reportBugSummaryInChat());
	}

	@Test
	public void smartLikelyExpiredSummary()
	{
		long last = T0 - 120 - DAY_S; // the estimate ended two minutes ago; the game still reports 1 day
		smartCharacter("1|0|3,2," + (last - DAY_S) + ",1,SESSION,1;2,1," + last + ",1,SESSION,1", 1);
		assertEquals(summary(false, "Tracking mode: Smart Tracking",
			"Tracking status: Likely expired (estimate passed, game not updated yet)", "Live rollovers observed: 2"),
			reportBugSummaryInChat());
	}

	@Test
	public void confirmedExpiredSummary()
	{
		saveFor(A, AccountMembershipStore.EXPIRED_AT_KEY, Long.toString(T0 - 3 * DAY_S));
		smartCharacter("1|0|", 0);
		assertEquals(summary(false, "Tracking mode: Smart Tracking", "Tracking status: Membership expired (confirmed by the game)",
			"Live rollovers observed: 0"), reportBugSummaryInChat());
	}
}
