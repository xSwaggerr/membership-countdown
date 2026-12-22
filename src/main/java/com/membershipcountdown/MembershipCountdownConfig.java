package com.membershipcountdown;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;

@ConfigGroup(MembershipCountdownConfig.GROUP)
public interface MembershipCountdownConfig extends Config
{
	String GROUP = "membershipcountdown";
	/**
	 * The installed plugin version: the single source for every version shown at runtime. A compile-time constant,
	 * so it works with the Plugin Hub's standard build; a test keeps build.gradle's version equal to it.
	 */
	String VERSION = "1.3.1";

	String TRACKING_MODE_KEY = "trackingMode";
	String EXPIRY_DATE_KEY = "expiryDate";
	String EXPIRY_TIME_KEY = "expiryTime";
	String TIME_ZONE_KEY = "timeZone";
	String RESET_SMART_KEY = "resetSmartTracking";
	String OPEN_GITHUB_KEY = "openGitHubPage";
	String REPORT_BUG_KEY = "reportBug";
	String NOTIFY_PLUGIN_UPDATE_KEY = "notifyPluginUpdate";
	/**
	 * Internal, not a setting: the last plugin version that ran in this RuneLite settings profile. Not a ConfigItem,
	 * so RuneLite's general Reset never touches it. Holds a version number only.
	 */
	String INSTALLED_VERSION_KEY = "installedVersion";
	String DEFAULT_TIME_ZONE = "UTC";

	@ConfigSection(
		name = "Membership Tracking",
		description = "Saved separately for each logged-in OSRS character. Log in before editing.",
		position = 0
	)
	String membershipSection = "membershipSection";

	@ConfigSection(
		name = "Manual Settings",
		description = "Used when Tracking mode is Manual. The expiration date, time and time zone are saved "
			+ "separately for each logged-in OSRS character. Log in before editing.",
		position = 1
	)
	String manualSection = "manualSection";

	@ConfigSection(
		name = "Smart Tracking",
		description = "Learns when the game's membership day counter ticks down to estimate the expiration",
		position = 2
	)
	String smartSection = "smartSection";

	@ConfigSection(
		name = "Appearance",
		description = "How membership is shown in the Account tab",
		position = 3
	)
	String displaySection = "displaySection";

	@ConfigSection(
		name = "Notifications",
		description = "Membership warnings",
		position = 4
	)
	String notificationSection = "notificationSection";

	@ConfigSection(
		name = "Advanced",
		description = "Rarely needed actions that change this character's stored tracking data",
		position = 5,
		closedByDefault = true
	)
	String advancedSection = "advancedSection";

	@ConfigSection(
		name = "Information \u2013 v" + VERSION,
		description = "Installed version, project page and bug reports",
		position = 6,
		closedByDefault = true
	)
	String informationSection = "informationSection";

	// The four per-character fields (tracking mode and the three Manual inputs) mirror the logged-in
	// character's saved values, whatever section shows them. The plugin copies edits into that
	// character's RuneScape-profile config and refills these fields whenever the active character changes.

	@ConfigItem(
		keyName = TRACKING_MODE_KEY,
		name = "Tracking mode",
		description = "Automatic: whole game days.<br>"
			+ "Manual: countdown to your entered expiration.<br>"
			+ "Smart: learned estimate (~), not an exact time.<br>"
			+ "Saved separately for each character.",
		section = membershipSection,
		position = 0
	)
	default TrackingMode trackingMode()
	{
		return TrackingMode.AUTOMATIC;
	}

	@ConfigItem(
		keyName = EXPIRY_DATE_KEY,
		name = "Expiration date",
		description = "Format YYYY-MM-DD, for example 2027-02-17.",
		section = manualSection,
		position = 0
	)
	default String expiryDate()
	{
		return "";
	}

	@ConfigItem(
		keyName = EXPIRY_TIME_KEY,
		name = "Expiration time",
		description = "Required. 24-hour HH:mm or HH:mm:ss, for example 18:30 or 18:30:00.",
		section = manualSection,
		position = 1
	)
	default String expiryTime()
	{
		return "";
	}

	@ConfigItem(
		keyName = TIME_ZONE_KEY,
		name = "Time zone",
		description = "UTC, a region such as Europe/Helsinki, or an offset such as +02:00.",
		section = manualSection,
		position = 2
	)
	default String timeZone()
	{
		return DEFAULT_TIME_ZONE;
	}

	@ConfigItem(
		keyName = RESET_SMART_KEY,
		name = "Reset learned observations",
		description = "Deletes the logged-in character's learned day changes and Bond activation data.<br>"
			+ "Shows whole days until it learns again. Unticks itself.",
		section = advancedSection,
		position = 0,
		warning = "Reset learned observations for the logged-in character?\n\n"
			+ "This deletes its learned membership day changes and Bond activation data.\n"
			+ "Smart Tracking shows whole days until it learns again.\n"
			+ "This cannot be undone."
	)
	default boolean resetSmartTracking()
	{
		return false;
	}

	@ConfigItem(
		keyName = "showSeconds",
		name = "Seconds (Manual)",
		description = "Shows seconds in the Manual countdown if the line fits.",
		section = displaySection,
		position = 1
	)
	default boolean showSeconds()
	{
		return true;
	}

	@ConfigItem(
		keyName = "showSmartSeconds",
		name = "Seconds (Smart)",
		description = "Shows seconds in Smart estimates without improving their accuracy.",
		section = displaySection,
		position = 2
	)
	default boolean showSmartSeconds()
	{
		return false;
	}

	@ConfigItem(
		keyName = "membershipLayout",
		name = "Display layout",
		description = "One line, or 'Membership:' above the time.<br>"
			+ "Two lines fall back to one if they don't fit.",
		section = displaySection,
		position = 0
	)
	default MembershipLayout membershipLayout()
	{
		return MembershipLayout.SINGLE_LINE;
	}

	@ConfigItem(
		keyName = "dynamicColors",
		name = "Dynamic colors",
		description = "Yellow at 3 days or less; red under 24 hours (or 1 game day)<br>"
			+ "and when expired or likely expired.",
		section = displaySection,
		position = 3
	)
	default boolean dynamicColors()
	{
		return true;
	}

	@ConfigItem(
		keyName = "showEstimate",
		name = "Show estimated countdown",
		description = "Shows the Smart estimate (~). Off shows whole game days<br>"
			+ "and disables Likely expired. Learned data is kept.",
		section = smartSection,
		position = 0
	)
	default boolean showEstimate()
	{
		return true;
	}

	@ConfigItem(
		keyName = "validateMembership",
		name = "Check against game days",
		description = "Shows the game's membership text instead of your countdown<br>"
			+ "if your expiration clearly conflicts with the game's days.",
		section = manualSection,
		position = 3
	)
	default boolean validateMembership()
	{
		return true;
	}

	@ConfigItem(
		keyName = "warningsEnabled",
		name = "Enable notifications",
		description = "Master switch for all notifications below.",
		section = notificationSection,
		position = 0
	)
	default boolean warningsEnabled()
	{
		return true;
	}

	@ConfigItem(
		keyName = "notifyThreeDays",
		name = "3 days remaining",
		description = "Once at 3 days left: by your Manual expiration,<br>"
			+ "or by the game's days in Automatic and Smart.",
		section = notificationSection,
		position = 1
	)
	default boolean notifyThreeDays()
	{
		return true;
	}

	@ConfigItem(
		keyName = "notifyTwentyFourHours",
		name = "1 day remaining",
		description = "Manual: once at 24 hours left.<br>"
			+ "Automatic and Smart: once when the game reports 1 day (not exact).",
		section = notificationSection,
		position = 2
	)
	default boolean notifyTwentyFourHours()
	{
		return true;
	}

	@ConfigItem(
		keyName = "notifyOneHour",
		name = "1 hour left (Manual)",
		description = "Once at 1 hour before your entered expiration.",
		section = notificationSection,
		position = 3
	)
	default boolean notifyOneHour()
	{
		return true;
	}

	@ConfigItem(
		keyName = "notifyExtension",
		name = "Membership extended",
		description = "Each time the game's membership days go up, including a renewal.",
		section = notificationSection,
		position = 4
	)
	default boolean notifyExtension()
	{
		return true;
	}

	@ConfigItem(
		keyName = "notifyOutdated",
		name = "Manual data mismatch",
		description = "Once when the game's days conflict with your Manual expiration.<br>"
			+ "Requires Check against game days.",
		section = notificationSection,
		position = 5
	)
	default boolean notifyOutdated()
	{
		return true;
	}

	@ConfigItem(
		keyName = "notifyLikelyExpired",
		name = "Likely expired (Smart)",
		description = "Once when an Estimated countdown passes while the game still reports days.<br>"
			+ "Not a confirmed expiry. Requires Show estimated countdown.",
		section = notificationSection,
		position = 6
	)
	default boolean notifyLikelyExpired()
	{
		return true;
	}

	@ConfigItem(
		keyName = NOTIFY_PLUGIN_UPDATE_KEY,
		name = "Plugin update notification",
		description = "Shows a chat message once when the plugin is updated.",
		section = notificationSection,
		position = 7
	)
	default boolean notifyPluginUpdate()
	{
		return true;
	}

	@ConfigItem(
		keyName = OPEN_GITHUB_KEY,
		name = "Open GitHub page",
		description = "Opens the Membership Countdown GitHub repository.",
		section = informationSection,
		position = 0
	)
	default boolean openGitHubPage()
	{
		return false;
	}

	@ConfigItem(
		keyName = REPORT_BUG_KEY,
		name = "Report a bug",
		description = "Opens GitHub Issues and shows a privacy-safe diagnostic summary in chat.<br>"
			+ "Nothing is sent automatically.",
		section = informationSection,
		position = 1
	)
	default boolean reportBug()
	{
		return false;
	}
}
