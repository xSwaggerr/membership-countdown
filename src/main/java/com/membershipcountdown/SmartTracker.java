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
 *
 * <p>A membership activation seen live (0 days confirmed, then days appear in the same session) gives a
 * PROVISIONAL estimate: activation time + reported days, on the unverified assumption that the day
 * counter ticks down at the activation's time of day. The activation is never a rollover observation;
 * the first accepted rollover re-anchors the estimate, two consistent ones make it ESTIMATED, and any
 * disagreement with the game drops the activation (back to whole days).
 */
final class SmartTracker
{
	enum Confidence
	{
		/** No accepted rollover yet. */
		LEARNING,
		/** Live activation seen, fewer than two accepted rollovers: a provisional estimate. */
		PROVISIONAL,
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
	/** When a live membership activation was seen (epoch seconds), or 0. */
	private long activationEpoch;
	/** Days the game reported at that activation. */
	private int activationDays;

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
		clearActivation();
	}

	/** Starts a new membership period from a live activation: forgets everything else. */
	void recordActivation(long epochSecond, int days)
	{
		reset();
		activationEpoch = epochSecond;
		activationDays = days;
	}

	long getActivationEpoch()
	{
		return activationEpoch;
	}

	private void clearActivation()
	{
		activationEpoch = 0;
		activationDays = 0;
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
			return contradicted ? Confidence.INSUFFICIENT_DATA
				: activationEpoch > 0 ? Confidence.PROVISIONAL : Confidence.LEARNING;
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
		if (acceptedCount() >= 2)
		{
			return Confidence.ESTIMATED;
		}
		return activationEpoch > 0 ? Confidence.PROVISIONAL : Confidence.ROLLOVER_OBSERVED;
	}

	/**
	 * Estimated end of membership: the latest accepted rollover plus the days the game reported right
	 * after it. A fixed timestamp, so a counter that updates a little late cannot push it a day
	 * further (fixed in V1.1.4). A provisional estimate uses the activation until the first accepted
	 * rollover replaces it. -1 when the model is not supported by observations.
	 */
	long estimatedExpiry()
	{
		Confidence confidence = confidence();
		if (confidence != Confidence.ESTIMATED && confidence != Confidence.PROVISIONAL)
		{
			return -1;
		}
		Observation latest = latestAccepted();
		return latest != null ? latest.epochSecond + latest.newDays * DAY : activationEpoch + activationDays * DAY;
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
		if (!matchesGameDays(days, remaining) || (remaining <= 0 && confidence() == Confidence.PROVISIONAL))
		{
			// A provisional estimate never claims "Likely expired".
			return NO_ESTIMATE;
		}
		return remaining;
	}

	/** An expiry {@code remaining} seconds away is still ahead and fits the game's whole days. */
	static boolean fitsGameDays(int days, long remaining)
	{
		return remaining > 0 && matchesGameDays(days, remaining);
	}

	/** The game's whole days fit the estimate; it may lag a predicted drop, so one extra day is accepted. */
	private static boolean matchesGameDays(int days, long remaining)
	{
		long expectedDays = Math.max(0, Math.floorDiv(remaining + DAY - 1, DAY));
		return days >= expectedDays && days <= expectedDays + 1;
	}

	/**
	 * Drops a provisional estimate that the game's day count disagrees with, or that has run out while
	 * the game still reports days. Learning continues from the accepted rollovers, if any.
	 *
	 * @return true when this call dropped it
	 */
	boolean checkProvisional(int days, long nowEpochSecond)
	{
		if (days <= 0 || confidence() != Confidence.PROVISIONAL)
		{
			return false;
		}
		long remaining = estimatedExpiry() - nowEpochSecond;
		if (remaining > 0 && matchesGameDays(days, remaining))
		{
			return false;
		}
		clearActivation();
		return true;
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
		// Before any accepted rollover, a provisional estimate predicts drops at the activation's time of day.
		long anchor = latest != null ? latest.epochSecond : activationEpoch;
		if (anchor <= 0 || contradicted)
		{
			return false;
		}
		long predicted = nextOccurrence(anchor, unchangedSince + CONSISTENCY_TOLERANCE_SECONDS);
		if (predicted + CONTRADICTION_GRACE_SECONDS > nowEpochSecond)
		{
			return false;
		}
		if (latest == null)
		{
			clearActivation(); // only the provisional guess was wrong: back to learning
		}
		else
		{
			contradicted = true;
		}
		return true;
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

	/**
	 * "1|contradicted|prev,new,epoch,continuous,context,accepted;..." or, with a live activation,
	 * "2|contradicted|activationEpoch,activationDays|...". Without one the V1.2.1 format is kept.
	 */
	String serialize()
	{
		StringBuilder sb = new StringBuilder(activationEpoch > 0 ? "2|" : "1|").append(contradicted ? 1 : 0).append('|');
		if (activationEpoch > 0)
		{
			sb.append(activationEpoch).append(',').append(activationDays).append('|');
		}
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
		boolean v2 = parts.length == 4 && "2".equals(parts[0]);
		if (!v2 && (parts.length != 3 || !"1".equals(parts[0])))
		{
			return tracker;
		}
		try
		{
			tracker.contradicted = "1".equals(parts[1]);
			if (v2)
			{
				String[] a = parts[2].split(",");
				tracker.activationEpoch = Long.parseLong(a[0]);
				tracker.activationDays = Integer.parseInt(a[1]);
				if (tracker.activationEpoch <= 0 || tracker.activationDays <= 0)
				{
					return new SmartTracker();
				}
			}
			String items = parts[parts.length - 1];
			if (!items.isEmpty())
			{
				for (String item : items.split(";"))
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
