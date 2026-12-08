package com.membershipcountdown;

public enum TrackingMode
{
	AUTOMATIC("Automatic"),
	SMART("Smart Tracking"),
	MANUAL("Manual");

	private final String label;

	TrackingMode(String label)
	{
		this.label = label;
	}

	@Override
	public String toString()
	{
		return label;
	}

	/**
	 * The character's mode. A character with no stored mode is either a V1.0 user (any manual
	 * input saved: keep Manual so nothing they entered is ignored) or new (Automatic).
	 */
	static TrackingMode resolve(String stored, String manualDate, String manualTime)
	{
		if (stored != null)
		{
			for (TrackingMode mode : values())
			{
				if (mode.name().equals(stored))
				{
					return mode;
				}
			}
		}
		boolean hasManualInput = !isBlank(manualDate) || !isBlank(manualTime);
		return hasManualInput ? MANUAL : AUTOMATIC;
	}

	private static boolean isBlank(String value)
	{
		return value == null || value.trim().isEmpty();
	}
}
