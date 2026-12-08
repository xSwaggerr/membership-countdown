package com.membershipcountdown;

/**
 * Developer-only Membership Expiration Simulation scenarios (test sources only, never in the release
 * jar). Each scenario writes simulated starting data into the separate TEST MODE config group and
 * returns a plan; the real plugin logic then runs on it through TEST MODE.
 */
public enum ExpirationScenario
{
	A_DELAYED_EXPIRY("A: expiry, game updates 52 s late"),
	B_RENEWAL("B: renewal after expiry"),
	C_WRONG_ESTIMATE("C: wrong estimate (use Advance 10 minutes)"),
	C2_LATE_LOGIN("C2: wrong estimate after a late login"),
	D_DELAYED_DAILY_ROLLOVER("D: daily rollover, game updates 52 s late"),
	E_LIVE_ACTIVATION("E: live Bond activation, 0 to 14 days"),
	F_STALE_RECOVERY("F: Bond after an expiry the plugin did not see"),
	G_REAL_BOND("G: real Bond: days only after a relog (use Simulate relog)");

	static final long DAY = CountdownFormatter.DAY;
	/** Server delay seen in real-world testing: varp 1780 changed 52 s after the estimated expiry. */
	static final long SERVER_DELAY = 52;
	/** When a scenario's Bond is redeemed: after the 2-minute settle time, so the 0 counts as no membership. */
	static final long ACTIVATION_DELAY = 150;
	/** The game's messages as seen in a real redemption (client log, December 2026). */
	static final String REDEMPTION_MESSAGE =
		"You've gained 14 days of membership.<br>Please log out before attempting to log into members' worlds.";
	static final String REDEMPTION_MESBOX =
		"You've gained 14 days of membership. Please log out before attempting to log into members' worlds.";
	static final String LOGIN_MESSAGE = "@mes_hl_gre@You have gained 14 days of membership since you last logged in!</col>";

	private final String label;

	ExpirationScenario(String label)
	{
		this.label = label;
	}

	@Override
	public String toString()
	{
		return label;
	}

	/** What the simulator does after preparing the data. */
	static final class Plan
	{
		/** Simulated days when TEST MODE starts. */
		final int days;
		/** Seconds to move the simulated clock forward right after TEST MODE starts. */
		final long jumpAfterStart;
		/** Simulated time at which the game's day count changes, or -1 for no change. */
		final long changeAt;
		final int changeTo;
		final String description;
		/** Simulated time of the game's redemption message (GAMEMESSAGE and MESBOX), or -1. */
		final long messageAt;
		/** Days the game reports after the next simulated relog (with its login message), or -1. */
		final int relogDays;

		Plan(int days, long jumpAfterStart, long changeAt, int changeTo, String description)
		{
			this(days, jumpAfterStart, changeAt, changeTo, description, -1, -1);
		}

		Plan(int days, long jumpAfterStart, long changeAt, int changeTo, String description, long messageAt, int relogDays)
		{
			this.days = days;
			this.jumpAfterStart = jumpAfterStart;
			this.changeAt = changeAt;
			this.changeTo = changeTo;
			this.description = description;
			this.messageAt = messageAt;
			this.relogDays = relogDays;
		}
	}

	/**
	 * Writes this scenario's simulated data for {@code profile} into {@code simStore} (the TEST MODE
	 * group, never the real one) as if the simulated session started at {@code now}.
	 */
	Plan prepare(AccountMembershipStore simStore, String profile, long now)
	{
		for (String key : AccountMembershipStore.INTERNAL_KEYS)
		{
			simStore.set(profile, key, null);
		}
		// Day warnings already sent, so only the expiry-related notifications under test can fire.
		simStore.set(profile, AccountMembershipStore.AUTO_PERIOD_KEY, Long.toString(now));
		simStore.set(profile, AccountMembershipStore.AUTO_WARNING_STATE_KEY, now + "|THREE_DAYS,TWENTY_FOUR_HOURS");

		switch (this)
		{
			case A_DELAYED_EXPIRY:
			{
				long expiry = now + 60;
				learned(simStore, profile, expiry - DAY, 1);
				return new Plan(1, 0, expiry + SERVER_DELAY, 0,
					"60 s left, game reports 1 day; it drops to 0 only " + SERVER_DELAY + " s after the estimate.");
			}
			case B_RENEWAL:
			{
				learned(simStore, profile, now - 120 - DAY, 1);
				simStore.set(profile, AccountMembershipStore.EXPIRED_AT_KEY, Long.toString(now - 60));
				return new Plan(0, 0, now + 10, 14, "confirmed Expired; membership renewed to 14 days in 10 s.");
			}
			case C_WRONG_ESTIMATE:
			{
				// Session starts 8 min before the estimate (like a normal session), then jumps to 30 s left.
				long expiry = now + 480;
				learned(simStore, profile, expiry - DAY, 1);
				return new Plan(1, 450, -1, 0,
					"30 s left; the game keeps reporting 1 day. Press 'Advance clock 10 minutes' after Likely expired.");
			}
			case C2_LATE_LOGIN:
			{
				long expiry = now + 60;
				learned(simStore, profile, expiry - DAY, 1);
				return new Plan(1, 0, -1, 0,
					"logged in 60 s before the estimate; the game keeps reporting 1 day. After Likely expired, "
						+ "press 'Advance clock 10 minutes': expect 1 day left.");
			}
			case D_DELAYED_DAILY_ROLLOVER:
			{
				long predicted = now + 150;
				learned(simStore, profile, predicted - DAY, 5);
				return new Plan(5, 0, predicted + SERVER_DELAY, 4,
					"5 days; next drop predicted in 150 s, but the game updates " + SERVER_DELAY + " s late.");
			}
			case E_LIVE_ACTIVATION:
				return new Plan(0, 0, now + ACTIVATION_DELAY, 14,
					"no membership; in " + ACTIVATION_DELAY + " s the game reports 14 days. Expect a ~ countdown at once "
						+ "and the tooltip 'Smart Tracking - Provisional'.");
			case F_STALE_RECOVERY:
			{
				// An earlier period: 20 days were left at the last login, then it lapsed while logged out.
				long old = now - 40 * DAY;
				simStore.set(profile, AccountMembershipStore.SMART_TRACKING_KEY,
					"1|0|22,21," + (old - DAY) + ",0,LOGIN,0;21,20," + old + ",1,SESSION,1");
				simStore.set(profile, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "20");
				return new Plan(0, 0, now + ACTIVATION_DELAY, 14,
					"20 days were saved but membership lapsed unseen; in " + ACTIVATION_DELAY + " s the game reports "
						+ "14 days. Expect the old rollover cleared (Live rollovers observed: 0), a renewal notification "
						+ "and a Provisional ~ countdown.");
			}
			case G_REAL_BOND:
				return new Plan(0, 0, -1, 0,
					"no membership; in " + ACTIVATION_DELAY + " s the game says 'You've gained 14 days' but keeps "
						+ "reporting 0 (tooltip: activation pending). Wait a while, then press 'Simulate relog': expect "
						+ "14 days and a Provisional ~ countdown from the redemption time, not the relog time.",
					now + ACTIVATION_DELAY, 14);
			default:
				throw new IllegalStateException(name());
		}
	}

	/** Two accepted live rollovers 24 h apart, the latest at {@code latest}, leaving {@code daysAfter} days. */
	private static void learned(AccountMembershipStore simStore, String profile, long latest, int daysAfter)
	{
		simStore.set(profile, AccountMembershipStore.SMART_TRACKING_KEY, "1|0|"
			+ (daysAfter + 2) + "," + (daysAfter + 1) + "," + (latest - DAY) + ",1,SESSION,1;"
			+ (daysAfter + 1) + "," + daysAfter + "," + latest + ",1,SESSION,1");
		simStore.set(profile, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, Integer.toString(daysAfter));
	}
}
