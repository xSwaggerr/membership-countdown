package com.membershipcountdown;

import static com.membershipcountdown.CountdownFormatter.DAY;
import static com.membershipcountdown.CountdownFormatter.HOUR;
import com.membershipcountdown.SmartTracker.Change;
import com.membershipcountdown.SmartTracker.Confidence;
import com.membershipcountdown.SmartTracker.Observation;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class SmartTrackerTest
{
	/** 2027-01-10T14:20:00Z, an arbitrary rollover time; nothing assumes midnight UTC. */
	private static final long T0 = 1799590800L;
	private static final long SETTLED = 3600;

	@Test
	public void classifiesChanges()
	{
		assertEquals(Change.UNKNOWN, SmartTracker.classify(-1, 84));
		assertEquals(Change.UNKNOWN, SmartTracker.classify(84, 0));
		assertEquals(Change.NONE, SmartTracker.classify(84, 84));
		assertEquals(Change.DECREASE, SmartTracker.classify(84, 83));
		assertEquals(Change.EXTENSION, SmartTracker.classify(84, 98));
		assertEquals(Change.EXTENSION, SmartTracker.classify(1, 30));
	}

	@Test
	public void acceptsOnlyLiveSettledOneDayDrops()
	{
		SmartTracker t = new SmartTracker();
		assertTrue(t.recordDecrease(84, 83, T0, true, SETTLED, "LOGIN").accepted);

		Observation atLogin = t.recordDecrease(83, 82, T0 + DAY, false, SETTLED, "LOGIN");
		assertFalse(atLogin.accepted);
		assertEquals("LOGIN", atLogin.context);

		assertFalse("drop right after a hop", t.recordDecrease(82, 81, T0 + 2 * DAY, true, 30, "HOP").accepted);
		assertFalse("several days at once", t.recordDecrease(81, 78, T0 + 5 * DAY, true, SETTLED, "LOGIN").accepted);
		assertEquals(1, t.acceptedCount());
		assertEquals(4, t.getObservations().size());
	}

	@Test
	public void confidenceGrowsWithConsistentObservations()
	{
		SmartTracker t = new SmartTracker();
		assertEquals(Confidence.LEARNING, t.confidence());
		t.recordDecrease(84, 83, T0, true, SETTLED, "LOGIN");
		assertEquals(Confidence.ROLLOVER_OBSERVED, t.confidence());
		t.recordDecrease(83, 82, T0 + DAY + 90, true, SETTLED, "LOGIN"); // 90 s later in the day: consistent
		assertEquals(Confidence.ESTIMATED, t.confidence());
	}

	@Test
	public void inconsistentTimesOfDayGiveInsufficientData()
	{
		SmartTracker t = new SmartTracker();
		t.recordDecrease(84, 83, T0, true, SETTLED, "LOGIN");
		t.recordDecrease(83, 82, T0 + DAY + 3 * HOUR, true, SETTLED, "LOGIN");
		assertEquals(Confidence.INSUFFICIENT_DATA, t.confidence());
		assertEquals(SmartTracker.NO_ESTIMATE, t.estimateRemainingSeconds(82, T0 + DAY + 4 * HOUR));
	}

	@Test
	public void timeOfDayComparisonWrapsAroundMidnight()
	{
		long beforeMidnight = 1799625540L; // 2027-01-10T23:59:00Z
		assertEquals(120, SmartTracker.timeOfDayDistance(beforeMidnight, beforeMidnight + DAY + 120));
	}

	@Test
	public void estimateFollowsTheDocumentedModel()
	{
		SmartTracker t = new SmartTracker();
		assertEquals("no estimate while learning", SmartTracker.NO_ESTIMATE, t.estimateRemainingSeconds(84, T0));
		t.recordDecrease(84, 83, T0, true, SETTLED, "LOGIN");
		assertEquals("one observation is not enough", SmartTracker.NO_ESTIMATE, t.estimateRemainingSeconds(83, T0 + HOUR));
		t.recordDecrease(83, 82, T0 + DAY, true, SETTLED, "LOGIN");

		// 6 hours after the last rollover, 82 days shown: 18h to the next rollover + 81 more days.
		long now = T0 + DAY + 6 * HOUR;
		assertEquals(81 * DAY + 18 * HOUR, t.estimateRemainingSeconds(82, now));
		assertEquals("Membership: ~81d 18h 0m", CountdownFormatter.estimatedLine(t.estimateRemainingSeconds(82, now), false, true));
		assertEquals(SmartTracker.NO_ESTIMATE, t.estimateRemainingSeconds(0, now));
	}

	@Test
	public void estimateIsAFixedExpiryThatDoesNotWrapWhenTheCounterIsLate()
	{
		SmartTracker t = new SmartTracker();
		t.recordDecrease(84, 83, T0, true, SETTLED, "LOGIN");
		t.recordDecrease(83, 82, T0 + DAY, true, SETTLED, "LOGIN");
		long expiry = T0 + DAY + 82 * DAY;
		assertEquals(expiry, t.estimatedExpiry());

		// predicted 82 -> 81 drop passed 20 s ago but the game still shows 82
		long now = T0 + 2 * DAY + 20;
		assertEquals(expiry - now, t.estimateRemainingSeconds(82, now));
		assertEquals(expiry - now, t.estimateRemainingSeconds(81, now));
		assertEquals("game far behind the model", SmartTracker.NO_ESTIMATE, t.estimateRemainingSeconds(83, now));
		assertEquals("game far ahead of the model", SmartTracker.NO_ESTIMATE, t.estimateRemainingSeconds(80, now));
		assertEquals("passed, game still 1 day", -5, t.estimateRemainingSeconds(1, expiry + 5));
		assertEquals(-1, new SmartTracker().estimatedExpiry());
	}

	@Test
	public void expiryPassedWithDaysLeftIsAContradictionWhateverTheLoginTime()
	{
		SmartTracker t = new SmartTracker();
		t.recordDecrease(84, 83, T0, true, SETTLED, "LOGIN");
		t.recordDecrease(83, 82, T0 + DAY, true, SETTLED, "LOGIN");
		long expiry = t.estimatedExpiry();
		assertFalse("within grace", t.checkExpiryPassed(1, expiry + 599));
		assertFalse("game reports no days: that is an expiry, not a contradiction", t.checkExpiryPassed(0, expiry + 3600));
		assertTrue(t.checkExpiryPassed(1, expiry + 600));
		assertEquals(Confidence.INSUFFICIENT_DATA, t.confidence());
		assertFalse("reported once", t.checkExpiryPassed(1, expiry + 700));
		assertFalse("no estimate, nothing to discard", new SmartTracker().checkExpiryPassed(1, expiry + 600));
	}

	@Test
	public void missedPredictedRolloverIsAContradiction()
	{
		SmartTracker t = new SmartTracker();
		t.recordDecrease(84, 83, T0, true, SETTLED, "LOGIN");
		t.recordDecrease(83, 82, T0 + DAY, true, SETTLED, "LOGIN");
		long watchedFrom = T0 + DAY + HOUR;
		assertFalse("before the predicted rollover", t.checkContradiction(watchedFrom, T0 + 2 * DAY - 60));
		assertFalse("within the grace period", t.checkContradiction(watchedFrom, T0 + 2 * DAY + 5 * 60));
		assertTrue(t.checkContradiction(watchedFrom, T0 + 2 * DAY + 11 * 60));
		assertEquals(Confidence.INSUFFICIENT_DATA, t.confidence());
		assertFalse("reported once", t.checkContradiction(watchedFrom, T0 + 2 * DAY + 20 * 60));
	}

	@Test
	public void resetForgetsEverything()
	{
		SmartTracker t = new SmartTracker();
		t.recordDecrease(84, 83, T0, true, SETTLED, "LOGIN");
		t.recordDecrease(83, 82, T0 + DAY, true, SETTLED, "LOGIN");
		t.checkContradiction(T0 + DAY + HOUR, T0 + 3 * DAY);
		t.reset();
		assertEquals(Confidence.LEARNING, t.confidence());
		assertTrue(t.getObservations().isEmpty());
	}

	@Test
	public void serializationRoundTrip()
	{
		SmartTracker t = new SmartTracker();
		t.recordDecrease(84, 83, T0, true, SETTLED, "LOGIN");
		t.recordDecrease(83, 81, T0 + 2 * DAY, false, SETTLED, "HOP");
		t.recordDecrease(81, 80, T0 + 3 * DAY, true, SETTLED, "LOGIN");
		SmartTracker restored = SmartTracker.parse(t.serialize());
		assertEquals(t.serialize(), restored.serialize());
		assertEquals(Confidence.ESTIMATED, restored.confidence());
		assertEquals(3, restored.getObservations().size());
		assertEquals("HOP", restored.getObservations().get(1).context);
	}

	@Test
	public void garbageIsIgnored()
	{
		assertEquals(Confidence.LEARNING, SmartTracker.parse(null).confidence());
		assertEquals(Confidence.LEARNING, SmartTracker.parse("garbage").confidence());
		assertEquals(Confidence.LEARNING, SmartTracker.parse("1|0|84,x,1,1,SESSION,1").confidence());
		assertEquals(Confidence.LEARNING, SmartTracker.parse("2|0|").confidence());
	}

	@Test
	public void rejectedEntriesAreTrimmedBeforeAcceptedOnes()
	{
		SmartTracker t = new SmartTracker();
		t.recordDecrease(84, 83, T0, true, SETTLED, "LOGIN");
		for (int i = 0; i < 20; i++)
		{
			t.recordDecrease(83, 81, T0 + (i + 2) * DAY, false, SETTLED, "LOGIN");
		}
		assertEquals(SmartTracker.MAX_OBSERVATIONS, t.getObservations().size());
		assertEquals(1, t.acceptedCount());
	}
}
