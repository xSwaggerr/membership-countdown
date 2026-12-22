package com.membershipcountdown;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.PluginManager;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Before;
import org.junit.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The TEST MODE plugin's Accelerated Testing controls, driving the real plugin headlessly. */
public class TestModeAcceleratedControlsTest extends PluginTestHarness
{
	private static final String TM = MembershipCountdownTestModeConfig.GROUP;
	private MembershipCountdownTestModePlugin testMode;
	private com.google.inject.Injector testModeInjector;
	private boolean accelerated = true;
	private AcceleratedSpeed speed = AcceleratedSpeed.INSTANT;

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(1799590800L), ZoneOffset.UTC);
	}

	@Before
	public void startTestModePlugin()
	{
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
		gameDays = 14;
		login(A);
		PluginManager pluginManager = mock(PluginManager.class);
		when(pluginManager.getPlugins()).thenReturn(Collections.singletonList(plugin));
		when(pluginManager.isPluginEnabled(plugin)).thenReturn(true);
		MembershipCountdownTestModeConfig testConfig = new MembershipCountdownTestModeConfig()
		{
			@Override
			public boolean enabled()
			{
				return true;
			}

			@Override
			public boolean acceleratedEnabled()
			{
				return accelerated;
			}

			@Override
			public AcceleratedSpeed simulationSpeed()
			{
				return speed;
			}

			@Override
			public String lastReport()
			{
				String value = config.get(TM + "." + MembershipCountdownTestModeConfig.LAST_REPORT);
				return value == null ? "" : value;
			}
		};
		testModeInjector = injector.createChildInjector(binder ->
		{
			binder.bind(PluginManager.class).toInstance(pluginManager);
			binder.bind(MembershipCountdownTestModeConfig.class).toInstance(testConfig);
		});
		testMode = testModeInjector.getInstance(MembershipCountdownTestModePlugin.class);
		testMode.startUp();
		assertTrue(plugin.isTestModeActive());
	}

	private void press(String button)
	{
		ConfigChanged event = new ConfigChanged();
		event.setGroup(TM);
		event.setKey(button);
		event.setNewValue("true");
		testMode.onConfigChanged(event);
	}

	private void ticks(int count)
	{
		for (int i = 0; i < count; i++)
		{
			testMode.runnerTick();
		}
	}

	private String lastReport()
	{
		return config.get(TM + "." + MembershipCountdownTestModeConfig.LAST_REPORT);
	}

	@Test
	public void runAllProducesAPassingReportAndACleanSimulation()
	{
		press(MembershipCountdownTestModeConfig.RUN_ALL);
		ticks(45); // instant: one scenario per tick
		String report = lastReport();
		assertNotNull(report);
		assertTrue(report, report.contains("- Scenario G: PASS"));
		assertTrue(report, report.contains("- Full membership lifecycle: PASS"));
		assertTrue(report, report.contains("Failed checks: 0"));
		verify(client).addChatMessage(any(), anyString(), contains("automated test finished - PASS: 44/44 scenarios"), any());
		verify(notifier, never()).notify(anyString());
		assertTrue("manual TEST MODE continues", plugin.isTestModeActive());
		assertEquals("TEST MODE: 14 days left", widgetText);

		press(MembershipCountdownTestModeConfig.SHOW_REPORT);
		verify(client, atLeastOnce()).addChatMessage(any(), anyString(), contains("Failed checks: 0"), any());
	}

	@Test
	public void lifecycleButtonRunsOnlyTheLifecycle()
	{
		press(MembershipCountdownTestModeConfig.RUN_LIFECYCLE);
		ticks(2);
		assertTrue(lastReport(), lastReport().startsWith("Membership Countdown - Automated Test Report\n"));
		assertTrue("the only scenario is the lifecycle", lastReport().contains("\nScenarios: 1 (1 passed, 0 failed)\n"));
		assertTrue(lastReport(), lastReport().contains("\n- Full membership lifecycle: PASS"));
		assertFalse(lastReport().contains("Scenario A"));
	}

	@Test
	public void manualButtonsAndSecondRunsWaitWhileRunning()
	{
		speed = AcceleratedSpeed.X10;
		press(MembershipCountdownTestModeConfig.RUN_ALL);
		press(MembershipCountdownTestModeConfig.RUN_LIFECYCLE);
		press(MembershipCountdownTestModeConfig.ROLLOVER);
		verify(client, atLeastOnce()).addChatMessage(any(), anyString(), contains("an automated test is running"), any());
		press(MembershipCountdownTestModeConfig.STOP_AUTOMATED);
		assertTrue(lastReport(), lastReport().contains("Run stopped: stopped by the user"));
		assertNull("simulation cleaned", config.get(A + "." + MembershipCountdownPlugin.TEST_MODE_GROUP + "."
			+ AccountMembershipStore.PENDING_ACTIVATION_KEY));
	}

	@Test
	public void needsAcceleratedTestingEnabled()
	{
		accelerated = false;
		press(MembershipCountdownTestModeConfig.RUN_ALL);
		ticks(3);
		assertNull(lastReport());
		verify(client).addChatMessage(any(), anyString(), contains("turn on 'Enable accelerated testing' first"), any());
	}

	@Test
	public void turningTestModeOffStopsTheRunAndRestoresTheRealDisplay()
	{
		speed = AcceleratedSpeed.X100;
		press(MembershipCountdownTestModeConfig.RUN_ALL);
		ConfigChanged off = new ConfigChanged();
		off.setGroup(TM);
		off.setKey(MembershipCountdownTestModeConfig.ENABLED);
		off.setNewValue("false");
		testMode.onConfigChanged(off);
		assertFalse(plugin.isTestModeActive());
		assertTrue(lastReport().contains("Run stopped: TEST MODE turned off"));
		assertEquals(NATIVE, widgetText);
		ticks(5); // nothing scheduled any more
		assertFalse(plugin.isTestModeActive());
	}

	// ---- V1.2.3: the latest report is kept, whatever the settings panel saves ----

	private static AcceleratedScenario failing()
	{
		return AcceleratedScenario.builder("Deliberately failing")
			.days(14)
			.at(10, "wrong day count expected", c -> c.line("99 days left"))
			.build();
	}

	/** "Run all" with the given scenarios, to completion. */
	private String runAll(AcceleratedScenario... scenarios)
	{
		testMode.allScenarios = () -> java.util.Arrays.asList(scenarios);
		press(MembershipCountdownTestModeConfig.RUN_ALL);
		ticks(scenarios.length + 1);
		return lastReport();
	}

	/** The chat lines "Show last test report" writes. */
	private String shownReport()
	{
		org.mockito.Mockito.clearInvocations(client);
		press(MembershipCountdownTestModeConfig.SHOW_REPORT);
		org.mockito.ArgumentCaptor<String> lines = org.mockito.ArgumentCaptor.forClass(String.class);
		verify(client, atLeastOnce()).addChatMessage(any(), anyString(), lines.capture(), any());
		return String.join("\n", lines.getAllValues());
	}

	/** RuneLite's settings panel saving the text it still shows (as it did before the field was hidden). */
	private void staleSettingsPanelSaves(String text)
	{
		config.put(TM + "." + MembershipCountdownTestModeConfig.LAST_REPORT, text);
		ConfigChanged event = new ConfigChanged();
		event.setGroup(TM);
		event.setKey(MembershipCountdownTestModeConfig.LAST_REPORT);
		event.setNewValue(text);
		testMode.onConfigChanged(event);
	}

	@Test
	public void passingThenFailingThenPassingReportsAreEachShown()
	{
		runAll(AcceleratedScenarios.e());
		assertTrue(shownReport(), shownReport().contains("Scenarios: 1 (1 passed, 0 failed)"));

		String failed = runAll(AcceleratedScenarios.e(), failing());
		assertTrue(failed, failed.contains("Scenarios: 2 (1 passed, 1 failed)"));
		String shown = shownReport();
		assertTrue(shown, shown.contains("Scenarios: 2 (1 passed, 1 failed)"));
		assertTrue(shown, shown.contains("Deliberately failing: FAIL"));
		assertTrue("failed check with expected and actual values: " + shown,
			shown.contains("FAIL: Deliberately failing\n[TEST MODE] Check: display\n[TEST MODE] Expected: TEST MODE: 99 days left"
				+ "\n[TEST MODE] Actual: TEST MODE: 14 days left"));
		assertTrue(shown, shown.contains("Failed checks: 1"));

		runAll(AcceleratedScenarios.e(), AcceleratedScenarios.f(), AcceleratedScenarios.g());
		shown = shownReport();
		assertTrue(shown, shown.contains("Scenarios: 3 (3 passed, 0 failed)"));
		assertFalse(shown, shown.contains("Deliberately failing"));
	}

	@Test
	public void twoConsecutiveRunsKeepOnlyTheLatest()
	{
		runAll(AcceleratedScenarios.e());
		String second = runAll(AcceleratedScenarios.e(), AcceleratedScenarios.f());
		assertTrue(second, second.contains("Scenarios: 2 (2 passed, 0 failed)"));
		assertTrue(shownReport().contains("Scenarios: 2 (2 passed, 0 failed)"));
	}

	@Test
	public void aStaleSettingsPanelSaveCannotReplaceTheLatestReport()
	{
		String old = runAll(AcceleratedScenarios.e());
		String latest = runAll(failing());
		staleSettingsPanelSaves(old);
		assertEquals("saved copy restored", latest, lastReport());
		String shown = shownReport();
		assertTrue(shown, shown.contains("Deliberately failing: FAIL"));
		assertFalse(shown, shown.contains("Scenarios: 1 (1 passed, 0 failed)"));
	}

	@Test
	public void theReportIsNotAnEditableSettingsField() throws NoSuchMethodException
	{
		net.runelite.client.config.ConfigItem item = MembershipCountdownTestModeConfig.class.getMethod("lastReport")
			.getAnnotation(net.runelite.client.config.ConfigItem.class);
		assertTrue("hidden, so closing and reopening the settings panel never saves a stale copy", item.hidden());
	}

	@Test
	public void afterARestartTheSavedLatestReportIsShown()
	{
		runAll(AcceleratedScenarios.e());
		runAll(failing());
		testMode.shutDown();
		testMode = testModeInjector.getInstance(MembershipCountdownTestModePlugin.class); // new object, as at client start
		testMode.startUp();
		String shown = shownReport();
		assertTrue(shown, shown.contains("Deliberately failing: FAIL"));
		assertTrue(shown, shown.contains("Expected: TEST MODE: 99 days left"));
	}

	@Test
	public void noRunYetSaysSo()
	{
		assertTrue(shownReport().contains("no automated test has run yet"));
	}

	@Test
	public void welcomePreviewShowsTheProductionLinesWithoutTouchingRealState()
	{
		String marker = G + "." + MembershipCountdownConfig.INSTALLED_VERSION_KEY;
		String before = config.get(marker);
		java.util.Map<String, String> real = characterData(A);
		org.mockito.Mockito.clearInvocations(client);
		press(MembershipCountdownTestModeConfig.PREVIEW_WELCOME);
		runClientThread();
		org.mockito.ArgumentCaptor<String> text = org.mockito.ArgumentCaptor.forClass(String.class);
		verify(client, org.mockito.Mockito.atLeastOnce()).addChatMessage(any(), anyString(), text.capture(), any());
		java.util.List<String> expected = new java.util.ArrayList<>();
		for (String line : MembershipCountdownPlugin.welcomeLines())
		{
			expected.add("[TEST MODE] preview: " + line);
		}
		assertEquals(expected, text.getAllValues());
		assertEquals("real installed-version record untouched", before, config.get(marker));
		assertEquals(real, characterData(A));
		assertEquals(null, config.get(TM + "." + MembershipCountdownTestModeConfig.PREVIEW_WELCOME));
	}

	/** Synthetic failures, only inside this test: one with tooltip markup and a literal '|' in its values. */
	private static AcceleratedScenario failingWithMarkup()
	{
		return AcceleratedScenario.builder("Deliberately failing tooltip")
			.days(14)
			.at(10, "tooltip contains 'a | b'", c -> c.tooltipContains("a | b"))
			.build();
	}

	@Test
	public void reportChatHasNoSeparatorsOrMarkupAndKeepsEveryDetail()
	{
		String log = runAll(failing(), failingWithMarkup());
		String shown = shownReport();
		for (String line : shown.split("\n"))
		{
			assertFalse("no '|' in chat: " + line, line.contains("|"));
			assertFalse("no markup in chat: " + line, line.matches(".*<[^>]*>.*"));
		}
		// Each failure, distinguishable, with every detail.
		assertTrue(shown, shown.contains("[TEST MODE] FAIL: Deliberately failing\n[TEST MODE] Check: display\n"
			+ "[TEST MODE] Expected: TEST MODE: 99 days left\n[TEST MODE] Actual: TEST MODE: 14 days left\n"));
		assertTrue(shown, shown.contains("[TEST MODE] FAIL: Deliberately failing tooltip\n[TEST MODE] Check: tooltip contains 'a / b'"));
		assertTrue(shown, shown.contains("[TEST MODE] Actual: Membership Countdown v" + MembershipCountdownConfig.VERSION
			+ " / TEST MODE - simulated data, not your membership / "));
		assertTrue(shown, shown.matches("(?s).*\\[TEST MODE\\] Simulated time \\S+Z \\(\\+\\d+ s\\); status \\w+; "
			+ "confidence \\w+; simulated days 14; saved days \\S+.*"));
		// The log keeps the raw values.
		assertTrue(log, log.contains("Check: tooltip contains 'a | b'"));
		assertTrue(log, log.contains("<col=ff981f>"));
	}

	@Test
	public void skipADaySimulatesAMissedRolloverWatchedLive()
	{
		// 1.3.1: simulated clock jumps are not execution pauses (those are measured on the real clock), so this
		// button still models a live session in which the predicted day change never comes.
		press(MembershipCountdownTestModeConfig.ROLLOVER);
		press(MembershipCountdownTestModeConfig.ROLLOVER);
		plugin.scheduleRefresh();
		assertEquals(TrackingStatus.SMART_ESTIMATED, plugin.currentStatus());
		String before = plugin.currentTooltip();
		press(MembershipCountdownTestModeConfig.SKIP_DAY);
		plugin.scheduleRefresh();
		// 1.3.1: an established estimate is kept as Provisional (was Insufficient data), same expiration.
		assertEquals(TrackingStatus.SMART_PROVISIONAL, plugin.currentStatus());
		String tooltip = plugin.currentTooltip();
		assertTrue(tooltip, tooltip.contains("A predicted day change did not come;</br>kept from earlier day changes."));
		assertTrue(tooltip, tooltip.contains("Day changes seen live: 2"));
		String expiration = before.substring(before.indexOf("Estimated expiration:"), before.indexOf("Estimated expiration:") + 50);
		assertTrue("same expiration: " + tooltip, tooltip.contains(expiration));
		press(MembershipCountdownTestModeConfig.SKIP_DAY); // a second day without a day change: the days no longer fit
		plugin.scheduleRefresh();
		assertEquals(TrackingStatus.SMART_INSUFFICIENT_DATA, plugin.currentStatus());
	}

	@Test
	public void realPauseDuringTestModeLeavesRealDataAlone()
	{
		java.util.Map<String, String> real = new java.util.TreeMap<>(config);
		real.keySet().removeIf(k -> !k.contains(A));
		press(MembershipCountdownTestModeConfig.ROLLOVER);
		suspendComputer(java.time.Duration.ofHours(10));
		plugin.scheduleRefresh();
		serverTicks(MembershipCountdownPlugin.RESUME_GAME_TICKS + 5);
		assertTrue(plugin.isTestModeActive());
		java.util.Map<String, String> after = new java.util.TreeMap<>(config);
		after.keySet().removeIf(k -> !k.contains(A) || k.contains(MembershipCountdownPlugin.TEST_MODE_GROUP));
		real.keySet().removeIf(k -> k.contains(MembershipCountdownPlugin.TEST_MODE_GROUP));
		assertEquals("no real character key changed", real, after);
	}
}
