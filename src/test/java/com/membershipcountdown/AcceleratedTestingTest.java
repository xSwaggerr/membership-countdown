package com.membershipcountdown;

import java.io.File;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Before;
import org.junit.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * The accelerated TEST MODE runner on the real plugin, headlessly. The logged-in character has REAL
 * (synthetic) membership data, which every run must leave untouched.
 */
public class AcceleratedTestingTest extends PluginTestHarness
{
	private static final long NOW = 1799590800L; // the "real" time; the runner uses its own virtual clock
	private static final String REAL_SMART = "1|0|15,14,1799500000,1,SESSION,1";
	private static final String SIM = MembershipCountdownPlugin.TEST_MODE_GROUP;

	private AcceleratedRunner runner;
	private Map<String, String> realBefore;
	/** The real character's own display (V1.2.3: one real rollover already gives a countdown). */
	private String realLine;

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC);
	}

	@Before
	public void realMember()
	{
		saveFor(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		saveFor(A, AccountMembershipStore.SMART_TRACKING_KEY, REAL_SMART);
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
		gameDays = 14;
		login(A);
		realLine = widgetText;
		assertTrue(realLine, realLine.startsWith("Membership: ~"));
		realBefore = realData();
		runner = new AcceleratedRunner(plugin, configManager, A);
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

	private void assertNothingLeaked()
	{
		assertEquals("real data untouched", realBefore, realData());
		verify(notifier, never()).notify(anyString());
		verify(client, never()).addChatMessage(any(), anyString(), contains("Notification"), any());
		for (String key : AccountMembershipStore.INTERNAL_KEYS)
		{
			assertNull("simulation cleaned up: " + key, config.get(A + "." + SIM + "." + key));
		}
	}

	@Test
	public void allScenariosPassOnTheRealPlugin()
	{
		long started = System.nanoTime();
		assertTrue(runner.start(AcceleratedScenarios.all(), AcceleratedSpeed.INSTANT));
		runner.runToCompletion();
		TestReport report = runner.getReport();
		System.out.println(report.format());
		System.out.printf("Headless run of all scenarios: %.3f s%n", (System.nanoTime() - started) / 1e9);
		assertTrue(report.format(), report.allPassed());
		assertEquals(40, report.results.size());
		assertTrue("checks really ran: " + report.passed(), report.passed() > 150);
		assertNothingLeaked();

		plugin.exitTestMode();
		assertEquals("real display back", realLine, widgetText);
		assertEquals(REAL_SMART, savedFor(A, AccountMembershipStore.SMART_TRACKING_KEY));
	}

	@Test
	public void lifecycleAloneCoversAllItsSteps()
	{
		assertTrue(runner.start(Collections.singletonList(AcceleratedScenarios.lifecycle()), AcceleratedSpeed.INSTANT));
		runner.runToCompletion();
		TestReport report = runner.getReport();
		assertTrue(report.format(), report.allPassed());
		assertTrue(report.virtualSeconds > 13 * 86400L);
		assertNothingLeaked();
	}

	@Test
	public void speedMovesTheVirtualClockWithoutWaiting()
	{
		assertTrue(runner.start(Collections.singletonList(AcceleratedScenarios.lifecycle()), AcceleratedSpeed.X100));
		runner.tick(500); // 50 virtual seconds: before the first step after 0
		assertEquals(AcceleratedRunner.START + 50, runner.virtualNow());
		runner.tick(1000);
		assertEquals(AcceleratedRunner.START + 150, runner.virtualNow());
		runner.tick(1000); // the redemption at 240 runs on the way
		assertEquals(AcceleratedRunner.START + 250, runner.virtualNow());
		assertEquals((AcceleratedRunner.START + 240) + ",14",
			config.get(A + "." + SIM + "." + AccountMembershipStore.PENDING_ACTIVATION_KEY));
		while (runner.isRunning())
		{
			runner.tick(3_600_000); // 100 virtual hours per call
		}
		assertTrue(runner.getReport().format(), runner.getReport().allPassed());
	}

	@Test
	public void stoppingCancelsAndCleansUp()
	{
		assertTrue(runner.start(AcceleratedScenarios.all(), AcceleratedSpeed.X1000));
		runner.tick(200);
		runner.stop("stopped by the user");
		assertFalse(runner.isRunning());
		long frozen = runner.virtualNow();
		runner.tick(10_000);
		assertEquals("no work after stopping", frozen, runner.virtualNow());
		assertFalse(runner.getReport().allPassed());
		assertTrue(runner.getReport().format().contains("Run stopped: stopped by the user"));
		assertNothingLeaked();
	}

	@Test
	public void overlappingRunsAreRefused()
	{
		assertTrue(runner.start(AcceleratedScenarios.all(), AcceleratedSpeed.X10));
		assertFalse(runner.start(AcceleratedScenarios.all(), AcceleratedSpeed.INSTANT));
		runner.stop("test");
	}

	@Test
	public void repeatedRunsGiveTheSameResult()
	{
		runner.start(AcceleratedScenarios.all(), AcceleratedSpeed.INSTANT);
		runner.runToCompletion();
		int first = runner.getReport().passed();
		runner.start(AcceleratedScenarios.all(), AcceleratedSpeed.INSTANT);
		runner.runToCompletion();
		assertEquals(runner.getReport().format(), first, runner.getReport().passed());
		assertTrue(runner.getReport().allPassed());
		assertNothingLeaked();
	}

	@Test
	public void failuresAreReportedWithDetailsAndTheRunContinues()
	{
		AcceleratedScenario wrong = AcceleratedScenario.builder("Deliberately wrong")
			.days(14)
			.at(60, "expects the wrong confidence", c -> c.confidence(SmartTracker.Confidence.ESTIMATED))
			.at(61, "throws", c ->
			{
				throw new IllegalStateException("boom");
			})
			.at(62, "never runs after an error", c -> c.check("unreachable", 1, 2))
			.build();
		runner.start(Arrays.asList(wrong, AcceleratedScenarios.e()), AcceleratedSpeed.INSTANT);
		runner.runToCompletion();
		TestReport report = runner.getReport();
		String text = report.format();
		assertFalse(report.allPassed());
		assertTrue(text, text.contains("- Deliberately wrong: FAIL"));
		assertTrue(text, text.contains("FAIL: Deliberately wrong\n    Check: confidence\n    Expected: ESTIMATED\n    Actual: LEARNING\n"));
		assertTrue(text, text.contains("Simulated time 2030-03-01T10:01:00Z (+60 s)"));
		assertTrue(text, text.contains("status SMART_LEARNING"));
		assertTrue(text, text.contains("simulated days 14"));
		assertTrue(text, text.contains("java.lang.IllegalStateException: boom"));
		assertFalse(text, text.contains("unreachable"));
		assertTrue("next scenario still ran", report.results.get(1).isPass());
		assertEquals(2, report.failed());
	}

	@Test
	public void endingTestModeAbortsTheRun()
	{
		runner.start(AcceleratedScenarios.all(), AcceleratedSpeed.X10);
		plugin.exitTestMode(); // e.g. the player logged out
		runner.tick(100_000);
		assertFalse(runner.isRunning());
		assertTrue(runner.getReport().format().contains("TEST MODE ended"));
		assertNothingLeaked();
		assertEquals(realLine, widgetText);
	}

	@Test
	public void simulatedNoneReplacesTheRealMembersText()
	{
		// The Scenario G display bug: simulated 0 days showed the real character's "14 days left".
		runner.start(Collections.singletonList(AcceleratedScenarios.g()), AcceleratedSpeed.X1000);
		runner.tick(160); // 160 virtual seconds: redemption seen, simulated days still 0
		assertEquals("TEST MODE: <col=ff0000>None</col>", widgetText);
		runner.stop("test");
		plugin.exitTestMode();
		assertEquals("real membership back at once", realLine, widgetText);
	}

	@Test
	public void releaseClassesContainNoDeveloperOnlyCode() throws URISyntaxException
	{
		File main = new File(MembershipCountdownPlugin.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		File test = new File(AcceleratedRunner.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		assertNotEquals("test classes are compiled separately", main, test);
		Set<String> testOnly = new HashSet<>();
		collect(test, test, testOnly);
		Set<String> production = new HashSet<>();
		collect(main, main, production);
		assertTrue(production.contains("com/membershipcountdown/MembershipCountdownPlugin.class"));
		for (String name : Arrays.asList("AcceleratedRunner", "AcceleratedScenarios", "AcceleratedScenario", "TestReport",
			"AcceleratedSpeed", "MembershipCountdownTestModePlugin", "MembershipCountdownTestModeConfig",
			"ExpirationScenario", "AdjustableClock", "PluginTestHarness"))
		{
			assertTrue(name + " is test code", testOnly.contains("com/membershipcountdown/" + name + ".class"));
			assertFalse(name + " must not be in the release classes",
				production.contains("com/membershipcountdown/" + name + ".class"));
		}
		testOnly.retainAll(production);
		assertTrue("no test class in the release classes: " + testOnly, testOnly.isEmpty());
	}

	private static void collect(File root, File dir, Set<String> out)
	{
		File[] files = dir.listFiles();
		if (files == null)
		{
			return;
		}
		for (File f : files)
		{
			if (f.isDirectory())
			{
				collect(root, f, out);
			}
			else if (f.getName().endsWith(".class"))
			{
				out.add(root.toPath().relativize(f.toPath()).toString().replace('\\', '/'));
			}
		}
	}

	// ---- V1.2.3: checks follow the player's own settings, which runs only read ----

	private TestReport run(java.util.List<AcceleratedScenario> scenarios)
	{
		AcceleratedRunner r = new AcceleratedRunner(plugin, configManager, A);
		assertTrue(r.start(scenarios, AcceleratedSpeed.INSTANT));
		r.runToCompletion();
		return r.getReport();
	}

	/** The player's plugin settings (not per character). */
	private Map<String, String> settings()
	{
		Map<String, String> copy = new HashMap<>();
		config.forEach((k, v) ->
		{
			if (k.startsWith(G + "."))
			{
				copy.put(k, v);
			}
		});
		return copy;
	}

	@Test
	public void eachSettingOffStillPassesWithEveryCheckRun()
	{
		int checksWithDefaults = run(AcceleratedScenarios.all()).passed();
		for (String key : AcceleratedRunner.SETTINGS_THAT_AFFECT_CHECKS)
		{
			config.put(G + "." + key, "false");
			Map<String, String> before = settings();
			TestReport report = run(AcceleratedScenarios.all());
			String text = report.format();
			assertTrue(key + " off:\n" + text, report.allPassed());
			assertEquals(key + " off: the same checks ran, none skipped", checksWithDefaults, report.passed());
			assertTrue(text, text.contains("Note: setting '" + key + "' is off"));
			assertTrue(text, text.contains(key + "=off"));
			assertEquals("settings only read", before, settings());
			config.remove(G + "." + key);
		}
		assertNothingLeaked();
	}

	@Test
	public void allSettingsOffAndDisplaySettingsChangedStillPass()
	{
		for (String key : AcceleratedRunner.SETTINGS_THAT_AFFECT_CHECKS)
		{
			config.put(G + "." + key, "false");
		}
		config.put(G + ".showSeconds", "false");
		config.put(G + ".showSmartSeconds", "true");
		config.put(G + ".dynamicColors", "false");
		config.put(G + ".membershipLayout", MembershipLayout.TWO_LINES.name());
		Map<String, String> before = settings();
		TestReport report = run(AcceleratedScenarios.all());
		assertTrue(report.format(), report.allPassed());
		assertEquals(40, report.results.size());
		assertEquals("settings only read", before, settings());
		assertNothingLeaked();
	}

	@Test
	public void manualConfirmedZeroFollowsValidationAndOutdatedNotification()
	{
		for (boolean validate : new boolean[]{true, false})
		{
			for (boolean notify : new boolean[]{true, false})
			{
				config.put(G + ".validateMembership", String.valueOf(validate));
				config.put(G + ".notifyOutdated", String.valueOf(notify));
				TestReport report = run(Collections.singletonList(AcceleratedScenarios.manualConfirmedZero()));
				assertTrue("validate " + validate + ", notify " + notify + "\n" + report.format(), report.allPassed());
				assertEquals("3 checks plus the real-data check", 4, report.passed());
			}
		}
		assertNothingLeaked();
	}

	@Test
	public void adaptedExpectationsMatchWhatThePluginReallyShows()
	{
		config.put(G + ".showEstimate", "false");
		AcceleratedScenario s = AcceleratedScenario.builder("Estimate turned off")
			.days(14)
			.seed((store, profile, start) -> store.set(profile, AccountMembershipStore.SMART_TRACKING_KEY,
				"1|0|15,14," + (start - 3600) + ",1,SESSION,1"))
			.at(10, "the unadapted countdown expectation fails", c -> c.check("raw display", "a countdown", c.line()))
			.at(11, "the adapted check expects the whole days actually shown", c -> c.countdown(14 * 86400 - 3610))
			.at(12, "and still catches a wrong day count", c ->
			{
				c.serverDays(13); // the line still shows 14 until the next refresh
				c.countdown(13 * 86400);
			})
			.build();
		TestReport report = run(Collections.singletonList(s));
		String text = report.format();
		assertEquals(text, 2, report.failed());
		assertTrue(text, text.contains("Check: raw display\n    Expected: a countdown\n    Actual: TEST MODE: 14 days left"));
		assertTrue(text, text.contains("Check: countdown (setting 'showEstimate' off: whole days)\n    Expected: TEST MODE: 13 days left"
			+ "\n    Actual: TEST MODE: 14 days left"));
	}

	@Test
	public void reportShowsVersionRunTimeAndSettings() throws java.io.IOException
	{
		String gradle = new String(java.nio.file.Files.readAllBytes(new File("build.gradle").toPath()),
			java.nio.charset.StandardCharsets.UTF_8);
		assertTrue("report version matches build.gradle", gradle.contains("version = '" + TestReport.PLUGIN_VERSION + "'"));
		config.put(G + ".notifyOutdated", "false");
		String text = run(Collections.singletonList(AcceleratedScenarios.e())).format();
		assertTrue(text, text.matches("(?s)Membership Countdown - Automated Test Report\nRun: \\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d"
			+ " \\(local time\\), plugin version " + java.util.regex.Pattern.quote(TestReport.PLUGIN_VERSION) + "\nScenarios: 1 \\(1 passed, 0 failed\\)\nSettings: showEstimate=on "
			+ "validateMembership=on warningsEnabled=on notifyThreeDays=on notifyTwentyFourHours=on notifyExtension=on "
			+ "notifyLikelyExpired=on notifyOutdated=off\nNote: setting 'notifyOutdated' is off.*"));
		assertFalse("no character key in the report", text.contains(A));
	}
}
