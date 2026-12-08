package com.membershipcountdown;

/**
 * Formats the remaining membership time and picks its warning color.
 */
final class CountdownFormatter
{
	static final String EXPIRED_TEXT = "Membership expired";
	static final String PREFIX = "Membership: ";

	static final long MINUTE = 60;
	static final long HOUR = 60 * MINUTE;
	static final long DAY = 24 * HOUR;

	static final String YELLOW = "ffff00";
	static final String RED = "ff0000";

	private CountdownFormatter()
	{
	}

	/** "84d 12h 36m 52s", or "84d 12h 36m" without seconds. Negative input is treated as zero. */
	static String formatDuration(long remainingSeconds, boolean showSeconds)
	{
		long s = Math.max(0, remainingSeconds);
		String text = (s / DAY) + "d " + (s % DAY / HOUR) + "h " + (s % HOUR / MINUTE) + "m";
		return showSeconds ? text + " " + (s % MINUTE) + "s" : text;
	}

	/** Hex color for the remaining time, or null to keep the original OSRS text color. */
	static String colorFor(long remainingSeconds)
	{
		if (remainingSeconds < DAY)
		{
			return RED;
		}
		if (remainingSeconds <= 3 * DAY)
		{
			return YELLOW;
		}
		return null;
	}

	/** Above this the game itself shows "99999+ days left", which is left untouched. */
	static final int MAX_DISPLAY_DAYS = 99999;

	/** Whole-day line from game data, e.g. "Membership: 84 days left". No time of day is invented. */
	static String dayLine(int days, boolean dynamicColors)
	{
		String text = days == 1 ? "1 day left" : days + " days left";
		// Whole days can't tell "under 24h" apart from "just over"; 1 day is the most urgent we can claim.
		String color = !dynamicColors ? null : days <= 1 ? RED : days <= 3 ? YELLOW : null;
		return PREFIX + (color == null ? text : "<col=" + color + ">" + text + "</col>");
	}

	/** Smart Tracking estimate: "Membership: ~83d 12h 36m". */
	static String estimatedLine(long remainingSeconds, boolean dynamicColors, boolean showMinutes)
	{
		return estimatedLine(remainingSeconds, dynamicColors, showMinutes, false);
	}

	/**
	 * Smart Tracking estimate, optionally with seconds: "Membership: ~83d 12h 36m 52s". The "~" always
	 * stays: seconds are display precision only, the estimate itself is not accurate to the second.
	 */
	static String estimatedLine(long remainingSeconds, boolean dynamicColors, boolean showMinutes, boolean showSeconds)
	{
		long s = Math.max(0, remainingSeconds);
		String text = "~" + (s / DAY) + "d " + (s % DAY / HOUR) + "h" + (showMinutes ? " " + (s % HOUR / MINUTE) + "m" : "")
			+ (showMinutes && showSeconds ? " " + (s % MINUTE) + "s" : "");
		String color = dynamicColors ? colorFor(s) : null;
		return PREFIX + (color == null ? text : "<col=" + color + ">" + text + "</col>");
	}

	/** Smart Tracking estimate has passed but the game has not confirmed the end yet. */
	static String likelyExpiredLine(boolean dynamicColors)
	{
		return PREFIX + (dynamicColors ? "<col=" + RED + ">Likely expired</col>" : "Likely expired");
	}

	/** The game confirmed the end (day count dropped to 0). */
	static String expiredLine(boolean dynamicColors)
	{
		return PREFIX + (dynamicColors ? "<col=" + RED + ">Expired</col>" : "Expired");
	}

	/** The full membership line, e.g. "Membership: &lt;col=ffff00&gt;2d 1h 0m 0s&lt;/col&gt;". */
	static String membershipLine(long remainingSeconds, boolean showSeconds, boolean dynamicColors)
	{
		String color = dynamicColors ? colorFor(remainingSeconds) : null;
		if (remainingSeconds <= 0)
		{
			return color == null ? EXPIRED_TEXT : "<col=" + color + ">" + EXPIRED_TEXT + "</col>";
		}
		String duration = formatDuration(remainingSeconds, showSeconds);
		return PREFIX + (color == null ? duration : "<col=" + color + ">" + duration + "</col>");
	}
}
