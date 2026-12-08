package com.membershipcountdown;

import java.util.ArrayList;
import java.util.List;

/**
 * Observation-based tracking of when the game's membership day counter
 * (varp 1780, whole days) ticks down.
 *
 * <p>Calculation model (an unverified hypothesis, never presented as exact):
 * <ol>
 * <li>The counter drops by one at the same time of day, every day, for this character.</li>
 * <li>Membership ends at the rollover where the counter would go from 1 to 0.</li>
 * </ol>
 * Then remaining = (next predicted rollover - now) + (days - 1) * 24h.
 *
 * <p>A drop only counts as a rollover observation ("accepted") if it was seen live: the previous
 * value was observed earlier in the same uninterrupted session, the drop is exactly one day, and
 * the session has been settled for {@link #SETTLE_SECONDS}. Drops noticed at login, after a world
 * hop or after a reconnect are recorded but rejected, because their real time is unknown.
 */
final class SmartTracker
{
	enum Confidence
	{
		/** No accepted rollover yet. */
		LEARNING,
		/** One accepted rollover: time of day known, model not yet confirmed. */
		ROLLOVER_OBSERVED,
		/** Two or more accepted rollovers at a consistent time of day, no contradiction. */
		ESTIMATED,
		/** Rollovers disagree, or a predicted rollover did not happen. */
		INSUFFICIENT_DATA
	}

	enum Change
	{
		/** Either value unknown (zero or missing). */
		UNKNOWN,
		NONE,
		EXTENSION,
		DECREASE
	}

	static final long DAY = CountdownFormatter.DAY;
	static final long SETTLE_SECONDS = 120;
	/** Max time-of-day difference between rollovers that still count as consistent. */
	static final long CONSISTENCY_TOLERANCE_SECONDS = 5 * 60;
	/** How long past a predicted rollover a missing drop is tolerated before it counts as a contradiction. */
	static final long CONTRADICTION_GRACE_SECONDS = 10 * 60;
	static final int MAX_OBSERVATIONS = 10;
	/** Returned by {@link #estimateRemainingSeconds} when there is no usable estimate. */
	static final long NO_ESTIMATE = Long.MIN_VALUE;

	static final String CONTEXT_SESSION = "SESSION";

	static final class Observation
	{
		final int previousDays;
		final int newDays;
		final long epochSecond;
		final boolean continuous;
		/** SESSION when seen live; otherwise what interrupted observation: LOGIN, HOP or RECONNECT. */
		final String context;
		final boolean accepted;
		/** Why it was rejected; not persisted. */
		final String rejectReason;

		Observation(int previousDays, int newDays, long epochSecond, boolean continuous, String context, boolean accepted, String rejectReason)
		{
			this.previousDays = previousDays;
			this.newDays = newDays;
			this.epochSecond = epochSecond;
			this.continuous = continuous;
			this.context = context;
			this.accepted = accepted;
			this.rejectReason = rejectReason;
		}
	}

	private final List<Observation> observations = new ArrayList<>();
	private boolean contradicted;

	static Change classify(int previousDays, int newDays)
	{
		if (previousDays <= 0 || newDays <= 0)
		{
			return Change.UNKNOWN;
		}
		if (newDays == previousDays)
		{
			return Change.NONE;
		}
		return newDays > previousDays ? Change.EXTENSION : Change.DECREASE;
	}

	/** Records a decrease and decides whether it is a precise rollover observation. */
	Observation recordDecrease(int previousDays, int newDays, long epochSecond, boolean continuous,
		long secondsSinceSessionStart, String context)
	{
		String reason = null;
		if (previousDays - newDays != 1)
		{
			reason = "dropped by " + (previousDays - newDays) + " days at once";
		}
		else if (!continuous)
		{
			reason = "not seen live (after " + context + ")";
		}
		else if (secondsSinceSessionStart < SETTLE_SECONDS)
		{
			reason = "only " + secondsSinceSessionStart + "s after the session started";
		}
		Observation observation = new Observation(previousDays, newDays, epochSecond, continuous,
			continuous ? CONTEXT_SESSION : context, reason == null, reason);
		observations.add(observation);
		while (observations.size() > MAX_OBSERVATIONS)
		{
			// Drop the oldest rejected entry first, so routine logins never push out accepted rollovers.
			int index = 0;
			for (int i = 0; i < observations.size(); i++)
			{
				if (!observations.get(i).accepted)
				{
					index = i;
					break;
				}
			}
			observations.remove(index);
		}
		return observation;
	}

	/** Forgets everything, e.g. after a membership extension or a user reset. */
	void reset()
	{
		observations.clear();
		contradicted = false;
	}

	List<Observation> getObservations()
	{
		return observations;
	}

	int acceptedCount()
	{
		int count = 0;
		for (Observation o : observations)
		{
			if (o.accepted)
			{
				count++;
			}
		}
		return count;
	}

	Confidence confidence()
	{
		Observation latest = latestAccepted();
		if (latest == null)
		{
			return contradicted ? Confidence.INSUFFICIENT_DATA : Confidence.LEARNING;
		}
		if (contradicted)
		{
			return Confidence.INSUFFICIENT_DATA;
		}
		for (Observation o : observations)
		{
			if (o.accepted && timeOfDayDistance(o.epochSecond, latest.epochSecond) > CONSISTENCY_TOLERANCE_SECONDS)
			{
				return Confidence.INSUFFICIENT_DATA;
			}
		}
		return acceptedCount() >= 2 ? Confidence.ESTIMATED : Confidence.ROLLOVER_OBSERVED;
	}

	/**
	 * Estimated end of membership: the latest accepted rollover plus the days the game reported right
	 * after it. A fixed timestamp, so a counter that updates a little late cannot push it a day
	 * further (fixed in V1.1.4). -1 when the model is not supported by observations.
	 */
	long estimatedExpiry()
	{
		if (confidence() != Confidence.ESTIMATED)
		{
			return -1;
		}
		Observation latest = latestAccepted();
		return latest.epochSecond + latest.newDays * DAY;
	}

	/**
	 * Estimated seconds until {@link #estimatedExpiry()}; zero or negative once it has passed.
	 * {@link #NO_ESTIMATE} when there is no estimate, or when the game's current day count does not
	 * match it (it may lag a predicted drop, so one extra day is accepted).
	 */
	long estimateRemainingSeconds(int days, long nowEpochSecond)
	{
		long expiry = estimatedExpiry();
		if (days <= 0 || expiry < 0)
		{
			return NO_ESTIMATE;
		}
		long remaining = expiry - nowEpochSecond;
		long expectedDays = Math.max(0, Math.floorDiv(remaining + DAY - 1, DAY));
		if (days < expectedDays || days > expectedDays + 1)
		{
			return NO_ESTIMATE;
		}
		return remaining;
	}

	/**
	 * Marks the model as contradicted if a predicted rollover passed while the counter was being
	 * watched without change since {@code unchangedSince}.
	 *
	 * @return true when this call newly found a contradiction
	 */
	boolean checkContradiction(long unchangedSince, long nowEpochSecond)
	{
		Observation latest = latestAccepted();
		if (latest == null || contradicted)
		{
			return false;
		}
		long predicted = nextOccurrence(latest.epochSecond, unchangedSince + CONSISTENCY_TOLERANCE_SECONDS);
		if (predicted + CONTRADICTION_GRACE_SECONDS <= nowEpochSecond)
		{
			contradicted = true;
			return true;
		}
		return false;
	}

	/**
	 * Marks the model as contradicted when the estimated expiry passed more than the grace period ago
	 * while the game still reports at least one day. Unlike {@link #checkContradiction}, this does not
	 * depend on when observation started, so it also works after a login shortly before the expiry.
	 *
	 * @return true when this call newly found a contradiction
	 */
	boolean checkExpiryPassed(int days, long nowEpochSecond)
	{
		long expiry = estimatedExpiry();
		if (contradicted || expiry < 0 || days < 1 || nowEpochSecond < expiry + CONTRADICTION_GRACE_SECONDS)
		{
			return false;
		}
		contradicted = true;
		return true;
	}

	/** First time strictly after {@code after} with the same UTC time of day as {@code anchor}. */
	static long nextOccurrence(long anchor, long after)
	{
		return after + (DAY - Math.floorMod(after - anchor, DAY));
	}

	static long timeOfDayDistance(long a, long b)
	{
		long d = Math.floorMod(a - b, DAY);
		return Math.min(d, DAY - d);
	}

	private Observation latestAccepted()
	{
		for (int i = observations.size() - 1; i >= 0; i--)
		{
			if (observations.get(i).accepted)
			{
				return observations.get(i);
			}
		}
		return null;
	}

	/** "1|contradicted|prev,new,epoch,continuous,context,accepted;..." */
	String serialize()
	{
		StringBuilder sb = new StringBuilder("1|").append(contradicted ? 1 : 0).append('|');
		for (int i = 0; i < observations.size(); i++)
		{
			Observation o = observations.get(i);
			if (i > 0)
			{
				sb.append(';');
			}
			sb.append(o.previousDays).append(',').append(o.newDays).append(',').append(o.epochSecond).append(',')
				.append(o.continuous ? 1 : 0).append(',').append(o.context).append(',').append(o.accepted ? 1 : 0);
		}
		return sb.toString();
	}

	/** Restores stored state; unreadable data gives an empty tracker rather than an error. */
	static SmartTracker parse(String stored)
	{
		SmartTracker tracker = new SmartTracker();
		if (stored == null)
		{
			return tracker;
		}
		String[] parts = stored.split("\\|", -1);
		if (parts.length != 3 || !"1".equals(parts[0]))
		{
			return tracker;
		}
		try
		{
			tracker.contradicted = "1".equals(parts[1]);
			if (!parts[2].isEmpty())
			{
				for (String item : parts[2].split(";"))
				{
					String[] f = item.split(",");
					tracker.observations.add(new Observation(Integer.parseInt(f[0]), Integer.parseInt(f[1]),
						Long.parseLong(f[2]), "1".equals(f[3]), f[4], "1".equals(f[5]), null));
				}
			}
		}
		catch (RuntimeException e)
		{
			return new SmartTracker();
		}
		return tracker;
	}
}
