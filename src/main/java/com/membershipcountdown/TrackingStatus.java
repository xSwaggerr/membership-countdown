package com.membershipcountdown;

/** Shown as a tooltip on the Account-tab membership line. */
enum TrackingStatus
{
	AUTOMATIC_AVAILABLE("Automatic - Game days available"),
	WAITING_FOR_GAME_DATA("Waiting for game data"),
	SMART_LEARNING("Smart Tracking - Learning"),
	SMART_PROVISIONAL("Smart Tracking - Provisional"),
	SMART_ROLLOVER_OBSERVED("Smart Tracking - Rollover observed"),
	SMART_ESTIMATED("Smart Tracking - Estimated"),
	SMART_INSUFFICIENT_DATA("Smart Tracking - Insufficient data"),
	SMART_LIKELY_EXPIRED("Smart Tracking - Likely expired (estimate passed, game not updated yet)"),
	EXPIRED("Membership expired (confirmed by the game)"),
	MANUAL_CONFIGURED("Manual - Configured"),
	MANUAL_MISSING("Manual - Missing expiration"),
	MANUAL_OUTDATED("Manual - Expiration may be outdated"),
	NO_ACTIVE_MEMBERSHIP("No active membership"),
	MEMBERSHIP_PENDING("Membership activation pending - log out and back in to apply");

	final String label;

	TrackingStatus(String label)
	{
		this.label = label;
	}

	static TrackingStatus forSmart(SmartTracker.Confidence confidence)
	{
		switch (confidence)
		{
			case PROVISIONAL:
				return SMART_PROVISIONAL;
			case ROLLOVER_OBSERVED:
				return SMART_ROLLOVER_OBSERVED;
			case ESTIMATED:
				return SMART_ESTIMATED;
			case INSUFFICIENT_DATA:
				return SMART_INSUFFICIENT_DATA;
			default:
				return SMART_LEARNING;
		}
	}
}
