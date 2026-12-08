package com.membershipcountdown;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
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
	private static final List<String> SETTINGS_THAT_AFFECT_CHECKS = Arrays.asList(
		"showEstimate", "warningsEnabled", "notifyThreeDays", "notifyTwentyFourHours", "notifyExtension",
		"notifyLikelyExpired");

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
			if ("false".equals(configManager.getConfiguration(MembershipCountdownConfig.GROUP, key)))
			{
				report.notes.add("setting '" + key + "' is off, so some checks are expected to fail");
			}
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
			plugin.refreshNow();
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
		plugin.refreshNow();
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
		}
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
			plugin.refreshNow();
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

		/** Like a client restart: the plugin reloads everything from the simulated store. */
		void reload()
		{
			plugin.restartTestMode(clock, () -> days);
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
				report.failures.set(report.failures.size() - 1,
					report.failures.get(report.failures.size() - 1).replace("actual: false", "actual: " + actual));
			}
		}

		void fail(String what, String expected, String actual)
		{
			current.failed++;
			SmartTracker smart = smart();
			report.failures.add(current.name + " | " + what + " | expected: " + expected + " | actual: " + actual
				+ " | simulated time " + Instant.ofEpochSecond(virtualNow()) + " (+" + (virtualNow() - START) + " s)"
				+ " | status " + plugin.currentStatus() + " | confidence " + smart.confidence()
				+ " | simulated days " + days + " | saved last days " + sim(AccountMembershipStore.LAST_KNOWN_DAYS_KEY));
		}

		void line(String expectedPlain)
		{
			check("display", LABEL + expectedPlain, line());
		}

		/** A "~" countdown of {@code remaining} seconds, with or without seconds (the player's setting). */
		void countdown(long remaining)
		{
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
			check("notifications containing '" + containing + "'", expected, notifications(containing));
		}

		void tooltipContains(String text)
		{
			String tooltip = plugin.currentTooltip();
			checkTrue("tooltip contains '" + text + "'", tooltip != null && tooltip.contains(text), tooltip);
		}
	}
}
