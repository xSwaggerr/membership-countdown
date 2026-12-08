package com.membershipcountdown;

/**
 * Compares the manual countdown with the whole membership days the game reports.
 * The manual expiration stays the source of truth; this only flags disagreements.
 */
final class MembershipValidator
{
	enum Result
	{
		/** No usable game data. */
		UNAVAILABLE,
		/** Game days agree with the countdown, within rounding. */
		CONSISTENT,
		/** Game reports more time than the countdown: membership was probably extended. */
		GAME_REPORTS_MORE,
		/** Game reports less time than the countdown: the entered expiration is probably too late. */
		GAME_REPORTS_LESS;

		boolean isDiscrepancy()
		{
			return this == GAME_REPORTS_MORE || this == GAME_REPORTS_LESS;
		}
	}

	/** Extra whole days allowed beyond floor/ceil rounding, for server-side day rollover timing. */
	static final int TOLERANCE_DAYS = 1;

	private MembershipValidator()
	{
	}

	/**
	 * @param remainingSeconds countdown remaining, zero or more
	 * @param gameDays membership days reported by the game, or negative when unknown
	 */
	static Result validate(long remainingSeconds, int gameDays)
	{
		if (gameDays < 0)
		{
			return Result.UNAVAILABLE;
		}
		long remaining = Math.max(0, remainingSeconds);
		if (remaining == 0)
		{
			// Countdown says expired; any day left in game is a conflict.
			return gameDays > 0 ? Result.GAME_REPORTS_MORE : Result.CONSISTENT;
		}
		long floorDays = remaining / CountdownFormatter.DAY;
		long ceilDays = (remaining + CountdownFormatter.DAY - 1) / CountdownFormatter.DAY;
		if (gameDays > ceilDays + TOLERANCE_DAYS)
		{
			return Result.GAME_REPORTS_MORE;
		}
		if (gameDays < floorDays - TOLERANCE_DAYS)
		{
			return Result.GAME_REPORTS_LESS;
		}
		return Result.CONSISTENT;
	}
}
