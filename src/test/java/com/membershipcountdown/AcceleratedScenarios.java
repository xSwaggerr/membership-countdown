package com.membershipcountdown;

import com.membershipcountdown.SmartTracker.Confidence;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.runelite.api.ChatMessageType;

/**
 * Developer-only catalogue of automatically checked TEST MODE scenarios: the manual scenarios A-G (same
 * starting data, via {@link ExpirationScenario#prepare}), the full membership lifecycle, and extra edge
 * cases. Times are seconds after the scenario start. Test sources only: never part of the release jar.
 */
final class AcceleratedScenarios
{
	static final long DAY = CountdownFormatter.DAY;
	static final long HOUR = CountdownFormatter.HOUR;
	private static final long DELAY = ExpirationScenario.SERVER_DELAY;
	private static final long ACT = ExpirationScenario.ACTIVATION_DELAY;
	private static final long S = AcceleratedRunner.START;

	private AcceleratedScenarios()
	{
	}

	static List<AcceleratedScenario> all()
	{
		List<AcceleratedScenario> all = new ArrayList<>(Arrays.asList(a(), b(), c(), c2(), d(), e(), f(), g()));
		all.add(lifecycle());
		all.addAll(Arrays.asList(missedRollover(), inconsistentRollovers(), rolloverAtAnotherTime(),
			provisionalWithoutRollover(), zeroDuringHop(), zeroDuringLogin(), duplicateAndMultipleBonds(),
			invalidMessages(), loginMessageWithoutRedemption(), mismatchingDays(), stalePending(), extension(),
			reload()));
		return all;
	}

	private static AcceleratedScenario.Builder manual(ExpirationScenario scenario, int days)
	{
		return AcceleratedScenario.builder("Scenario " + scenario.name().substring(0, scenario.name().indexOf('_')))
			.days(days)
			.seed((store, profile, start) -> scenario.prepare(store, profile, start));
	}

	static AcceleratedScenario a()
	{
		long expiry = 60;
		return manual(ExpirationScenario.A_DELAYED_EXPIRY, 1)
			.at(0, "estimate shown", c ->
			{
				c.status(TrackingStatus.SMART_ESTIMATED);
				c.countdown(60);
			})
			.at(expiry - 1, "1 s left", c -> c.countdown(1))
			.at(expiry, "estimate reached", c ->
			{
				c.line("Likely expired");
				c.status(TrackingStatus.SMART_LIKELY_EXPIRED);
				c.notified("likely expired", 1);
			})
			.at(expiry + DELAY - 1, "never +24 h while the game lags", c -> c.line("Likely expired"))
			.at(expiry + DELAY, "game reports 0", c ->
			{
				c.setDays(0);
				c.line("Expired");
				c.status(TrackingStatus.EXPIRED);
				c.checkTrue("expiry marker saved", c.sim(AccountMembershipStore.EXPIRED_AT_KEY) != null, null);
				c.notified("likely expired", 1);
			})
			.build();
	}

	static AcceleratedScenario b()
	{
		return manual(ExpirationScenario.B_RENEWAL, 0)
			.at(0, "expired", c -> c.line("Expired"))
			.at(10, "renewed to 14 days", c ->
			{
				c.setDays(14);
				c.line("14 days left");
				c.saved(AccountMembershipStore.EXPIRED_AT_KEY, null);
				c.confidence(Confidence.LEARNING);
			})
			.at(15, "renewal notified once", c -> c.notified("Membership renewed: the game reports 14 days.", 1))
			.build();
	}

	static AcceleratedScenario c()
	{
		return manual(ExpirationScenario.C_WRONG_ESTIMATE, 1)
			.at(450, "30 s left", c -> c.countdown(30))
			.at(481, "estimate passed", c ->
			{
				c.line("Likely expired");
				c.notified("likely expired", 1);
			})
			.at(1081, "10-minute grace over: estimate discarded", c ->
			{
				c.confidence(Confidence.INSUFFICIENT_DATA);
				c.line("1 day left");
			})
			.build();
	}

	static AcceleratedScenario c2()
	{
		return manual(ExpirationScenario.C2_LATE_LOGIN, 1)
			.at(61, "estimate passed", c -> c.line("Likely expired"))
			.at(601, "still within the grace", c -> c.line("Likely expired"))
			.at(661, "discarded after the grace", c ->
			{
				c.confidence(Confidence.INSUFFICIENT_DATA);
				c.line("1 day left");
			})
			.build();
	}

	static AcceleratedScenario d()
	{
		long predicted = 150;
		return manual(ExpirationScenario.D_DELAYED_DAILY_ROLLOVER, 5)
			.at(0, "estimate", c -> c.countdown(4 * DAY + predicted))
			.at(predicted, "predicted drop, game still 5", c -> c.countdown(4 * DAY))
			.at(predicted + 30, "never +24 h", c -> c.countdown(4 * DAY - 30))
			.at(predicted + DELAY - 1, "never +24 h", c -> c.countdown(4 * DAY - DELAY + 1))
			.at(predicted + DELAY, "late drop re-anchors", c ->
			{
				c.setDays(4);
				c.countdown(4 * DAY);
				c.saved(AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "4");
				c.accepted(3);
			})
			.build();
	}

	static AcceleratedScenario e()
	{
		return manual(ExpirationScenario.E_LIVE_ACTIVATION, 0)
			.at(0, "simulated non-member shows None", c -> c.line("None"))
			.at(ACT, "days appear live", c ->
			{
				c.setDays(14);
				c.confidence(Confidence.PROVISIONAL);
				c.activation(S + ACT);
				c.countdown(14 * DAY);
			})
			.at(ACT + 1, "counting down", c ->
			{
				c.countdown(14 * DAY - 1);
				c.tooltipContains("Smart Tracking - Provisional");
				c.notified("", 0);
			})
			.build();
	}

	static AcceleratedScenario f()
	{
		return manual(ExpirationScenario.F_STALE_RECOVERY, 0)
			.at(0, "stale rollover present", c -> c.accepted(1))
			.at(ACT, "Bond after an unseen expiry", c ->
			{
				c.setDays(14);
				c.observations(0);
				c.confidence(Confidence.PROVISIONAL);
				c.countdown(14 * DAY);
				c.notified("Membership renewed", 1);
			})
			.build();
	}

	static AcceleratedScenario g()
	{
		return manual(ExpirationScenario.G_REAL_BOND, 0)
			.at(ACT, "redemption message, days stay 0", c ->
			{
				c.redemption(14);
				c.pending((S + ACT) + ",14");
				c.status(TrackingStatus.MEMBERSHIP_PENDING);
				c.line("None"); // the simulated state, never the real character's membership
			})
			.at(ACT + 169, "relog: login message, then 14 days", c ->
			{
				c.relog(14, 14);
				c.confidence(Confidence.PROVISIONAL);
				c.activation(S + ACT);
				c.countdown(14 * DAY - 169);
				c.pending(null);
				c.notified("", 0);
			})
			.build();
	}

	/** Steps 1-26 of a complete Bond membership, about 14 simulated days. */
	static AcceleratedScenario lifecycle()
	{
		long redeemed = 240;
		long relog = redeemed + 169;
		long firstDrop = redeemed + DAY - HOUR; // simulated server: drops 1 h before the redemption time of day
		long expiry = firstDrop + 13 * DAY;
		long renewal = expiry + 600;
		AcceleratedScenario.Builder b = AcceleratedScenario.builder("Full membership lifecycle")
			.at(0, "1. no membership", c ->
			{
				c.line("None");
				c.status(TrackingStatus.WAITING_FOR_GAME_DATA);
			})
			.at(121, "2. session settled", c -> c.status(TrackingStatus.NO_ACTIVE_MEMBERSHIP))
			.at(redeemed, "3-6. redemption message; MESBOX ignored; days stay 0; pending", c ->
			{
				c.redemption(14);
				c.pending((S + redeemed) + ",14");
				c.status(TrackingStatus.MEMBERSHIP_PENDING);
				c.line("None");
				c.saved(AccountMembershipStore.LAST_KNOWN_DAYS_KEY, null);
				c.notified("", 0);
			})
			.at(relog, "7-10. relog, login message, 14 days, provisional from the redemption", c ->
			{
				c.relog(14, 14);
				c.confidence(Confidence.PROVISIONAL);
				c.activation(S + redeemed);
				c.countdown(14 * DAY - 169);
				c.pending(null);
				c.tooltipContains("Estimated from membership activation.");
			})
			.at(firstDrop, "11-12. first rollover re-anchors", c ->
			{
				c.setDays(13);
				c.confidence(Confidence.PROVISIONAL);
				c.accepted(1);
				c.expiry(S + firstDrop + 13 * DAY);
				c.countdown(13 * DAY);
				c.tooltipContains("re-anchored to a live rollover");
			})
			.at(firstDrop + DAY, "13-14. second rollover: Estimated", c ->
			{
				c.setDays(12);
				c.confidence(Confidence.ESTIMATED);
				c.countdown(12 * DAY);
			})
			.at(firstDrop + DAY + 12 * HOUR, "15. counting down between drops", c -> c.countdown(11 * DAY + 12 * HOUR));
		for (int left = 11; left >= 1; left--)
		{
			int value = left;
			b.at(firstDrop + (13 - left) * DAY, "15. daily drop to " + left, c ->
			{
				c.setDays(value);
				c.confidence(Confidence.ESTIMATED);
				c.countdown(value * DAY);
				if (value == 3)
				{
					c.notified("reports 3 days of", 1);
				}
				if (value == 1)
				{
					c.notified("reports 1 day of", 1);
				}
			});
		}
		return b
			.at(expiry - 1, "16-17. warnings sent exactly once", c ->
			{
				c.countdown(1);
				c.notified("reports 3 days of", 1);
				c.notified("reports 1 day of", 1);
			})
			.at(expiry, "18-19. estimate reached: Likely expired", c ->
			{
				c.line("Likely expired");
				c.status(TrackingStatus.SMART_LIKELY_EXPIRED);
				c.notified("likely expired", 1);
			})
			.at(expiry + DELAY - 1, "20. game 52 s late: still Likely expired", c -> c.line("Likely expired"))
			.at(expiry + DELAY, "21-22. days reach 0: Expired", c ->
			{
				c.setDays(0);
				c.line("Expired");
				c.status(TrackingStatus.EXPIRED);
				c.checkTrue("expiry marker saved", c.sim(AccountMembershipStore.EXPIRED_AT_KEY) != null, null);
			})
			.at(renewal, "23. renewal: redemption message", c ->
			{
				c.redemption(14);
				c.pending((S + renewal) + ",14");
				c.status(TrackingStatus.MEMBERSHIP_PENDING);
			})
			.at(renewal + 300, "24-26. relog: old observations cleared, new provisional, notified once", c ->
			{
				c.relog(14, 14);
				c.observations(0);
				c.confidence(Confidence.PROVISIONAL);
				c.activation(S + renewal);
				c.countdown(14 * DAY - 300);
				c.saved(AccountMembershipStore.EXPIRED_AT_KEY, null);
				c.notified("Membership renewed: the game reports 14 days.", 1);
			})
			.at(renewal + 360, "notification totals", c ->
			{
				c.notified("likely expired", 1);
				c.notified("reports 3 days of", 1);
				c.notified("reports 1 day of", 1);
				c.notified("", 4);
			})
			.build();
	}

	/** Two accepted rollovers 24 h apart, the latest at {@code latest} (absolute), leaving {@code daysAfter}. */
	private static String learned(long latest, int daysAfter)
	{
		return "1|0|" + (daysAfter + 2) + "," + (daysAfter + 1) + "," + (latest - DAY) + ",1,SESSION,1;"
			+ (daysAfter + 1) + "," + daysAfter + "," + latest + ",1,SESSION,1";
	}

	private static AcceleratedScenario.Seed observations(String smart, int lastKnownDays)
	{
		return (store, profile, start) ->
		{
			store.set(profile, AccountMembershipStore.SMART_TRACKING_KEY, smart);
			store.set(profile, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, Integer.toString(lastKnownDays));
		};
	}

	static AcceleratedScenario missedRollover()
	{
		long predicted = 1000;
		return AcceleratedScenario.builder("Missed rollover")
			.days(5)
			.seed(observations(learned(S + predicted - DAY, 5), 5))
			.at(0, "estimated", c -> c.confidence(Confidence.ESTIMATED))
			.at(predicted + 599, "within the grace", c ->
			{
				c.confidence(Confidence.ESTIMATED);
				c.countdown(4 * DAY - 599);
			})
			.at(predicted + 601, "no drop: whole days", c ->
			{
				c.confidence(Confidence.INSUFFICIENT_DATA);
				c.line("5 days left");
			})
			.build();
	}

	static AcceleratedScenario inconsistentRollovers()
	{
		return AcceleratedScenario.builder("Inconsistent rollover times")
			.days(5)
			.seed(observations("1|0|6,5," + (S + 150 - DAY) + ",1,SESSION,1", 5))
			.at(0, "one rollover", c -> c.confidence(Confidence.ROLLOVER_OBSERVED))
			.at(150 + 2 * HOUR, "next drop 2 h off", c ->
			{
				c.setDays(4);
				c.accepted(2);
				c.confidence(Confidence.INSUFFICIENT_DATA);
				c.line("4 days left");
			})
			.build();
	}

	static AcceleratedScenario rolloverAtAnotherTime()
	{
		long drop = ACT + 20 * HOUR; // 4 h earlier than the activation's time of day
		return AcceleratedScenario.builder("Early rollover re-anchors a provisional estimate")
			.at(ACT, "live activation", c ->
			{
				c.setDays(14);
				c.confidence(Confidence.PROVISIONAL);
			})
			.at(drop, "first drop 4 h early", c ->
			{
				c.setDays(13);
				c.confidence(Confidence.PROVISIONAL);
				c.expiry(S + drop + 13 * DAY);
				c.countdown(13 * DAY);
			})
			.at(drop + DAY, "second drop at the corrected time", c ->
			{
				c.setDays(12);
				c.confidence(Confidence.ESTIMATED);
				c.countdown(12 * DAY);
			})
			.build();
	}

	static AcceleratedScenario provisionalWithoutRollover()
	{
		return AcceleratedScenario.builder("Provisional estimate invalidated")
			.at(ACT, "live activation", c -> c.setDays(14))
			.at(ACT + DAY + 11 * 60, "no drop by the prediction + grace", c ->
			{
				c.confidence(Confidence.LEARNING);
				c.activation(0);
				c.line("14 days left");
			})
			.build();
	}

	static AcceleratedScenario zeroDuringHop()
	{
		return AcceleratedScenario.builder("Temporary zero during a world hop")
			.days(14)
			.seed(observations("1|0|15,14," + (S - HOUR) + ",1,SESSION,1", 14))
			.at(200, "hop; the new world has not sent the days yet", c ->
			{
				c.serverDays(0);
				c.hop();
			})
			.at(230, "days arrive", c -> c.setDays(14))
			.at(400, "nothing lost", c ->
			{
				c.accepted(1);
				c.saved(AccountMembershipStore.INACTIVE_AT_KEY, null);
				c.saved(AccountMembershipStore.EXPIRED_AT_KEY, null);
				c.notified("", 0);
			})
			.build();
	}

	static AcceleratedScenario zeroDuringLogin()
	{
		return AcceleratedScenario.builder("Temporary zero during login")
			.days(14)
			.seed(observations("1|0|15,14," + (S - HOUR) + ",1,SESSION,1", 14))
			.at(200, "relog; days still 0", c ->
			{
				c.serverDays(0);
				c.relog(0, 0);
			})
			.at(260, "days arrive 60 s later", c -> c.setDays(14))
			.at(500, "nothing lost", c ->
			{
				c.accepted(1);
				c.saved(AccountMembershipStore.INACTIVE_AT_KEY, null);
				c.notified("", 0);
			})
			.build();
	}

	static AcceleratedScenario duplicateAndMultipleBonds()
	{
		return AcceleratedScenario.builder("Duplicate and multiple redemption messages")
			.at(240, "redemption", c -> c.redemption(14))
			.at(243, "the same message again", c ->
			{
				c.message(ChatMessageType.GAMEMESSAGE, "",
					"You've gained 14 days of membership.<br>Please log out before attempting to log into members' worlds.");
				c.pending((S + 240) + ",14");
			})
			.at(300, "a second Bond", c ->
			{
				c.redemption(14);
				c.pending((S + 240) + ",28");
			})
			.at(400, "relog with 28 days", c ->
			{
				c.relog(28, 28);
				c.confidence(Confidence.PROVISIONAL);
				c.expiry(S + 240 + 28 * DAY);
			})
			.build();
	}

	static AcceleratedScenario invalidMessages()
	{
		String text = "You've gained 14 days of membership.";
		return AcceleratedScenario.builder("Invalid and player-generated messages")
			.at(200, "none of these count", c ->
			{
				c.message(ChatMessageType.PUBLICCHAT, "Player", text);
				c.message(ChatMessageType.PRIVATECHAT, "Player", text);
				c.message(ChatMessageType.CLAN_CHAT, "Player", text);
				c.message(ChatMessageType.GAMEMESSAGE, "Player", text);
				c.message(ChatMessageType.MESBOX, "", text);
				c.message(ChatMessageType.GAMEMESSAGE, "", "Player: " + text);
				c.message(ChatMessageType.GAMEMESSAGE, "", text + " Free bonds here!");
				c.message(ChatMessageType.GAMEMESSAGE, "", "You've gained many days of membership.");
				c.message(ChatMessageType.GAMEMESSAGE, "",
					"@mes_hl_gre@You have gained 14 days of membership since you last logged in!</col>");
				c.pending(null);
				c.status(TrackingStatus.NO_ACTIVE_MEMBERSHIP);
			})
			.build();
	}

	static AcceleratedScenario loginMessageWithoutRedemption()
	{
		return AcceleratedScenario.builder("Login message without an observed redemption")
			.seed(observations("1|0|21,20," + (S - 40 * DAY) + ",1,SESSION,1", 20))
			.at(200, "settled without membership", c -> c.status(TrackingStatus.NO_ACTIVE_MEMBERSHIP))
			.at(3 * HOUR, "relog after an offline purchase", c ->
			{
				c.relog(14, 14);
				c.confidence(Confidence.LEARNING);
				c.observations(0);
				c.line("14 days left");
				c.tooltipContains("Smart Tracking - Learning");
				c.notified("Membership renewed", 1);
			})
			.build();
	}

	static AcceleratedScenario mismatchingDays()
	{
		return AcceleratedScenario.builder("Pending activation that disagrees with the game")
			.at(240, "redemption", c -> c.redemption(14))
			.at(400, "relog: the game reports 28", c ->
			{
				c.relog(28, 28);
				c.confidence(Confidence.LEARNING);
				c.pending(null);
			})
			.build();
	}

	static AcceleratedScenario stalePending()
	{
		return AcceleratedScenario.builder("Stale pending activation")
			.at(240, "redemption", c -> c.redemption(14))
			.at(240 + 14 * DAY - 1, "still pending", c -> c.pending((S + 240) + ",14"))
			.at(240 + 14 * DAY, "its days would have run out", c -> c.pending(null))
			.build();
	}

	static AcceleratedScenario extension()
	{
		return AcceleratedScenario.builder("Extension of active membership")
			.days(14)
			.seed(observations("1|0|15,14," + (S - HOUR) + ",1,SESSION,1", 14))
			.at(150, "redemption message while a member", c ->
			{
				c.redemption(14);
				c.pending(null);
			})
			.at(200, "days go up", c ->
			{
				c.setDays(28);
				c.notified("Membership increased by 14 days.", 1);
				c.confidence(Confidence.LEARNING);
				c.line("28 days left");
			})
			.build();
	}

	static AcceleratedScenario reload()
	{
		return AcceleratedScenario.builder("Persistence across a reload")
			.at(ACT, "live activation", c -> c.setDays(14))
			.at(ACT + HOUR, "client restart", c ->
			{
				c.reload();
				c.confidence(Confidence.PROVISIONAL);
				c.activation(S + ACT);
				c.countdown(14 * DAY - HOUR);
			})
			.build();
	}
}
