package com.membershipcountdown;

import com.google.inject.Provides;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import javax.inject.Inject;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.events.GameStateChanged;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.task.Schedule;
import net.runelite.client.util.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Developer-only TEST MODE: lets you run Smart Tracking through several "days" in a few minutes
 * in the real Account tab. It only feeds simulated days and a simulated clock to Membership
 * Countdown; it never writes game variables and sends nothing to the server.
 *
 * <p>Lives in src/test, is loaded only by the dev launcher (MembershipCountdownPluginTest) and only in
 * developer mode, so it is never part of the release jar or a Plugin Hub build.
 */
@PluginDescriptor(
	name = "Membership Countdown TEST MODE",
	description = "Developer-only simulator for Membership Countdown's Smart Tracking",
	developerPlugin = true
)
public class MembershipCountdownTestModePlugin extends Plugin
{
	private static final long DAY = 24 * 3600;
	private static final String[] BUTTONS = {
		MembershipCountdownTestModeConfig.ROLLOVER, MembershipCountdownTestModeConfig.SKIP_DAY,
		MembershipCountdownTestModeConfig.ADVANCE_HOUR, MembershipCountdownTestModeConfig.HOP,
		MembershipCountdownTestModeConfig.EXTEND, MembershipCountdownTestModeConfig.CLEAR,
		MembershipCountdownTestModeConfig.START_SCENARIO, MembershipCountdownTestModeConfig.STOP_SCENARIO,
		MembershipCountdownTestModeConfig.ADVANCE_TEN_MINUTES, MembershipCountdownTestModeConfig.RELOG,
		MembershipCountdownTestModeConfig.RUN_LIFECYCLE, MembershipCountdownTestModeConfig.RUN_ALL,
		MembershipCountdownTestModeConfig.STOP_AUTOMATED, MembershipCountdownTestModeConfig.SHOW_REPORT,
		MembershipCountdownTestModeConfig.PREVIEW_UPDATE, MembershipCountdownTestModeConfig.PREVIEW_WELCOME};
	/** Enough for the summary and several failures (five lines each); the client log has the full report. */
	private static final int MAX_REPORT_CHAT_LINES = 40;
	/** The latest completed run's report; preferred over the saved copy, which only serves after a restart. */
	private String latestReport;
	/** What "Run all scenarios" runs; tests swap in a deliberately failing list. */
	java.util.function.Supplier<List<AcceleratedScenario>> allScenarios = AcceleratedScenarios::all;
	private static final Logger log = LoggerFactory.getLogger(MembershipCountdownTestModePlugin.class);

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private ConfigManager configManager;

	@Inject
	private PluginManager pluginManager;

	@Inject
	private MembershipCountdownTestModeConfig config;

	// Simulator state. Only touched on the client thread.
	private AdjustableClock clock;
	private volatile int days;
	private long lastRollover;
	/** Running expiration scenario whose day-count change is still to come, or null. */
	private volatile ExpirationScenario.Plan pendingScenario;
	/** Days scenario G reports after the next simulated relog, or -1. */
	private int relogDays = -1;
	/** Automated run in progress, or null. Client thread only. */
	private AcceleratedRunner runner;
	private long lastRunnerTick;

	@Provides
	MembershipCountdownTestModeConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(MembershipCountdownTestModeConfig.class);
	}

	@Override
	protected void startUp()
	{
		for (String button : BUTTONS)
		{
			configManager.unsetConfiguration(MembershipCountdownTestModeConfig.GROUP, button);
		}
		clientThread.invoke(this::enterIfEnabled);
	}

	@Override
	protected void shutDown()
	{
		clientThread.invoke(() ->
		{
			stopRunner("TEST MODE plugin stopped");
			MembershipCountdownPlugin target = target();
			if (target != null)
			{
				target.exitTestMode();
			}
		});
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		// The main plugin leaves TEST MODE at logout; resume on the next login if still enabled.
		if (event.getGameState() == GameState.LOGGED_IN)
		{
			clientThread.invokeLater(this::enterIfEnabled);
		}
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (!MembershipCountdownTestModeConfig.GROUP.equals(event.getGroup()))
		{
			return;
		}
		String key = event.getKey();
		if (MembershipCountdownTestModeConfig.LAST_REPORT.equals(key))
		{
			if (latestReport != null && !latestReport.equals(event.getNewValue()))
			{
				// Something saved an older copy (e.g. a stale settings field): keep the latest report.
				configManager.setConfiguration(MembershipCountdownTestModeConfig.GROUP,
					MembershipCountdownTestModeConfig.LAST_REPORT, latestReport);
			}
			return;
		}
		if (MembershipCountdownTestModeConfig.ACCELERATED.equals(key) && !"true".equals(event.getNewValue()))
		{
			clientThread.invoke(() -> stopRunner("accelerated testing turned off"));
			return;
		}
		if (MembershipCountdownTestModeConfig.ENABLED.equals(key))
		{
			clientThread.invoke("true".equals(event.getNewValue()) ? this::enterIfEnabled : this::exit);
			return;
		}
		if ("true".equals(event.getNewValue()))
		{
			for (String button : BUTTONS)
			{
				if (button.equals(key))
				{
					clientThread.invoke(() -> press(key));
					configManager.unsetConfiguration(MembershipCountdownTestModeConfig.GROUP, key);
				}
			}
		}
	}

	private void enterIfEnabled()
	{
		MembershipCountdownPlugin target = target();
		if (!config.enabled() || target == null || target.isTestModeActive() || client.getGameState() != GameState.LOGGED_IN)
		{
			if (config.enabled() && target == null)
			{
				chat("enable the Membership Countdown plugin first.");
			}
			return;
		}
		loadState();
		if (target.enterTestMode(clock, () -> days))
		{
			chat("simulating " + days + " days, simulated time " + simulatedTime() + ".");
		}
	}

	private void exit()
	{
		stopRunner("TEST MODE turned off");
		MembershipCountdownPlugin target = target();
		if (target != null)
		{
			target.exitTestMode();
		}
	}

	private void press(String button)
	{
		if (MembershipCountdownTestModeConfig.SHOW_REPORT.equals(button))
		{
			showReport();
			return;
		}
		if (MembershipCountdownTestModeConfig.PREVIEW_UPDATE.equals(button))
		{
			// Formatting only: the same messages as a real update, without the real installed-version record.
			chat("preview: Membership Countdown: " + MembershipCountdownPlugin.updateNotice("1.2.3", true));
			chat("preview: Membership Countdown: " + MembershipCountdownPlugin.updateNotice(null, true));
			return;
		}
		if (MembershipCountdownTestModeConfig.PREVIEW_WELCOME.equals(button))
		{
			// Formatting only: the production lines, without the real installed-version record.
			for (String line : MembershipCountdownPlugin.welcomeLines())
			{
				chat("preview: " + line);
			}
			return;
		}
		if (MembershipCountdownTestModeConfig.STOP_AUTOMATED.equals(button))
		{
			if (!stopRunner("stopped by the user"))
			{
				chat("no automated test is running.");
			}
			return;
		}
		if (runner != null && runner.isRunning())
		{
			chat("an automated test is running; press 'Stop automated testing' first.");
			return;
		}
		pressSimulation(button);
	}

	private void pressSimulation(String button)
	{
		MembershipCountdownPlugin target = target();
		if (target == null || !target.isTestModeActive())
		{
			chat("turn on '1. Enable TEST MODE' first (and be logged in).");
			return;
		}
		long now = clock.instant().getEpochSecond();
		switch (button)
		{
			case MembershipCountdownTestModeConfig.ROLLOVER:
				rolloverAt(nextRollover(now), now);
				chat("rollover simulated: " + days + " days, simulated time " + simulatedTime() + ".");
				break;
			case MembershipCountdownTestModeConfig.HOP:
				// Hop at the rollover moment; the day drop arrives 30 s into the new session, so it must be rejected.
				long hopAt = nextRollover(now);
				clock.advance(Duration.ofSeconds(hopAt - now));
				target.simulateWorldHop();
				rolloverAt(hopAt + 30, hopAt);
				lastRollover = hopAt;
				chat("world hop + day drop 30 s later simulated: " + days + " days (should be rejected).");
				break;
			case MembershipCountdownTestModeConfig.ADVANCE_HOUR:
				clock.advance(Duration.ofHours(1));
				chat("clock +1 h, simulated time " + simulatedTime() + ".");
				break;
			case MembershipCountdownTestModeConfig.SKIP_DAY:
				clock.advance(Duration.ofHours(24).plusMinutes(15));
				chat("clock +24 h 15 min with no day change, simulated time " + simulatedTime() + ".");
				break;
			case MembershipCountdownTestModeConfig.EXTEND:
				days += config.extensionDays();
				chat("extension simulated: " + days + " days.");
				break;
			case MembershipCountdownTestModeConfig.START_SCENARIO:
				startScenario(target, config.expirationScenario());
				break;
			case MembershipCountdownTestModeConfig.STOP_SCENARIO:
				pendingScenario = null;
				relogDays = -1;
				chat("scenario stopped; the simulated state stays as it is.");
				break;
			case MembershipCountdownTestModeConfig.RUN_LIFECYCLE:
				startRunner(target, Collections.singletonList(AcceleratedScenarios.lifecycle()));
				return;
			case MembershipCountdownTestModeConfig.RUN_ALL:
				startRunner(target, allScenarios.get());
				return;
			case MembershipCountdownTestModeConfig.RELOG:
				target.simulateRelog();
				if (relogDays >= 0)
				{
					// As in the real game: the login message first, then the new day count.
					target.simulateGameMessage(ChatMessageType.GAMEMESSAGE, "", ExpirationScenario.LOGIN_MESSAGE);
					days = relogDays;
					relogDays = -1;
				}
				chat("relog simulated: " + days + (days == 1 ? " day." : " days."));
				break;
			case MembershipCountdownTestModeConfig.ADVANCE_TEN_MINUTES:
				clock.advance(Duration.ofMinutes(10));
				chat("clock +10 min, simulated time " + simulatedTime() + ".");
				break;
			case MembershipCountdownTestModeConfig.CLEAR:
				pendingScenario = null;
				relogDays = -1;
				target.clearTestModeData();
				clock = new AdjustableClock(Clock.systemUTC(), 0);
				days = config.startDays();
				lastRollover = 0;
				target.exitTestMode();
				target.enterTestMode(clock, () -> days);
				chat("simulation data cleared, back to " + days + " days.");
				break;
			default:
				return;
		}
		saveState();
		target.scheduleRefresh();
	}

	/**
	 * Membership Expiration Simulation: writes the scenario's simulated data (TEST MODE group only),
	 * restarts TEST MODE on it with a fresh real-time clock, and schedules its game day-count change.
	 */
	private void startScenario(MembershipCountdownPlugin target, ExpirationScenario scenario)
	{
		String profile = configManager.getRSProfileKey();
		if (profile == null)
		{
			chat("log in first.");
			return;
		}
		target.exitTestMode();
		clock = new AdjustableClock(Clock.systemUTC(), 0);
		lastRollover = 0;
		ExpirationScenario.Plan plan = scenario.prepare(
			new AccountMembershipStore(configManager, MembershipCountdownPlugin.TEST_MODE_GROUP), profile,
			clock.instant().getEpochSecond());
		days = plan.days;
		target.enterTestMode(clock, () -> days);
		clock.advance(Duration.ofSeconds(plan.jumpAfterStart));
		pendingScenario = plan.changeAt > 0 || plan.messageAt > 0 ? plan : null;
		relogDays = plan.relogDays;
		chat("scenario " + scenario + ": " + plan.description);
	}

	private void startRunner(MembershipCountdownPlugin target, List<AcceleratedScenario> scenarios)
	{
		String profile = configManager.getRSProfileKey();
		if (!config.acceleratedEnabled())
		{
			chat("turn on 'Enable accelerated testing' first.");
			return;
		}
		if (profile == null)
		{
			chat("log in first.");
			return;
		}
		pendingScenario = null;
		relogDays = -1;
		runner = new AcceleratedRunner(target, configManager, profile);
		if (!runner.start(scenarios, config.simulationSpeed()))
		{
			runner = null;
			chat("could not start the automated test.");
			return;
		}
		lastRunnerTick = System.nanoTime();
		chat("automated test started: " + scenarios.size() + (scenarios.size() == 1 ? " scenario" : " scenarios")
			+ ", speed " + config.simulationSpeed() + ". Simulated data only.");
	}

	/** Moves a running automated test forward; real time between calls sets how far at non-instant speeds. */
	@Schedule(period = 200, unit = ChronoUnit.MILLIS)
	public void runnerTick()
	{
		clientThread.invokeLater(() ->
		{
			if (runner == null || !runner.isRunning())
			{
				return;
			}
			long now = System.nanoTime();
			long elapsedMillis = (now - lastRunnerTick) / 1_000_000;
			lastRunnerTick = now;
			runner.tick(elapsedMillis);
			if (!runner.isRunning())
			{
				finishRun();
			}
		});
	}

	/** @return true when a run was stopped */
	private boolean stopRunner(String reason)
	{
		if (runner == null || !runner.isRunning())
		{
			return false;
		}
		runner.stop(reason);
		finishRun();
		return true;
	}

	/** Saves and announces the report, then gives TEST MODE a clean manual simulation again. */
	private void finishRun()
	{
		TestReport report = runner.getReport();
		runner = null;
		String text = report.format();
		latestReport = text;
		configManager.setConfiguration(MembershipCountdownTestModeConfig.GROUP, MembershipCountdownTestModeConfig.LAST_REPORT, text);
		log.info("[Membership Countdown TEST MODE] {}", text);
		chat("automated test finished - " + report.summaryLine() + ". Press 'Show last test report' for details.");

		clock = new AdjustableClock(Clock.systemUTC(), 0);
		days = config.startDays();
		lastRollover = 0;
		saveState();
		MembershipCountdownPlugin target = target();
		if (target != null && target.isTestModeActive())
		{
			target.restartTestMode(clock, () -> days);
		}
	}

	private void showReport()
	{
		String text = latestReport != null ? latestReport : config.lastReport();
		if (text == null || text.isEmpty())
		{
			chat("no automated test has run yet.");
			return;
		}
		int shown = 0;
		for (String raw : text.split("\n"))
		{
			String line = raw.trim();
			boolean wanted = line.startsWith("Membership Countdown") || line.startsWith("Run") || line.startsWith("Scenarios:")
				|| line.contains(": FAIL") || line.startsWith("Passed checks") || line.startsWith("Failed checks")
				|| line.startsWith("Execution time") || line.startsWith("Note: setting") || line.startsWith("FAIL: ")
				|| line.startsWith("Check: ") || line.startsWith("Expected: ") || line.startsWith("Actual: ")
				|| line.startsWith("Simulated time ") || line.startsWith("... and ");
			if (wanted && shown++ < MAX_REPORT_CHAT_LINES)
			{
				chat(chatSafe(line));
			}
		}
		if (shown > MAX_REPORT_CHAT_LINES)
		{
			chat((shown - MAX_REPORT_CHAT_LINES) + " more report lines are only in the client log.");
		}
		chat("full report: the client log (search for 'Automated Test Report').");
	}

	/**
	 * A report line as plain chat text: tooltip line breaks become " / ", other markup is removed, and '|' becomes
	 * '/', since the game hides a message's text before its first '|'.
	 */
	static String chatSafe(String line)
	{
		return Text.removeTags(line.replace("</br>", " / ").replace("<br>", " / ")).replace('|', '/');
	}

	/** Applies a running scenario's day-count change once its simulated time has come. */
	@Schedule(period = 1, unit = ChronoUnit.SECONDS)
	public void scenarioTick()
	{
		clientThread.invokeLater(() ->
		{
			ExpirationScenario.Plan plan = pendingScenario;
			MembershipCountdownPlugin target = target();
			if (plan == null || clock == null || target == null || !target.isTestModeActive())
			{
				return;
			}
			long now = clock.instant().getEpochSecond();
			if (plan.messageAt > 0)
			{
				if (now >= plan.messageAt)
				{
					// The real game sends the redemption line twice: chat and message box.
					pendingScenario = null;
					target.simulateGameMessage(ChatMessageType.GAMEMESSAGE, "", ExpirationScenario.REDEMPTION_MESSAGE);
					target.simulateGameMessage(ChatMessageType.MESBOX, "", ExpirationScenario.REDEMPTION_MESBOX);
					chat("the simulated game says: You've gained 14 days of membership. Days stay 0 until you relog.");
					target.scheduleRefresh();
				}
				return;
			}
			if (now < plan.changeAt)
			{
				return;
			}
			pendingScenario = null;
			days = plan.changeTo;
			saveState();
			chat("the simulated game now reports " + days + (days == 1 ? " day." : " days."));
			target.scheduleRefresh();
		});
	}

	/** First rollover 3 minutes ahead (past the 2-minute settle time), then the same time each day. */
	private long nextRollover(long now)
	{
		long next = lastRollover == 0 ? now + 180 : lastRollover + DAY;
		while (next <= now)
		{
			next += DAY; // keep the same time of day after skipped days
		}
		return next;
	}

	/** Moves the simulated clock from {@code now} to {@code at} and lowers the simulated days by one. */
	private void rolloverAt(long at, long now)
	{
		clock.advance(Duration.ofSeconds(at - now));
		lastRollover = at;
		days = Math.max(0, days - 1);
	}

	private void loadState()
	{
		long offset = parseLong(configManager.getConfiguration(MembershipCountdownTestModeConfig.GROUP, MembershipCountdownTestModeConfig.STATE_OFFSET), 0);
		days = (int) parseLong(configManager.getConfiguration(MembershipCountdownTestModeConfig.GROUP, MembershipCountdownTestModeConfig.STATE_DAYS), config.startDays());
		lastRollover = parseLong(configManager.getConfiguration(MembershipCountdownTestModeConfig.GROUP, MembershipCountdownTestModeConfig.STATE_LAST_ROLLOVER), 0);
		clock = new AdjustableClock(Clock.systemUTC(), offset);
	}

	private void saveState()
	{
		configManager.setConfiguration(MembershipCountdownTestModeConfig.GROUP, MembershipCountdownTestModeConfig.STATE_OFFSET, Long.toString(clock.getOffsetSeconds()));
		configManager.setConfiguration(MembershipCountdownTestModeConfig.GROUP, MembershipCountdownTestModeConfig.STATE_DAYS, Integer.toString(days));
		configManager.setConfiguration(MembershipCountdownTestModeConfig.GROUP, MembershipCountdownTestModeConfig.STATE_LAST_ROLLOVER, Long.toString(lastRollover));
	}

	private MembershipCountdownPlugin target()
	{
		for (Plugin plugin : pluginManager.getPlugins())
		{
			if (plugin instanceof MembershipCountdownPlugin && pluginManager.isPluginEnabled(plugin))
			{
				return (MembershipCountdownPlugin) plugin;
			}
		}
		return null;
	}

	private String simulatedTime()
	{
		return Instant.ofEpochSecond(clock.instant().getEpochSecond()).toString();
	}

	private void chat(String message)
	{
		if (client.getGameState() == GameState.LOGGED_IN)
		{
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "[TEST MODE] " + message, null);
		}
	}

	private static long parseLong(String value, long fallback)
	{
		try
		{
			return value == null ? fallback : Long.parseLong(value);
		}
		catch (NumberFormatException e)
		{
			return fallback;
		}
	}
}
