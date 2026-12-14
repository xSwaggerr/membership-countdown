package com.membershipcountdown;

import java.util.Objects;
import java.util.Set;
import javax.inject.Inject;
import net.runelite.client.config.ConfigManager;

/**
 * Per-character membership data, stored in RuneLite's RuneScape-profile configuration. A profile
 * key identifies one character by account hash (not display name) and world type, so name changes
 * keep the data and different characters never share it. Every call names the profile explicitly,
 * so a write can never land on whichever character happens to be active at that moment.
 */
class AccountMembershipStore
{
	static final String GROUP = MembershipCountdownConfig.GROUP;
	static final String EXPIRY_TIMESTAMP_KEY = "expiryTimestamp";
	static final String LAST_KNOWN_DAYS_KEY = "lastKnownDays";
	/** Manual-mode warnings (V1.0 key, kept for migration). */
	static final String WARNING_STATE_KEY = "warningState";
	/** Day-based warnings for Automatic and Smart modes, separate so switching modes never repeats one. */
	static final String AUTO_WARNING_STATE_KEY = "autoWarningState";
	/** When the current membership period was first seen (reset on extension); keys the day warnings. */
	static final String AUTO_PERIOD_KEY = "autoPeriodStart";
	static final String SMART_TRACKING_KEY = "smartTracking";
	/** When the game confirmed this character's membership ended (epoch seconds); removed on renewal. */
	static final String EXPIRED_AT_KEY = "expiredAt";
	/**
	 * When a settled session showed no membership after an earlier membership period (epoch seconds),
	 * so the next membership days start a new period; removed when they do.
	 */
	static final String INACTIVE_AT_KEY = "inactiveAt";
	/**
	 * "epochSecond,days": the game's Bond redemption message was seen while the character had no
	 * membership. The game only reports the new days after a relog; removed when they are checked.
	 */
	static final String PENDING_ACTIVATION_KEY = "pendingActivation";
	/**
	 * A copy of saved Smart Tracking data this version could not read (corrupt, or a newer format), kept
	 * before anything is saved over it. One value per character; never replaced or deleted by the plugin.
	 */
	static final String SMART_TRACKING_UNREADABLE_KEY = "smartTrackingUnreadable";
	/**
	 * "1" once this character was told its local time zone for Manual mode (since 1.3.0), so it is said only once.
	 * Not a setting: RuneLite's general Reset never touches it.
	 */
	static final String ZONE_HINT_SHOWN_KEY = "manualZoneHintShown";
	/** Keys only the plugin writes; their change events need no reaction. */
	static final Set<String> INTERNAL_KEYS = Set.of(EXPIRY_TIMESTAMP_KEY, LAST_KNOWN_DAYS_KEY, WARNING_STATE_KEY,
		AUTO_WARNING_STATE_KEY, AUTO_PERIOD_KEY, SMART_TRACKING_KEY, EXPIRED_AT_KEY, INACTIVE_AT_KEY,
		PENDING_ACTIVATION_KEY, SMART_TRACKING_UNREADABLE_KEY, ZONE_HINT_SHOWN_KEY);

	private final ConfigManager configManager;
	/** Config group holding the data: the real one, or the separate TEST MODE group. */
	private final String group;

	@Inject
	AccountMembershipStore(ConfigManager configManager)
	{
		this(configManager, GROUP);
	}

	AccountMembershipStore(ConfigManager configManager, String group)
	{
		this.configManager = configManager;
		this.group = group;
	}

	/** True for the separate TEST MODE data, never the real per-character data. */
	boolean isSimulated()
	{
		return !GROUP.equals(group);
	}

	/** Saved value, never null; missing values fall back to {@link #defaultInput}. */
	String getInput(String profileKey, String key)
	{
		String value = configManager.getConfiguration(group, profileKey, key);
		if (value == null || value.trim().isEmpty())
		{
			return defaultInput(key);
		}
		return value.trim();
	}

	/** What an input field shows when nothing is saved (also used when no character is logged in). */
	static String defaultInput(String key)
	{
		switch (key)
		{
			case MembershipCountdownConfig.TIME_ZONE_KEY:
				return MembershipCountdownConfig.DEFAULT_TIME_ZONE;
			case MembershipCountdownConfig.TRACKING_MODE_KEY:
				return TrackingMode.AUTOMATIC.name();
			default:
				return "";
		}
	}

	/** Saves one input field for the character; returns false if nothing changed. */
	boolean setInput(String profileKey, String key, String value)
	{
		Objects.requireNonNull(profileKey, "profileKey");
		String normalized = value == null ? "" : value.trim();
		if (normalized.equals(getInput(profileKey, key)))
		{
			return false;
		}
		set(profileKey, key, normalized);
		return true;
	}

	String get(String profileKey, String key)
	{
		return configManager.getConfiguration(group, profileKey, key);
	}

	/** Writes only when the value changes; null or empty removes the key. */
	void set(String profileKey, String key, String value)
	{
		Objects.requireNonNull(profileKey, "profileKey");
		if (Objects.equals(emptyToNull(value), emptyToNull(get(profileKey, key))))
		{
			return;
		}
		if (emptyToNull(value) == null)
		{
			configManager.unsetConfiguration(group, profileKey, key);
		}
		else
		{
			configManager.setConfiguration(group, profileKey, key, value);
		}
	}

	private static String emptyToNull(String value)
	{
		return value == null || value.isEmpty() ? null : value;
	}
}
