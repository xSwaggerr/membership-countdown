package com.membershipcountdown;

import static com.membershipcountdown.CountdownFormatter.DAY;
import static com.membershipcountdown.CountdownFormatter.HOUR;
import com.membershipcountdown.MembershipValidator.Result;
import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class MembershipValidatorTest
{
	@Test
	public void unknownGameData()
	{
		assertEquals(Result.UNAVAILABLE, MembershipValidator.validate(10 * DAY, -1));
	}

	@Test
	public void roundingDifferencesAreTolerated()
	{
		long r = 84 * DAY + 12 * HOUR;
		for (int days = 83; days <= 86; days++)
		{
			assertEquals("game " + days, Result.CONSISTENT, MembershipValidator.validate(r, days));
		}
	}

	@Test
	public void extensionDetected()
	{
		assertEquals(Result.GAME_REPORTS_MORE, MembershipValidator.validate(84 * DAY + 12 * HOUR, 87));
		assertEquals(Result.GAME_REPORTS_MORE, MembershipValidator.validate(10 * DAY, 40));
	}

	@Test
	public void outdatedDetected()
	{
		assertEquals(Result.GAME_REPORTS_LESS, MembershipValidator.validate(84 * DAY + 12 * HOUR, 82));
		assertEquals(Result.GAME_REPORTS_LESS, MembershipValidator.validate(30 * DAY, 0));
	}

	@Test
	public void expiredCountdown()
	{
		assertEquals(Result.CONSISTENT, MembershipValidator.validate(0, 0));
		assertEquals(Result.GAME_REPORTS_MORE, MembershipValidator.validate(0, 1));
		assertEquals(Result.CONSISTENT, MembershipValidator.validate(HOUR, 1));
	}
}
