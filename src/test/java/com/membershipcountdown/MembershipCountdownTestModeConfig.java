package com.membershipcountdown;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;

/** Developer-only TEST MODE controls. Test sources only: never part of the release jar. */
@ConfigGroup(MembershipCountdownTestModeConfig.GROUP)
public interface MembershipCountdownTestModeConfig extends Config
{
	String GROUP = "membershipcountdowntestmode";
	String ENABLED = "enabled";
	String ROLLOVER = "simulateRollover";
	String SKIP_DAY = "skipDay";
	String ADVANCE_HOUR = "advanceHour";
	String HOP = "simulateHop";
	String EXTEND = "simulateExtension";
	String CLEAR = "clearData";
	String START_SCENARIO = "startScenario";
	String STOP_SCENARIO = "stopScenario";
	String ADVANCE_TEN_MINUTES = "advanceTenMinutes";
	// Simulator state, kept so a RuneLite restart continues the same simulation.
	String STATE_OFFSET = "stateClockOffset";
	String STATE_DAYS = "stateDays";
	String STATE_LAST_ROLLOVER = "stateLastRollover";

	@ConfigItem(keyName = ENABLED, name = "1. Enable TEST MODE",
		description = "Account tab shows SIMULATED days (labelled TEST MODE) for the logged-in character. "
			+ "Real game data and real saved observations are not touched.",
		position = 0)
	default boolean enabled()
	{
		return false;
	}

	@Range(min = 1, max = 400)
	@ConfigItem(keyName = "startDays", name = "Starting simulated days",
		description = "Simulated days when TEST MODE starts with no saved simulation", position = 1)
	default int startDays()
	{
		return 14;
	}

	@ConfigItem(keyName = ROLLOVER, name = "2. Simulate daily rollover",
		description = "Jumps the simulated clock to the next rollover (first one: 3 minutes ahead, then exactly "
			+ "24 h after the previous one) and lowers the simulated days by 1. Unticks itself.",
		position = 2)
	default boolean simulateRollover()
	{
		return false;
	}

	@ConfigItem(keyName = ADVANCE_HOUR, name = "Advance clock 1 hour",
		description = "Moves the simulated clock forward 1 hour without a day change. Unticks itself.", position = 3)
	default boolean advanceHour()
	{
		return false;
	}

	@ConfigItem(keyName = SKIP_DAY, name = "Skip a day (missed rollover)",
		description = "Moves the simulated clock forward 24 h 15 min WITHOUT a day change, so Smart Tracking "
			+ "should report Insufficient data. Unticks itself.", position = 4)
	default boolean skipDay()
	{
		return false;
	}

	@ConfigItem(keyName = HOP, name = "Rollover right after a world hop",
		description = "Simulates a world hop at the next rollover time and the day drop 30 s later; Smart Tracking "
			+ "must reject it (too soon after the session started). Unticks itself.",
		position = 5)
	default boolean simulateHop()
	{
		return false;
	}

	@Range(min = 1, max = 400)
	@ConfigItem(keyName = "extensionDays", name = "Extension size (days)",
		description = "Days added by 'Simulate extension'", position = 6)
	default int extensionDays()
	{
		return 14;
	}

	@ConfigItem(keyName = EXTEND, name = "Simulate extension",
		description = "Adds the extension size to the simulated days. Unticks itself.", position = 7)
	default boolean simulateExtension()
	{
		return false;
	}

	@ConfigSection(name = "Membership Expiration Simulation", description = "Scripted expiry scenarios on the real plugin logic",
		position = 20)
	String expirationSection = "expirationSection";

	@ConfigItem(keyName = "expirationScenario", name = "Scenario",
		description = "Which expiry scenario 'Start scenario' prepares", section = expirationSection, position = 0)
	default ExpirationScenario expirationScenario()
	{
		return ExpirationScenario.A_DELAYED_EXPIRY;
	}

	@ConfigItem(keyName = START_SCENARIO, name = "Start scenario",
		description = "Replaces this character's SIMULATED data with the scenario's and runs it in real time. "
			+ "Needs TEST MODE on. Unticks itself.", section = expirationSection, position = 1)
	default boolean startScenario()
	{
		return false;
	}

	@ConfigItem(keyName = ADVANCE_TEN_MINUTES, name = "Advance clock 10 minutes",
		description = "Skips 10 simulated minutes (e.g. the grace period in scenario C). Unticks itself.",
		section = expirationSection, position = 2)
	default boolean advanceTenMinutes()
	{
		return false;
	}

	@ConfigItem(keyName = STOP_SCENARIO, name = "Stop scenario",
		description = "Cancels the scenario's pending day change; the simulated state stays. Unticks itself.",
		section = expirationSection, position = 3)
	default boolean stopScenario()
	{
		return false;
	}

	@ConfigItem(keyName = CLEAR, name = "Clear simulation data",
		description = "Deletes this character's simulated observations and restarts the simulation at the "
			+ "starting days. Real data is not touched. Unticks itself.", position = 8)
	default boolean clearData()
	{
		return false;
	}
}
