package com.membershipcountdown;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.runelite.api.ChatMessageType;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.util.Text;

/**
 * Developer-only accelerated TEST MODE runner. Drives the REAL plugin (no copy of its logic) through its
 * TEST MODE seams: simulated days, a virtual clock, simulated game messages, relogs and hops. Time jumps
 * straight to scripted events (or moves at a chosen speed); production timing rules are untouched, the
 * scripts simply advance the virtual clock past them.
 *
 * <p>Isolation: everything runs inside TEST MODE, so reads and writes use the separate TEST MODE config
 * group, notifications and chat go to a sink, and the real character's data is compared before and after
 * every scenario. Client thread only. Test sources only: never part of the release jar.
 */
final class AcceleratedRunner
{
	/** Synthetic virtual start of every scenario: 2030-03-01T10:00:00Z. */
	static final long START = 1898589600L;
	private static final String LABEL = "TEST MODE: ";
	/** Starts each further line of a failure in the report. */
	static final String FAILURE_INDENT = "\n    ";
	/**
	 * The player's settings that change what the plugin shows or sends in the scenarios. Checks read them
	 * (never write them) and expect the behaviour for the actual value. All default to on. Display-only
	 * settings (seconds, colours, layout) need no adapting: checks accept both formats and ignore colour.
	 */
	static final List<String> SETTINGS_THAT_AFFECT_CHECKS = Arrays.asList(
		"showEstimate", "validateMembership", "warningsEnabled", "notifyThreeDays", "notifyTwentyFourHours",
		"notifyExtension", "notifyLikelyExpired", "notifyOutdated");

	private final MembershipCountdownPlugin plugin;
	private final ConfigManager configManager;
	private final String profile;
	private final AccountMembershipStore simStore;
	private final Context context = new Context();

	private List<AcceleratedScenario> scenarios = new ArrayList<>();
	private AcceleratedSpeed speed = AcceleratedSpeed.INSTANT;
	private int scenarioIndex;
	private int stepIndex;
	private AdjustableClock clock;
	private int days;
	/** Simulated "plugin turned off": no refreshes reach the plugin. */
	private boolean pluginOff;
	/** Notifications and chat lines the plugin produced in the current scenario. */
	private final List<String> events = new ArrayList<>();
	private TestReport report;
	private TestReport.ScenarioResult current;
	private boolean running;
	private long startNanos;
	private long carryMillis;
	private Map<String, String> realBefore;

	AcceleratedRunner(MembershipCountdownPlugin plugin, ConfigManager configManager, String profile)
	{
		this.plugin = plugin;
		this.configManager = configManager;
		this.profile = profile;
		this.simStore = new AccountMembershipStore(configManager, MembershipCountdownPlugin.TEST_MODE_GROUP);
	}

	boolean isRunning()
	{
		return running;
	}

	TestReport getReport()
	{
		return report;
	}

	/** Virtual time of the running scenario, or 0. */
	long virtualNow()
	{
		return clock == null ? 0 : clock.instant().getEpochSecond();
	}

	/**
	 * Starts a run; TEST MODE must be on (or a character logged in, so it can be turned on).
	 *
	 * @return false when a run is already going or TEST MODE cannot be used
	 */
	boolean start(List<AcceleratedScenario> toRun, AcceleratedSpeed runSpeed)
	{
		if (running || toRun.isEmpty())
		{
			return false;
		}
		clock = newClock();
		days = 0;
		if (!plugin.isTestModeActive() && !plugin.enterTestMode(clock, () -> days))
		{
			return false;
		}
		scenarios = new ArrayList<>(toRun);
		speed = runSpeed;
		report = new TestReport();
		for (String key : SETTINGS_THAT_AFFECT_CHECKS)
		{
			report.settings.put(key, setting(key));
		}
		realBefore = realData();
		running = true;
		startNanos = System.nanoTime();
		carryMillis = 0;
		scenarioIndex = 0;
		beginScenario();
		return true;
	}

	/** Runs everything at once (event-driven), e.g. in headless tests. */
	void runToCompletion()
	{
		while (running)
		{
			runCurrentScenarioToEnd();
		}
	}

	/** Called regularly with the real time since the previous call. */
	void tick(long realElapsedMillis)
	{
		if (!running)
		{
			return;
		}
		if (speed == AcceleratedSpeed.INSTANT)
		{
			runCurrentScenarioToEnd(); // one scenario per tick keeps the client responsive
			return;
		}
		long total = carryMillis + realElapsedMillis * speed.factor;
		long seconds = total / 1000;
		carryMillis = total % 1000;
		long target = virtualNow() + seconds;
		while (running && stepIndex < currentScenario().steps.size()
			&& START + currentScenario().steps.get(stepIndex).at <= target)
		{
			runStep();
		}
		if (!running)
		{
			return;
		}
		if (stepIndex >= currentScenario().steps.size())
		{
			nextScenario();
		}
		else if (target > virtualNow())
		{
			moveClockTo(target);
			refreshUnlessOff();
		}
	}

	/** Stops safely; the report says the run was stopped. */
	void stop(String reason)
	{
		if (running)
		{
			report.stopReason = reason;
			finish();
		}
	}

	private void runCurrentScenarioToEnd()
	{
		while (running && stepIndex < currentScenario().steps.size())
		{
			runStep();
		}
		if (running)
		{
			nextScenario();
		}
	}

	private AcceleratedScenario currentScenario()
	{
		return scenarios.get(scenarioIndex);
	}

	private void beginScenario()
	{
		AcceleratedScenario scenario = currentScenario();
		current = report.begin(scenario.name);
		stepIndex = 0;
		clearSimulatedData();
		scenario.seed.prepare(simStore, profile, START);
		clock = newClock();
		days = scenario.initialDays;
		pluginOff = false;
		events.clear();
		plugin.setTestModeSink(events::add);
		plugin.restartTestMode(clock, () -> days);
	}

	private void nextScenario()
	{
		context.check("real character data unchanged", realBefore, realData());
		report.virtualSeconds += virtualNow() - START;
		scenarioIndex++;
		if (scenarioIndex >= scenarios.size())
		{
			finish();
			return;
		}
		beginScenario();
	}

	private void refreshUnlessOff()
	{
		if (!pluginOff)
		{
			plugin.refreshNow();
		}
	}

	private void runStep()
	{
		if (!plugin.isTestModeActive())
		{
			current.abortReason = "TEST MODE ended (logout or disabled)";
			report.stopReason = "TEST MODE ended during the run";
			finish();
			return;
		}
		AcceleratedScenario.Step step = currentScenario().steps.get(stepIndex++);
		moveClockTo(START + step.at);
		refreshUnlessOff();
		try
		{
			step.action.run(context);
		}
		catch (RuntimeException e)
		{
			context.fail(step.label, "no error", e.toString());
			current.abortReason = "error in step '" + step.label + "'";
			stepIndex = currentScenario().steps.size(); // skip the rest of this scenario, continue with the next
		}
	}

	private void finish()
	{
		running = false;
		report.elapsedNanos = System.nanoTime() - startNanos;
		plugin.setTestModeSink(null);
		clearSimulatedData(); // TEST MODE group only
	}

	private void moveClockTo(long epochSecond)
	{
		long delta = epochSecond - virtualNow();
		if (delta > 0)
		{
			clock.advance(Duration.ofSeconds(delta));
		}
	}

	private static AdjustableClock newClock()
	{
		return new AdjustableClock(Clock.fixed(Instant.ofEpochSecond(START), ZoneOffset.UTC), 0);
	}

	private void clearSimulatedData()
	{
		for (String key : AccountMembershipStore.INTERNAL_KEYS)
		{
			simStore.set(profile, key, null);
			simStore.set(otherProfile(profile), key, null);
		}
		for (String key : SIMULATED_INPUT_KEYS)
		{
			simStore.set(profile, key, null);
		}
	}

	/** Mode and manual inputs a scenario may put in the simulated data (TEST MODE group only). */
	static final String[] SIMULATED_INPUT_KEYS = {MembershipCountdownConfig.TRACKING_MODE_KEY,
		MembershipCountdownConfig.EXPIRY_DATE_KEY, MembershipCountdownConfig.EXPIRY_TIME_KEY,
		MembershipCountdownConfig.TIME_ZONE_KEY};

	/** Key of the synthetic second character in the simulated store. */
	static String otherProfile(String profile)
	{
		return profile + "-other";
	}

	/** A plugin setting as the plugin itself reads it (the player's own value; only read, never written). */
	private boolean setting(String key)
	{
		return !"false".equals(configManager.getConfiguration(MembershipCountdownConfig.GROUP, key));
	}

	/** The settings that must all be on for a notification containing this text to be sent. */
	static List<String> notificationSettings(String containing)
	{
		if (containing.contains("likely expired"))
		{
			return Arrays.asList("warningsEnabled", "notifyLikelyExpired", "showEstimate");
		}
		if (containing.contains("fewer membership days") || containing.contains("more membership days"))
		{
			return Arrays.asList("warningsEnabled", "notifyOutdated", "validateMembership");
		}
		if (containing.contains("reports 3 days of"))
		{
			return Arrays.asList("warningsEnabled", "notifyThreeDays");
		}
		if (containing.contains("reports 1 day of"))
		{
			return Arrays.asList("warningsEnabled", "notifyTwentyFourHours");
		}
		if (containing.startsWith("Membership renewed") || containing.startsWith("Membership increased")
			|| containing.startsWith("The game now reports") || containing.startsWith("Membership days are back"))
		{
			return Arrays.asList("warningsEnabled", "notifyExtension");
		}
		return Collections.emptyList();
	}

	/** The first of these settings that is off, or null. */
	private String firstOff(List<String> keys)
	{
		return keys.stream().filter(k -> !setting(k)).findFirst().orElse(null);
	}

	/** The real character's stored Membership Countdown data (never written by the runner). */
	private Map<String, String> realData()
	{
		Map<String, String> data = new HashMap<>();
		List<String> keys = new ArrayList<>(AccountMembershipStore.INTERNAL_KEYS);
		keys.addAll(Arrays.asList(MembershipCountdownConfig.TRACKING_MODE_KEY, MembershipCountdownConfig.EXPIRY_DATE_KEY,
			MembershipCountdownConfig.EXPIRY_TIME_KEY, MembershipCountdownConfig.TIME_ZONE_KEY));
		for (String key : keys)
		{
			data.put(key, configManager.getConfiguration(MembershipCountdownConfig.GROUP, profile, key));
		}
		return data;
	}

	/** What scenario steps can do and check. */
	final class Context
	{
		long start()
		{
			return START;
		}

		long now()
		{
			return virtualNow();
		}

		/** The simulated game changes its day count, then the plugin refreshes. */
		void setDays(int value)
		{
			days = value;
			refreshUnlessOff();
		}

		/** Changes the simulated day count without a refresh (e.g. the value the next session will see). */
		void serverDays(int value)
		{
			days = value;
		}

		void message(ChatMessageType type, String name, String text)
		{
			plugin.simulateGameMessage(type, name, text);
		}

		/** The game's two copies of a Bond redemption confirmation. */
		void redemption(int gained)
		{
			String text = "You've gained " + gained + " days of membership.";
			message(ChatMessageType.GAMEMESSAGE, "", text + "<br>Please log out before attempting to log into members' worlds.");
			message(ChatMessageType.MESBOX, "", text + " Please log out before attempting to log into members' worlds.");
		}

		/** Simulated relog: login message (if any), then the game's new day count. */
		void relog(int gained, int newDays)
		{
			plugin.simulateRelog();
			if (gained > 0)
			{
				message(ChatMessageType.GAMEMESSAGE, "",
					"@mes_hl_gre@You have gained " + gained + " days of membership since you last logged in!</col>");
			}
			setDays(newDays);
		}

		void hop()
		{
			plugin.simulateWorldHop();
		}

		/**
		 * Simulated client restart: the plugin's own start-up code (session start and character load, as
		 * in startUp()) on the same plugin object. Not a new plugin object and not a real RuneLite restart.
		 */
		void reload()
		{
			pluginOff = false;
			plugin.restartTestMode(clock, () -> days);
		}

		/**
		 * A game state change delivered to the plugin's own handler (HOPPING, LOADING, CONNECTION_LOST or
		 * LOGGED_IN; the real client stays logged in). LOGIN_SCREEN would end TEST MODE and is not used.
		 */
		void gameState(net.runelite.api.GameState state)
		{
			net.runelite.api.events.GameStateChanged event = new net.runelite.api.events.GameStateChanged();
			event.setGameState(state);
			plugin.onGameStateChanged(event);
		}

		/** One scheduled refresh, as RuneLite runs every second in any game state. */
		void refresh()
		{
			refreshUnlessOff();
		}

		/**
		 * A settings event as a RuneLite profile switch (profile null) or another character's saved value
		 * (profile set) posts it: not from the config panel's Swing thread, so never a user edit.
		 */
		void configEvent(String eventProfile, String key, String value)
		{
			net.runelite.client.events.ConfigChanged event = new net.runelite.client.events.ConfigChanged();
			event.setGroup(MembershipCountdownConfig.GROUP);
			event.setProfile(eventProfile);
			event.setKey(key);
			event.setNewValue(value);
			plugin.onConfigChanged(event);
		}

		int chats(String containing)
		{
			return (int) events.stream().filter(e -> e.startsWith("chat: ") && e.contains(containing)).count();
		}

		/** Simulated plugin turn-off (same object): no refreshes until {@link #pluginOn()}. */
		void pluginOff()
		{
			plugin.simulatePluginOff();
			pluginOff = true;
		}

		/** Simulated turn-on of the same plugin object while logged in. */
		void pluginOn()
		{
			pluginOff = false;
			plugin.simulatePluginOn();
		}

		/** Simulated data of a second, synthetic character (never loaded by the plugin here). */
		String otherSim(String key)
		{
			return simStore.get(otherProfile(profile), key);
		}

		String sim(String key)
		{
			return simStore.get(profile, key);
		}

		SmartTracker smart()
		{
			return SmartTracker.parse(sim(AccountMembershipStore.SMART_TRACKING_KEY));
		}

		/** The Account-tab line without colour tags, or null when the game's own text is left. */
		String line()
		{
			String line = plugin.shownLine();
			return line == null ? null : Text.removeTags(line);
		}

		int notifications(String containing)
		{
			return (int) events.stream().filter(e -> e.startsWith("notify: ") && e.contains(containing)).count();
		}

		// ---- checks ----

		void check(String what, Object expected, Object actual)
		{
			if (Objects.equals(expected, actual))
			{
				current.passed++;
			}
			else
			{
				fail(what, String.valueOf(expected), String.valueOf(actual));
			}
		}

		void checkTrue(String what, boolean condition, Object actual)
		{
			check(what, true, condition);
			if (!condition)
			{
				report.failures.set(report.failures.size() - 1, report.failures.get(report.failures.size() - 1)
					.replace(FAILURE_INDENT + "Actual: false" + FAILURE_INDENT, FAILURE_INDENT + "Actual: " + actual + FAILURE_INDENT));
			}
		}

		void fail(String what, String expected, String actual)
		{
			current.failed++;
			SmartTracker smart = smart();
			// One field per line and no '|': "Show last test report" puts each line in the game's chat, which hides
			// a message's text before its first '|'. The values stay raw here; the chat removes markup.
			report.failures.add("FAIL: " + current.name
				+ FAILURE_INDENT + "Check: " + what
				+ FAILURE_INDENT + "Expected: " + expected
				+ FAILURE_INDENT + "Actual: " + actual
				+ FAILURE_INDENT + "Simulated time " + Instant.ofEpochSecond(virtualNow()) + " (+" + (virtualNow() - START) + " s)"
				+ "; status " + plugin.currentStatus() + "; confidence " + smart.confidence()
				+ "; simulated days " + days + "; saved days " + sim(AccountMembershipStore.LAST_KNOWN_DAYS_KEY));
		}

		void line(String expectedPlain)
		{
			if ("Likely expired".equals(expectedPlain) && !setting("showEstimate"))
			{
				wholeDays("display (setting 'showEstimate' off: whole days)");
				return;
			}
			check("display", LABEL + expectedPlain, line());
		}

		/** With the estimate turned off, Smart Tracking shows the game's whole days instead. */
		private void wholeDays(String what)
		{
			check(what, LABEL + Text.removeTags(CountdownFormatter.dayLine(days, false)).replace("Membership: ", ""), line());
		}

		/** A "~" countdown of {@code remaining} seconds, with or without seconds (the player's setting). */
		void countdown(long remaining)
		{
			if (!setting("showEstimate"))
			{
				wholeDays("countdown (setting 'showEstimate' off: whole days)");
				return;
			}
			String withSeconds = LABEL + "~" + CountdownFormatter.formatDuration(remaining, true);
			String withoutSeconds = LABEL + "~" + CountdownFormatter.formatDuration(remaining, false);
			String actual = line();
			checkTrue("countdown " + withSeconds, withSeconds.equals(actual) || withoutSeconds.equals(actual), actual);
		}

		void confidence(SmartTracker.Confidence expected)
		{
			check("confidence", expected, smart().confidence());
		}

		void status(TrackingStatus expected)
		{
			if (expected == TrackingStatus.MANUAL_OUTDATED && !setting("validateMembership"))
			{
				check("status (setting 'validateMembership' off: the date is not compared)",
					TrackingStatus.MANUAL_CONFIGURED, plugin.currentStatus());
				return;
			}
			if (expected == TrackingStatus.SMART_LIKELY_EXPIRED && !setting("showEstimate"))
			{
				check("status (setting 'showEstimate' off: no estimate to pass)",
					TrackingStatus.forSmart(smart().confidence()), plugin.currentStatus());
				return;
			}
			check("status", expected, plugin.currentStatus());
		}

		void accepted(int expected)
		{
			check("accepted rollovers", expected, smart().acceptedCount());
		}

		void observations(int expected)
		{
			check("stored observations", expected, smart().getObservations().size());
		}

		void activation(long expectedEpoch)
		{
			check("activation time", expectedEpoch, smart().getActivationEpoch());
		}

		void expiry(long expectedEpoch)
		{
			check("estimated expiry", expectedEpoch, smart().estimatedExpiry());
		}

		void pending(String expected)
		{
			check("pending activation", expected, sim(AccountMembershipStore.PENDING_ACTIVATION_KEY));
		}

		void saved(String key, String expected)
		{
			check("saved " + key, expected, sim(key));
		}

		void notified(String containing, int expected)
		{
			String off = expected > 0 ? firstOff(notificationSettings(containing)) : null;
			if (off != null)
			{
				check("notifications containing '" + containing + "' (setting '" + off + "' off: none sent)",
					0, notifications(containing));
				return;
			}
			check("notifications containing '" + containing + "'", expected, notifications(containing));
		}

		/**
		 * No other notifications: in total one of each listed kind whose settings are on (none when the
		 * player turned that kind off).
		 */
		void notifiedInAll(String... kinds)
		{
			int expected = 0;
			for (String kind : kinds)
			{
				expected += firstOff(notificationSettings(kind)) == null ? 1 : 0;
			}
			check("notifications in all (one per kind turned on)", expected, notifications(""));
		}

		void tooltipContains(String text)
		{
			String tooltip = plugin.currentTooltip();
			checkTrue("tooltip contains '" + text + "'", tooltip != null && tooltip.contains(text), tooltip);
		}

		void tooltipLacks(String text)
		{
			String tooltip = plugin.currentTooltip();
			checkTrue("tooltip lacks '" + text + "'", tooltip != null && !tooltip.contains(text), tooltip);
		}
	}
}
