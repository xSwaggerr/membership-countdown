package com.membershipcountdown;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;

@ConfigGroup(MembershipCountdownConfig.GROUP)
public interface MembershipCountdownConfig extends Config
{
	String GROUP = "membershipcountdown";

	String TRACKING_MODE_KEY = "trackingMode";
	String EXPIRY_DATE_KEY = "expiryDate";
	String EXPIRY_TIME_KEY = "expiryTime";
	String TIME_ZONE_KEY = "timeZone";
	String RESET_SMART_KEY = "resetSmartTracking";
	String DEFAULT_TIME_ZONE = "UTC";

	@ConfigSection(
		name = "Membership (per character)",
		description = "Saved separately for each logged-in OSRS character. Log in before editing.",
		position = 0
	)
	String membershipSection = "membershipSection";

	@ConfigSection(
		name = "Smart Tracking",
		description = "Learns when the game's membership day counter ticks down to estimate the expiration",
		position = 1
	)
	String smartSection = "smartSection";

	@ConfigSection(
		name = "Display",
		description = "How membership is shown in the Account tab",
		position = 2
	)
	String displaySection = "displaySection";

	@ConfigSection(
		name = "Notifications",
		description = "Membership warnings",
		position = 3
	)
	String notificationSection = "notificationSection";

	// The four per-character fields below mirror the logged-in character's saved values. The
	// plugin copies edits into that character's RuneScape-profile config and refills these fields
	// whenever the active character changes.

	@ConfigItem(
		keyName = TRACKING_MODE_KEY,
		name = "Tracking mode",
		description = "Automatic: the game's remaining days (works with Bonds). "
			+ "Smart Tracking: an estimate (~) learned from watching the day counter. "
			+ "Manual: countdown to the date and time you enter below.",
		section = membershipSection,
		position = 0
	)
	default TrackingMode trackingMode()
	{
		return TrackingMode.AUTOMATIC;
	}

	@ConfigItem(
		keyName = EXPIRY_DATE_KEY,
		name = "Expiration date (Manual)",
		description = "Manual mode only. Membership expiration date as YYYY-MM-DD, e.g. 2027-02-17.",
		section = membershipSection,
		position = 1
	)
	default String expiryDate()
	{
		return "";
	}

	@ConfigItem(
		keyName = EXPIRY_TIME_KEY,
		name = "Expiration time (Manual)",
		description = "Manual mode only. 24-hour HH:mm:ss, e.g. 18:30:00. "
			+ "Required: the countdown is never shown without an exact time.",
		section = membershipSection,
		position = 2
	)
	default String expiryTime()
	{
		return "";
	}

	@ConfigItem(
		keyName = TIME_ZONE_KEY,
		name = "Time zone (Manual)",
		description = "Manual mode only. UTC (default), a region ID such as Europe/London "
			+ "(daylight saving handled), or a fixed offset such as +02:00.",
		section = membershipSection,
		position = 3
	)
	default String timeZone()
	{
		return DEFAULT_TIME_ZONE;
	}

	@ConfigItem(
		keyName = RESET_SMART_KEY,
		name = "Reset learned observations",
		description = "Tick to delete this character's Smart Tracking observations. Unticks itself.",
		section = smartSection,
		position = 0
	)
	default boolean resetSmartTracking()
	{
		return false;
	}

	@ConfigItem(
		keyName = "showSeconds",
		name = "Show seconds (Manual)",
		description = "Show seconds in the Manual countdown. Estimates never show seconds.",
		section = displaySection,
		position = 0
	)
	default boolean showSeconds()
	{
		return true;
	}

	@ConfigItem(
		keyName = "showSmartSeconds",
		name = "Show seconds (Smart Tracking)",
		description = "Add seconds to the Smart Tracking estimate, e.g. ~10d 19h 34m 28s. Display precision only: "
			+ "the estimate is still approximate (the ~ stays). Falls back to minutes if the line is too wide.",
		section = displaySection,
		position = 1
	)
	default boolean showSmartSeconds()
	{
		return false;
	}

	@ConfigItem(
		keyName = "membershipLayout",
		name = "Membership layout",
		description = "Single line: 'Membership: ~10d 19h 34m'. Two lines: 'Membership:' above the time, both centred. "
			+ "Two lines use tighter line spacing to stay above the Open Store button; if they don't fit, one line is shown.",
		section = displaySection,
		position = 5
	)
	default MembershipLayout membershipLayout()
	{
		return MembershipLayout.SINGLE_LINE;
	}

	@ConfigItem(
		keyName = "dynamicColors",
		name = "Dynamic colors",
		description = "Yellow at 3 days or less, red under 24 hours (or 1 day) and when expired. "
			+ "Off keeps the original text color.",
		section = displaySection,
		position = 2
	)
	default boolean dynamicColors()
	{
		return true;
	}

	@ConfigItem(
		keyName = "showEstimate",
		name = "Show Smart estimate (~)",
		description = "In Smart Tracking mode, show the estimated ~d h m countdown once enough "
			+ "observations agree. Off always shows the game's whole days.",
		section = displaySection,
		position = 3
	)
	default boolean showEstimate()
	{
		return true;
	}

	@ConfigItem(
		keyName = "validateMembership",
		name = "Validate manual expiration",
		description = "Manual mode: compare your entry with the game's remaining days and show the "
			+ "original text if they disagree",
		section = displaySection,
		position = 4
	)
	default boolean validateMembership()
	{
		return true;
	}

	@ConfigItem(
		keyName = "warningsEnabled",
		name = "Enable membership warnings",
		description = "Master switch for all membership notifications",
		section = notificationSection,
		position = 0
	)
	default boolean warningsEnabled()
	{
		return true;
	}

	@ConfigItem(
		keyName = "notifyThreeDays",
		name = "Notify at 3 days",
		description = "Notify once when 3 days of membership remain",
		section = notificationSection,
		position = 1
	)
	default boolean notifyThreeDays()
	{
		return true;
	}

	@ConfigItem(
		keyName = "notifyTwentyFourHours",
		name = "Notify at 24 hours / 1 day",
		description = "Notify once when 24 hours remain (Manual) or the game reports 1 day left (Automatic/Smart)",
		section = notificationSection,
		position = 2
	)
	default boolean notifyTwentyFourHours()
	{
		return true;
	}

	@ConfigItem(
		keyName = "notifyOneHour",
		name = "Notify at 1 hour (Manual)",
		description = "Manual mode only: whole-day game data can't support an exact 1-hour warning",
		section = notificationSection,
		position = 3
	)
	default boolean notifyOneHour()
	{
		return true;
	}

	@ConfigItem(
		keyName = "notifyExtension",
		name = "Notify when membership is extended",
		description = "Notify once when the game's remaining days go up (Bond, subscription or other)",
		section = notificationSection,
		position = 4
	)
	default boolean notifyExtension()
	{
		return true;
	}

	@ConfigItem(
		keyName = "notifyOutdated",
		name = "Notify when manual info may be outdated",
		description = "Notify once when the game's remaining days disagree with your manual expiration",
		section = notificationSection,
		position = 5
	)
	default boolean notifyOutdated()
	{
		return true;
	}

	@ConfigItem(
		keyName = "notifyLikelyExpired",
		name = "Notify when membership likely expired",
		description = "Smart Tracking: notify once when the estimated expiration passes, before the game confirms it",
		section = notificationSection,
		position = 6
	)
	default boolean notifyLikelyExpired()
	{
		return true;
	}
}
