package com.membershipcountdown;

import java.util.EnumSet;
import java.util.Set;

/**
 * Which warnings were already sent for one expiration timestamp. Persisted per character as
 * "&lt;expiryEpochSecond&gt;|FLAG,FLAG" so restarts and account switches never repeat a warning.
 * Entering a new expiration resets it.
 */
final class WarningState
{
	enum Warning
	{
		THREE_DAYS(3 * CountdownFormatter.DAY, "3 days"),
		TWENTY_FOUR_HOURS(CountdownFormatter.DAY, "24 hours"),
		ONE_HOUR(CountdownFormatter.HOUR, "1 hour"),
		OUTDATED(0, null),
		LIKELY_EXPIRED(0, null);

		final long thresholdSeconds;
		final String label;

		Warning(long thresholdSeconds, String label)
		{
			this.thresholdSeconds = thresholdSeconds;
			this.label = label;
		}
	}

	private final long expiryEpochSecond;
	private final Set<Warning> sent;

	private WarningState(long expiryEpochSecond, Set<Warning> sent)
	{
		this.expiryEpochSecond = expiryEpochSecond;
		this.sent = sent;
	}

	/** Restores the stored state, or a fresh one if it belongs to a different expiration or is unreadable. */
	static WarningState parse(String stored, long expiryEpochSecond)
	{
		Set<Warning> sent = EnumSet.noneOf(Warning.class);
		if (stored != null)
		{
			String[] parts = stored.split("\\|", 2);
			if (parts.length == 2 && parts[0].equals(Long.toString(expiryEpochSecond)))
			{
				for (String name : parts[1].split(","))
				{
					for (Warning w : Warning.values())
					{
						if (w.name().equals(name))
						{
							sent.add(w);
						}
					}
				}
			}
		}
		return new WarningState(expiryEpochSecond, sent);
	}

	String serialize()
	{
		StringBuilder sb = new StringBuilder().append(expiryEpochSecond).append('|');
		boolean first = true;
		for (Warning w : sent)
		{
			if (!first)
			{
				sb.append(',');
			}
			sb.append(w.name());
			first = false;
		}
		return sb.toString();
	}

	/**
	 * Marks every countdown threshold already crossed as handled and returns the most urgent
	 * newly crossed one that is enabled, or null. Crossing several at once (e.g. entering an
	 * expiration 2 hours away) sends a single notification. Nothing is sent once expired.
	 */
	Warning processCountdown(long remainingSeconds, Set<Warning> enabled)
	{
		Warning toSend = null;
		for (Warning w : new Warning[]{Warning.THREE_DAYS, Warning.TWENTY_FOUR_HOURS, Warning.ONE_HOUR})
		{
			if (remainingSeconds <= w.thresholdSeconds && sent.add(w)
				&& remainingSeconds > 0 && enabled.contains(w))
			{
				toSend = w;
			}
		}
		return toSend;
	}

	/** @return true the first time the outdated warning is marked for this expiration */
	boolean markOutdated()
	{
		return sent.add(Warning.OUTDATED);
	}

	/** @return true the first time the likely-expired warning is marked for this membership period */
	boolean markLikelyExpired()
	{
		return sent.add(Warning.LIKELY_EXPIRED);
	}
}
