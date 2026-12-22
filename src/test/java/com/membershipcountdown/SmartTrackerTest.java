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
		assertEquals("V1.2.3: one rollover is a provisional estimate", Confidence.PROVISIONAL, t.confidence());
		assertEquals(T0 + 83 * DAY, t.estimatedExpiry());
		t.recordDecrease(83, 82, T0 + DAY + 90, true, SETTLED, "LOGIN"); // 90 s later in the day: consistent
		assertEquals(Confidence.ESTIMATED, t.confidence());
	}

	@Test
	public void inconsistentTimesOfDayReanchorToTheLatestRollover()
	{
		SmartTracker t = new SmartTracker();
		t.recordDecrease(84, 83, T0, true, SETTLED, "LOGIN");
		t.recordDecrease(83, 82, T0 + DAY + 3 * HOUR, true, SETTLED, "LOGIN");
		assertEquals("never promoted to Estimated", Confidence.PROVISIONAL, t.confidence());
		assertTrue(t.reanchoredAfterConflict());
		assertEquals("anchored to the newer rollover", T0 + DAY + 3 * HOUR + 82 * DAY, t.estimatedExpiry());
		assertEquals(82 * DAY - HOUR, t.estimateRemainingSeconds(82, T0 + DAY + 4 * HOUR));
		t.recordDecrease(82, 81, T0 + 2 * DAY + 3 * HOUR + 60, true, SETTLED, "LOGIN");
		assertEquals("two consistent newer rollovers confirm it", Confidence.ESTIMATED, t.confidence());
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
		assertEquals("V1.2.3: one observation gives a provisional estimate", 83 * DAY - HOUR,
			t.estimateRemainingSeconds(83, T0 + HOUR));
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
		long expiry = t.estimatedExpiry();
		assertTrue(t.checkContradiction(watchedFrom, T0 + 2 * DAY + 11 * 60));
		assertEquals(SmartTracker.Invalidation.ROLLOVER_MISSED, t.getInvalidation());
		// 1.3.1: an established estimate is kept with less confidence (was INSUFFICIENT_DATA), same expiration,
		// and predicts no further day change.
		assertTrue(t.timingUncertain());
		assertEquals(Confidence.PROVISIONAL, t.confidence());
		assertEquals(expiry, t.estimatedExpiry());
		assertEquals(-1, t.expectedDayChange(watchedFrom, T0 + 2 * DAY + 20 * 60));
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

	@Test
	public void liveActivationGivesAProvisionalEstimateThatIsNotARollover()
	{
		SmartTracker t = new SmartTracker();
		t.recordDecrease(21, 20, T0 - 40 * DAY, true, SETTLED, "LOGIN"); // an old period
		t.recordActivation(T0, 14);
		assertEquals(Confidence.PROVISIONAL, t.confidence());
		assertEquals("old period forgotten, activation not an observation", 0, t.getObservations().size());
		assertEquals(T0 + 14 * DAY, t.estimatedExpiry());
		assertEquals(14 * DAY - HOUR, t.estimateRemainingSeconds(14, T0 + HOUR));
	}

	@Test
	public void provisionalNeverReportsLikelyExpired()
	{
		SmartTracker t = new SmartTracker();
		t.recordActivation(T0, 1);
		assertEquals(SmartTracker.NO_ESTIMATE, t.estimateRemainingSeconds(1, T0 + DAY));
		assertFalse("the game's final change may lag: not dropped yet", t.checkProvisional(1, T0 + DAY));
		assertTrue("ran out with days left: dropped", t.checkProvisional(1, T0 + DAY + 11 * 60));
		assertEquals(Confidence.LEARNING, t.confidence());
		assertEquals(SmartTracker.Invalidation.ENDED_WITH_DAYS_LEFT, t.getInvalidation());
		assertEquals("activation kept as history", T0, t.getInvalidatedActivationEpoch());
	}

	@Test
	public void provisionalIsDroppedWhenTheGameDisagrees()
	{
		SmartTracker t = new SmartTracker();
		t.recordActivation(T0, 14);
		assertFalse(t.checkProvisional(14, T0 + HOUR));
		assertFalse("counter late by up to a day is tolerated", t.checkProvisional(14, T0 + DAY + HOUR));
		assertTrue("dropped earlier than predicted", t.checkProvisional(13, T0 + 2 * HOUR));
		assertEquals(Confidence.LEARNING, t.confidence());
		assertEquals(-1, t.estimatedExpiry());
	}

	@Test
	public void firstRolloverReanchorsAndSecondConfirms()
	{
		SmartTracker t = new SmartTracker();
		t.recordActivation(T0, 14);
		t.recordDecrease(14, 13, T0 + 3 * HOUR, true, SETTLED, "SESSION");
		assertEquals(Confidence.PROVISIONAL, t.confidence());
		assertEquals(T0 + 3 * HOUR + 13 * DAY, t.estimatedExpiry());
		t.recordDecrease(13, 12, T0 + 3 * HOUR + DAY, true, SETTLED, "SESSION");
		assertEquals(Confidence.ESTIMATED, t.confidence());
	}

	@Test
	public void missedProvisionalRolloverFallsBackToLearning()
	{
		SmartTracker t = new SmartTracker();
		t.recordActivation(T0, 14);
		assertFalse(t.checkContradiction(T0, T0 + DAY + 9 * 60));
		assertTrue(t.checkContradiction(T0, T0 + DAY + 10 * 60));
		assertEquals("not stuck on Insufficient data", Confidence.LEARNING, t.confidence());
	}

	@Test
	public void activationSerializationIsBackwardCompatible()
	{
		SmartTracker plain = new SmartTracker();
		plain.recordDecrease(14, 13, T0, true, SETTLED, "SESSION");
		assertTrue("no activation: V1.2.1 format", plain.serialize().startsWith("1|"));

		SmartTracker t = new SmartTracker();
		t.recordActivation(T0, 14);
		t.recordDecrease(14, 13, T0 + DAY, true, SETTLED, "SESSION");
		assertEquals("2|0|" + T0 + ",14|14,13," + (T0 + DAY) + ",1,SESSION,1", t.serialize());
		SmartTracker restored = SmartTracker.parse(t.serialize());
		assertEquals(t.serialize(), restored.serialize());
		assertEquals(T0, restored.getActivationEpoch());
		assertEquals(Confidence.PROVISIONAL, restored.confidence());

		assertEquals(Confidence.LEARNING, SmartTracker.parse("2|0|x,14|").confidence());
		assertEquals(Confidence.LEARNING, SmartTracker.parse("2|0|0,14|").confidence());
		assertEquals(Confidence.LEARNING, SmartTracker.parse("2|0||").confidence());
	}

	@Test
	public void invalidationHistorySurvivesSaveAndLoad()
	{
		SmartTracker t = new SmartTracker();
		t.recordActivation(T0, 14);
		assertTrue(t.checkProvisional(13, T0 + HOUR));
		String saved = t.serialize();
		assertTrue(saved, saved.startsWith("3|"));
		SmartTracker loaded = SmartTracker.parse(saved);
		assertEquals(SmartTracker.Invalidation.DAY_MISMATCH, loaded.getInvalidation());
		assertEquals(T0, loaded.getInvalidatedActivationEpoch());
		assertEquals("never restored", Confidence.LEARNING, loaded.confidence());
		assertEquals(saved, loaded.serialize());
	}

	@Test
	public void olderFormatsLoadUnchanged()
	{
		String v1 = "1|0|14,13," + T0 + ",1,SESSION,1";
		String v2 = "2|0|" + (T0 - DAY) + ",14|" + "14,13," + T0 + ",1,SESSION,1";
		assertEquals(v1, SmartTracker.parse(v1).serialize());
		assertEquals(v2, SmartTracker.parse(v2).serialize());
		assertEquals("V1.2.2 single rollover is reused", Confidence.PROVISIONAL, SmartTracker.parse(v1).confidence());
		assertEquals(T0 + 13 * DAY, SmartTracker.parse(v1).estimatedExpiry());
		assertEquals(Confidence.PROVISIONAL, SmartTracker.parse(v2).confidence());
	}

	@Test
	public void singleRolloverCountsDownWithoutWrapping()
	{
		SmartTracker t = new SmartTracker();
		t.recordDecrease(2, 1, T0, true, SETTLED, "LOGIN");
		assertEquals(DAY - HOUR, t.estimateRemainingSeconds(1, T0 + HOUR));
		assertEquals(1, t.estimateRemainingSeconds(1, T0 + DAY - 1));
		assertEquals("no wrap to the next day", SmartTracker.NO_ESTIMATE, t.estimateRemainingSeconds(1, T0 + DAY));
	}

	@Test
	public void renewalClearsEverythingIncludingHistory()
	{
		SmartTracker t = new SmartTracker();
		t.recordActivation(T0, 14);
		t.checkProvisional(13, T0 + HOUR);
		t.reset();
		assertEquals("1|0|", t.serialize());
	}
}
