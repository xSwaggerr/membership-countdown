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
 * <p>A PROVISIONAL estimate comes from a membership activation (activation time + reported days, on the
 * assumption that the counter ticks down at the activation's time of day) or, since V1.2.3, from a single
 * accepted rollover (rollover time + the days reported right after it). Two consistent accepted rollovers
 * make it ESTIMATED. A newer accepted rollover at a different time of day re-anchors the estimate to itself
 * (PROVISIONAL again) instead of discarding it. When the game disagrees with an estimate it is dropped, and
 * the reason (and any activation it came from) is kept as history. It is restored automatically only when a
 * missed-rollover verdict could not have come from live watching (see {@link #recoverLateMissedRollover}).
 *
 * <p>Since V1.3.1 an ESTIMATED estimate whose only contradiction is a missed predicted rollover is kept as
 * PROVISIONAL (see {@link #timingUncertain}): same expiration, no new prediction, still checked against the
 * game's days, so a mismatch or an expiry passed with days left drops it as before.
 */
final class SmartTracker
{
	enum Confidence
	{
		/** No accepted rollover yet. */
		LEARNING,
		/** From an activation or from the latest accepted rollover, not yet confirmed by a second one. */
		PROVISIONAL,
		/** Two or more consistent accepted rollovers (the latest ones), no contradiction. */
		ESTIMATED,
		/** Rollovers disagree, or a predicted rollover did not happen. */
		INSUFFICIENT_DATA
	}

	/** Why an estimate was dropped; kept with the period's data so the tooltip can explain it. */
	enum Invalidation
	{
		DAY_MISMATCH("the game's day count did not match it"),
		ROLLOVER_MISSED("a predicted rollover did not happen"),
		ENDED_WITH_DAYS_LEFT("it ran out while the game still reported days");

		final String reason;

		Invalidation(String reason)
		{
			this.reason = reason;
		}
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
	/**
	 * A missed-rollover verdict this long after a predicted day change + grace was not reached by live watching,
	 * which reaches it within seconds (refreshes run every second); e.g. a computer woken from sleep (V1.3.1).
	 */
	static final long LATE_VERDICT_SECONDS = 30 * 60;
	static final int MAX_OBSERVATIONS = 10;
	/** Consistent accepted rollovers that make an estimate ESTIMATED. */
	static final int ESTIMATED_ROLLOVERS = 2;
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
	/** Why the last estimate of this period was dropped, or null; history only, never restored. */
	private Invalidation invalidation;
	private long invalidatedAt;
	/** The activation the dropped estimate came from (0 if it came from rollovers). */
	private long invalidatedActivationEpoch;
	private int invalidatedActivationDays;
	/** Parsed from a non-empty value this version could not read; the caller keeps a copy of it. */
	private boolean unreadable;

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
		if (observation.accepted)
		{
			contradicted = false; // a newer live rollover is a valid anchor again; the reason stays as history
		}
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
		invalidation = null;
		invalidatedAt = 0;
		invalidatedActivationEpoch = 0;
		invalidatedActivationDays = 0;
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

	/** Drops the current estimate for {@code why}, keeping the reason and its activation as history. */
	private void invalidate(Invalidation why, long now)
	{
		invalidation = why;
		invalidatedAt = now;
		if (latestAccepted() == null)
		{
			invalidatedActivationEpoch = activationEpoch;
			invalidatedActivationDays = activationDays;
			clearActivation(); // only the activation-based guess was wrong: back to learning
		}
		else
		{
			contradicted = true;
		}
	}

	Invalidation getInvalidation()
	{
		return invalidation;
	}

	long getInvalidatedActivationEpoch()
	{
		return invalidatedActivationEpoch;
	}

	/** An accepted rollover at a different time of day than the latest one exists (the estimate was re-anchored). */
	boolean reanchoredAfterConflict()
	{
		Observation latest = latestAccepted();
		return latest != null && consistentRun(latest) < acceptedCount();
	}

	/** Accepted observations, newest first, at the latest one's time of day, up to the first that is not. */
	private int consistentRun(Observation latest)
	{
		int run = 0;
		for (int i = observations.size() - 1; i >= 0; i--)
		{
			Observation o = observations.get(i);
			if (!o.accepted)
			{
				continue;
			}
			if (timeOfDayDistance(o.epochSecond, latest.epochSecond) > CONSISTENCY_TOLERANCE_SECONDS)
			{
				break;
			}
			run++;
		}
		return run;
	}

	List<Observation> getObservations()
	{
		return observations;
	}

	/** Read-only, for display: the newest accepted rollovers at the latest one's time of day (what confidence counts). */
	int consistentRollovers()
	{
		Observation latest = latestAccepted();
		return latest == null ? 0 : consistentRun(latest);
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
			// A missed rollover alone does not make an established estimate useless: kept, with less confidence.
			return timingUncertain() ? Confidence.PROVISIONAL : Confidence.INSUFFICIENT_DATA;
		}
		// The newest rollovers decide: two at the same time of day confirm it; one (or one after a
		// rollover at another time) is a provisional anchor, never promoted on its own.
		return consistentRun(latest) >= ESTIMATED_ROLLOVERS ? Confidence.ESTIMATED : Confidence.PROVISIONAL;
	}

	/**
	 * V1.3.1: an established estimate kept after a missed rollover. Contradicted only by {@link
	 * Invalidation#ROLLOVER_MISSED}, recorded after the latest accepted rollover, which still has the consistent
	 * run that made it ESTIMATED. Read from the saved data as it is (1.3.0 data included); nothing is rewritten.
	 * Its rollover time is uncertain, so it predicts none ({@link #predictionAnchor}); the game's days still check it.
	 */
	boolean timingUncertain()
	{
		Observation latest = latestAccepted();
		return contradicted && invalidation == Invalidation.ROLLOVER_MISSED && latest != null
			&& invalidatedAt > latest.epochSecond && consistentRun(latest) >= ESTIMATED_ROLLOVERS;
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

	/**
	 * The game's days fit this period's timeline: the latest accepted rollover (even when later data
	 * contradicted the model) or the activation, plus the days reported then, is still ahead and matches.
	 */
	boolean timelineFits(int days, long nowEpochSecond)
	{
		Observation latest = latestAccepted();
		long end = latest != null ? latest.epochSecond + latest.newDays * DAY
			: activationEpoch > 0 ? activationEpoch + activationDays * DAY : -1;
		return end > 0 && fitsGameDays(days, end - nowEpochSecond);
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

	boolean isUnreadable()
	{
		return unreadable;
	}

	/**
	 * Drops an estimate that the game's day count disagrees with: a provisional or (since V1.2.3) an
	 * Estimated one. A provisional estimate is also dropped when it has run out while the game still
	 * reports days; an Estimated one then shows "Likely expired" instead (see {@link #checkExpiryPassed}).
	 * Learning continues from the accepted rollovers, if any.
	 *
	 * @return true when this call dropped it
	 */
	boolean checkProvisional(int days, long nowEpochSecond)
	{
		Confidence confidence = confidence();
		if (days <= 0 || (confidence != Confidence.PROVISIONAL && confidence != Confidence.ESTIMATED))
		{
			return false;
		}
		long remaining = estimatedExpiry() - nowEpochSecond;
		// Daily drops vary by a few minutes (the consistency tolerance): one that came that much early fits too.
		if (remaining > 0 && (matchesGameDays(days, remaining)
			|| matchesGameDays(days, remaining - CONSISTENCY_TOLERANCE_SECONDS)))
		{
			return false;
		}
		if (remaining <= 0 && confidence == Confidence.ESTIMATED)
		{
			return false; // Likely expired, then checkExpiryPassed
		}
		if (remaining <= 0)
		{
			if (-remaining < CONTRADICTION_GRACE_SECONDS)
			{
				return false; // the game's final change may lag a little; whole days are shown meanwhile
			}
			invalidate(Invalidation.ENDED_WITH_DAYS_LEFT, nowEpochSecond);
			return true;
		}
		invalidate(Invalidation.DAY_MISMATCH, nowEpochSecond);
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
		long anchor = predictionAnchor();
		if (anchor < 0)
		{
			return false;
		}
		long predicted = nextOccurrence(anchor, unchangedSince + CONSISTENCY_TOLERANCE_SECONDS);
		if (predicted + CONTRADICTION_GRACE_SECONDS > nowEpochSecond)
		{
			return false;
		}
		invalidate(Invalidation.ROLLOVER_MISSED, nowEpochSecond);
		return true;
	}

	/**
	 * Restores an estimate dropped for {@link Invalidation#ROLLOVER_MISSED} that was not watched live: up to
	 * 1.3.0 a computer woken from sleep could reach that verdict on its first refresh. Live watching reaches it
	 * within seconds of a predicted day change + grace, and predictions fall at the latest accepted rollover's
	 * time of day (still the verdict's anchor: a newer one would have cleared the contradiction). A verdict at
	 * least {@link #LATE_VERDICT_SECONDS} past the latest such moment is restored if {@code days}, fresh from a
	 * settled session, fit the unchanged timeline; anything closer, even whole days late, stays dropped. Nothing
	 * is added: the observations decide the confidence again, and the reason stays as history.
	 *
	 * @return true when this call restored it
	 */
	boolean recoverLateMissedRollover(int days, long nowEpochSecond)
	{
		Observation latest = latestAccepted();
		if (!contradicted || invalidation != Invalidation.ROLLOVER_MISSED || latest == null
			|| invalidatedAt <= latest.epochSecond)
		{
			return false;
		}
		long lateBy = Math.floorMod(invalidatedAt - CONTRADICTION_GRACE_SECONDS - latest.epochSecond, DAY);
		if (lateBy < LATE_VERDICT_SECONDS || !fitsGameDays(days, latest.epochSecond + latest.newDays * DAY - nowEpochSecond))
		{
			return false;
		}
		contradicted = false;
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
		invalidate(Invalidation.ENDED_WITH_DAYS_LEFT, nowEpochSecond);
		return true;
	}

	/**
	 * When daily drops are predicted (the latest accepted rollover or, before any, the activation), or -1 when
	 * nothing supports a prediction (no anchor, or contradicted).
	 */
	private long predictionAnchor()
	{
		Observation latest = latestAccepted();
		// Before any accepted rollover, a provisional estimate predicts drops at the activation's time of day.
		long anchor = latest != null ? latest.epochSecond : activationEpoch;
		return anchor <= 0 || contradicted ? -1 : anchor;
	}

	/**
	 * Read-only, for display: the next predicted day change, or -1 without a prediction. At or before
	 * {@code now} when the one {@link #checkContradiction} watches for is due and the game has not updated yet
	 * (it is still within the grace period, or it would have been contradicted).
	 */
	long expectedDayChange(long unchangedSince, long now)
	{
		long anchor = predictionAnchor();
		if (anchor < 0)
		{
			return -1;
		}
		long predicted = nextOccurrence(anchor, unchangedSince + CONSISTENCY_TOLERANCE_SECONDS);
		return predicted <= now ? predicted : nextOccurrence(anchor, now);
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
	 * "1|contradicted|prev,new,epoch,continuous,context,accepted;..."; with an activation
	 * "2|contradicted|activationEpoch,activationDays|..."; with a dropped estimate (V1.2.3)
	 * "3|contradicted|activationEpoch,activationDays|reason,droppedAt,activationEpoch,activationDays|...".
	 * The older formats are still written whenever they can hold the data.
	 */
	String serialize()
	{
		String version = invalidation != null ? "3|" : activationEpoch > 0 ? "2|" : "1|";
		StringBuilder sb = new StringBuilder(version).append(contradicted ? 1 : 0).append('|');
		if (invalidation != null || activationEpoch > 0)
		{
			sb.append(activationEpoch).append(',').append(activationDays).append('|');
		}
		if (invalidation != null)
		{
			sb.append(invalidation.name()).append(',').append(invalidatedAt).append(',')
				.append(invalidatedActivationEpoch).append(',').append(invalidatedActivationDays).append('|');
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

	/**
	 * Restores stored state. Missing data gives an empty tracker; data that cannot be read (corrupt,
	 * truncated or a newer format) gives an empty tracker marked {@link #isUnreadable()}.
	 */
	static SmartTracker parse(String stored)
	{
		SmartTracker tracker = new SmartTracker();
		if (stored == null || stored.isEmpty())
		{
			return tracker;
		}
		String[] parts = stored.split("\\|", -1);
		boolean v2 = parts.length == 4 && "2".equals(parts[0]);
		boolean v3 = parts.length == 5 && "3".equals(parts[0]);
		if (!v2 && !v3 && (parts.length != 3 || !"1".equals(parts[0])))
		{
			return unreadable();
		}
		try
		{
			tracker.contradicted = "1".equals(parts[1]);
			if (v2 || v3)
			{
				String[] a = parts[2].split(",");
				tracker.activationEpoch = Long.parseLong(a[0]);
				tracker.activationDays = Integer.parseInt(a[1]);
				boolean none = tracker.activationEpoch == 0 && tracker.activationDays == 0 && v3;
				if (!none && (tracker.activationEpoch <= 0 || tracker.activationDays <= 0))
				{
					return unreadable();
				}
			}
			if (v3)
			{
				String[] d = parts[3].split(",");
				tracker.invalidation = Invalidation.valueOf(d[0]);
				tracker.invalidatedAt = Long.parseLong(d[1]);
				tracker.invalidatedActivationEpoch = Long.parseLong(d[2]);
				tracker.invalidatedActivationDays = Integer.parseInt(d[3]);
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
			return unreadable();
		}
		return tracker;
	}

	private static SmartTracker unreadable()
	{
		SmartTracker tracker = new SmartTracker();
		tracker.unreadable = true;
		return tracker;
	}
}
