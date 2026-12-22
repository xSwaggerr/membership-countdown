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
		all.addAll(Arrays.asList(pluginOffAndOn(), restartWhilePluginOff(), offForTwoDays(), separateCharacters(),
			singleRollover(), droppedRolloverEstimate(), v122Observation(), reportedLifecycle()));
		all.addAll(Arrays.asList(hopStaleThenZero(), slowHop(), connectionLoss(), genuineExpiry(), profileSwitchEvents(),
			prolongedZero(), estimatedMismatch(), unreadableData(), manualConfirmedZero(), manualTemporaryZero()));
		all.addAll(Arrays.asList(earlyBondAfterExpiry(), bondBeforeSafetyBoundary(), pendingBondSurvivesRestart(),
			incompatibleBondDays()));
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
				c.tooltipContains("Status: Provisional");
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
				c.tooltipContains("Based on Bond or membership activation.");
			})
			.at(firstDrop, "11-12. first rollover re-anchors", c ->
			{
				c.setDays(13);
				c.confidence(Confidence.PROVISIONAL);
				c.accepted(1);
				c.expiry(S + firstDrop + 13 * DAY);
				c.countdown(13 * DAY);
				c.tooltipContains("re-anchored to a day change");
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
				c.notifiedInAll("likely expired", "reports 3 days of", "reports 1 day of", "Membership renewed");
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
			// 1.3.1: an established estimate is kept after one missed day change, with less confidence; until
			// 1.3.0 it was dropped to whole days here.
			.at(predicted + 601, "no drop: kept as provisional, same expiration", c ->
			{
				c.confidence(Confidence.PROVISIONAL);
				c.countdown(4 * DAY - 601);
				c.accepted(2);
				c.tooltipContains("Learning progress: on hold</br>A predicted day change did not come;</br>"
					+ "kept from earlier day changes.");
				c.tooltipLacks("Next expected day change");
			})
			.at(predicted + DAY + 60, "still no drop a day later: the game's days no longer fit, whole days", c ->
			{
				c.confidence(Confidence.INSUFFICIENT_DATA);
				c.line("5 days left");
				c.tooltipContains("Previous estimate dropped:</br>The game's day count did not match it.");
			})
			.build();
	}

	static AcceleratedScenario inconsistentRollovers()
	{
		return AcceleratedScenario.builder("Inconsistent rollover times")
			.days(5)
			.seed(observations("1|0|6,5," + (S + 150 - DAY) + ",1,SESSION,1", 5))
			.at(0, "one rollover: provisional", c ->
			{
				c.confidence(Confidence.PROVISIONAL);
				c.countdown(4 * DAY + 150);
			})
			.at(150 + 2 * HOUR, "next drop 2 h off: re-anchored, never Estimated", c ->
			{
				c.setDays(4);
				c.accepted(2);
				c.confidence(Confidence.PROVISIONAL);
				c.countdown(4 * DAY);
				c.tooltipContains("Re-anchored to the latest day change");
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
				c.tooltipContains("Status: Learning");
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

	/** Simulated Bond: settled non-member session, redemption at 240 s, relog with 14 days at 409 s. */
	private static void bondAndRelog(AcceleratedScenario.Builder b)
	{
		b.at(240, "Bond redeemed", c -> c.redemption(14))
			.at(409, "relog with 14 days", c ->
			{
				c.relog(14, 14);
				c.confidence(Confidence.PROVISIONAL);
				c.activation(S + 240);
			});
	}

	/** Provisional from the redemption, with the time that passed counted. */
	private static void stillFromRedemption(AcceleratedRunner.Context c)
	{
		c.confidence(Confidence.PROVISIONAL);
		c.activation(S + 240);
		c.countdown(S + 240 + 14 * DAY - c.now());
		c.tooltipContains("Based on Bond or membership activation.");
		c.notified("", 0);
	}

	static AcceleratedScenario pluginOffAndOn()
	{
		AcceleratedScenario.Builder b = AcceleratedScenario.builder("Plugin turned off and on (simulated, same object)");
		bondAndRelog(b);
		return b.at(409 + HOUR, "plugin off", AcceleratedRunner.Context::pluginOff)
			.at(409 + 2 * HOUR, "plugin on", c ->
			{
				c.pluginOn();
				stillFromRedemption(c);
			})
			.at(409 + 2 * HOUR + 300, "settled again: nothing reset", AcceleratedScenarios::stillFromRedemption)
			.build();
	}

	static AcceleratedScenario restartWhilePluginOff()
	{
		AcceleratedScenario.Builder b = AcceleratedScenario.builder("Client restart while the plugin is off (simulated)");
		bondAndRelog(b);
		return b.at(409 + HOUR, "plugin off", AcceleratedRunner.Context::pluginOff)
			.at(409 + 2 * HOUR, "relog while off; days 0 at first", c -> c.serverDays(0))
			.at(409 + 2 * HOUR + 30, "days arrive while off", c -> c.serverDays(14))
			.at(409 + 3 * HOUR, "simulated restart, plugin on while logged in", c ->
			{
				c.reload();
				stillFromRedemption(c);
			})
			.build();
	}

	static AcceleratedScenario offForTwoDays()
	{
		AcceleratedScenario.Builder b = AcceleratedScenario.builder("Plugin off for 2 days, rollovers missed");
		bondAndRelog(b);
		return b.at(409 + HOUR, "plugin off", AcceleratedRunner.Context::pluginOff)
			.at(240 + DAY + 7, "game drops to 13 while off", c -> c.serverDays(13))
			.at(240 + 2 * DAY + 7, "game drops to 12 while off", c -> c.serverDays(12))
			.at(240 + 2 * DAY + 3 * HOUR, "plugin on", c ->
			{
				c.pluginOn();
				stillFromRedemption(c);
				c.accepted(0);
			})
			.build();
	}

	static AcceleratedScenario separateCharacters()
	{
		String other = "1|0|31,30," + (S - 5 * HOUR) + ",1,SESSION,1";
		AcceleratedScenario.Builder b = AcceleratedScenario.builder("Each character keeps its own data")
			.seed((store, profile, start) ->
			{
				String second = AcceleratedRunner.otherProfile(profile);
				store.set(second, AccountMembershipStore.SMART_TRACKING_KEY, other);
				store.set(second, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "30");
			});
		bondAndRelog(b);
		return b.at(409 + HOUR, "plugin off and on", c ->
			{
				c.pluginOff();
				c.pluginOn();
				stillFromRedemption(c);
				c.check("second character untouched", other, c.otherSim(AccountMembershipStore.SMART_TRACKING_KEY));
				c.check("second character's days untouched", "30", c.otherSim(AccountMembershipStore.LAST_KNOWN_DAYS_KEY));
			})
			.build();
	}

	static AcceleratedScenario singleRollover()
	{
		return AcceleratedScenario.builder("First rollover gives a provisional countdown")
			.days(14)
			.seed(observations("1|0|", 14))
			.at(0, "learning: whole days", c ->
			{
				c.confidence(Confidence.LEARNING);
				c.line("14 days left");
			})
			.at(600, "first live rollover", c ->
			{
				c.setDays(13);
				c.confidence(Confidence.PROVISIONAL);
				c.countdown(13 * DAY);
				c.expiry(S + 600 + 13 * DAY);
				c.tooltipContains("Status: Provisional");
				c.tooltipContains("Based on the first observed day change.");
				c.tooltipContains("Day changes seen live: 1");
			})
			.at(600 + 6 * HOUR, "time passes", c -> c.countdown(13 * DAY - 6 * HOUR))
			.at(600 + DAY + 60, "second rollover at the same time", c ->
			{
				c.setDays(12);
				c.confidence(Confidence.ESTIMATED);
				c.countdown(12 * DAY);
				c.tooltipContains("Status: Estimated");
				c.tooltipContains("Day changes seen live: 2");
			})
			.build();
	}

	static AcceleratedScenario droppedRolloverEstimate()
	{
		return AcceleratedScenario.builder("Predicted rollover missing after the first one")
			.days(14)
			.seed(observations("1|0|", 14))
			.at(600, "first live rollover", c ->
			{
				c.setDays(13);
				c.confidence(Confidence.PROVISIONAL);
			})
			.at(600 + DAY + 11 * 60, "no drop by the prediction + grace", c ->
			{
				c.confidence(Confidence.INSUFFICIENT_DATA);
				c.line("13 days left");
				c.accepted(1);
				c.tooltipContains("Previous estimate dropped:</br>A predicted rollover did not happen.");
			})
			.at(600 + DAY + 3 * HOUR, "a later live rollover re-anchors", c ->
			{
				c.setDays(12);
				c.confidence(Confidence.PROVISIONAL);
				c.countdown(12 * DAY);
				c.tooltipContains("Re-anchored to the latest day change");
			})
			.build();
	}

	static AcceleratedScenario v122Observation()
	{
		return AcceleratedScenario.builder("V1.2.2 single observation reused")
			.days(13)
			.seed(observations("1|0|14,13," + (S - 2 * HOUR) + ",1,SESSION,1", 13))
			.at(0, "provisional at once", c ->
			{
				c.confidence(Confidence.PROVISIONAL);
				c.countdown(13 * DAY - 2 * HOUR);
				c.accepted(1);
				c.tooltipContains("Based on the first observed day change.");
			})
			.build();
	}

	static AcceleratedScenario reportedLifecycle()
	{
		AcceleratedScenario.Builder b = AcceleratedScenario.builder("Reported lifecycle: Bond, off, restart, on (simulated)");
		bondAndRelog(b);
		return b.at(409 + 2 * HOUR, "plugin off about an hour before an update", AcceleratedRunner.Context::pluginOff)
			.at(409 + 3 * HOUR, "update: logged out, client restarted, plugin still off", c -> c.serverDays(0))
			.at(409 + 3 * HOUR + 2400, "logged in again with the plugin off", c -> c.serverDays(14))
			.at(409 + 3 * HOUR + 2700, "plugin on while logged in", c ->
			{
				c.reload();
				stillFromRedemption(c);
			})
			.at(240 + DAY + 7, "first rollover at the redemption's time", c ->
			{
				c.setDays(13);
				c.confidence(Confidence.PROVISIONAL);
				c.countdown(13 * DAY); // re-anchored: rollover + 13 days
				c.tooltipContains("Based on activation, re-anchored to a day change.");
			})
			.build();
	}

	private static final String ESTIMATED_14 = "1|0|16,15," + (S - HOUR - DAY) + ",1,SESSION,1;15,14," + (S - HOUR) + ",1,SESSION,1";

	/** Nothing a false expiry or renewal would change has changed. */
	private static void nothingLost(AcceleratedRunner.Context c, String smart)
	{
		c.saved(AccountMembershipStore.SMART_TRACKING_KEY, smart);
		c.saved(AccountMembershipStore.EXPIRED_AT_KEY, null);
		c.saved(AccountMembershipStore.INACTIVE_AT_KEY, null);
		c.notified("", 0);
	}

	static AcceleratedScenario hopStaleThenZero()
	{
		return AcceleratedScenario.builder("World hop: old days, then 0 while loading")
			.days(14)
			.seed(observations(ESTIMATED_14, 14))
			.at(200, "HOPPING; refreshes still read the old 14", c ->
			{
				c.gameState(net.runelite.api.GameState.HOPPING);
				c.refresh();
				c.refresh();
			})
			.at(203, "LOADING; the client cleared the value to 0", c ->
			{
				c.gameState(net.runelite.api.GameState.LOADING);
				c.setDays(0);
				c.refresh();
			})
			.at(205, "LOGGED_IN, then the new world's 14", c ->
			{
				c.gameState(net.runelite.api.GameState.LOGGED_IN);
				c.refresh();
				c.setDays(14);
			})
			.at(400, "no false expiry, renewal or data loss", c ->
			{
				nothingLost(c, ESTIMATED_14);
				c.confidence(Confidence.ESTIMATED);
				c.countdown(14 * DAY - HOUR - 400);
			})
			.build();
	}

	static AcceleratedScenario slowHop()
	{
		return AcceleratedScenario.builder("Slow world hop, value a minute late")
			.days(14)
			.seed(observations("1|0|15,14," + (S - HOUR) + ",1,SESSION,1", 14))
			.at(200, "HOPPING", c -> c.gameState(net.runelite.api.GameState.HOPPING))
			.at(215, "LOADING with 0", c ->
			{
				c.gameState(net.runelite.api.GameState.LOADING);
				c.setDays(0);
			})
			.at(225, "LOGGED_IN, value still 0", c -> c.gameState(net.runelite.api.GameState.LOGGED_IN))
			.at(285, "value back", c -> c.setDays(14))
			.at(500, "nothing lost", c ->
			{
				nothingLost(c, "1|0|15,14," + (S - HOUR) + ",1,SESSION,1");
				c.confidence(Confidence.PROVISIONAL);
			})
			.build();
	}

	static AcceleratedScenario connectionLoss()
	{
		return AcceleratedScenario.builder("Connection lost and reconnected")
			.days(14)
			.seed(observations(ESTIMATED_14, 14))
			.at(300, "connection lost; value reads 0", c ->
			{
				c.gameState(net.runelite.api.GameState.CONNECTION_LOST);
				c.setDays(0);
			})
			.at(330, "reconnected", c -> c.gameState(net.runelite.api.GameState.LOGGED_IN))
			.at(333, "value back", c -> c.setDays(14))
			.at(600, "nothing lost", c -> nothingLost(c, ESTIMATED_14))
			.build();
	}

	static AcceleratedScenario genuineExpiry()
	{
		return AcceleratedScenario.builder("Genuine expiry in a settled session, then renewal")
			.days(1)
			.seed(observations("1|0|2,1," + (S + 600 - DAY) + ",1,SESSION,1", 1))
			.at(300, "settled, last day", c -> c.confidence(Confidence.PROVISIONAL))
			.at(605, "the game ends membership live", c ->
			{
				c.setDays(0);
				c.line("Expired");
				c.checkTrue("expiry marker saved", c.sim(AccountMembershipStore.EXPIRED_AT_KEY) != null, null);
			})
			.at(4000, "renewed; seen at the next login", c ->
			{
				c.relog(14, 14);
				c.saved(AccountMembershipStore.EXPIRED_AT_KEY, null);
				c.notified("Membership renewed", 1);
				c.accepted(0);
			})
			.build();
	}

	static AcceleratedScenario profileSwitchEvents()
	{
		String smart = "1|0|15,14," + (S - HOUR) + ",1,SESSION,1";
		String other = "1|0|31,30," + (S - 5 * HOUR) + ",1,SESSION,1";
		return AcceleratedScenario.builder("Profile switch and other characters' settings events")
			.days(14)
			.seed((store, profile, start) ->
			{
				store.set(profile, AccountMembershipStore.SMART_TRACKING_KEY, smart);
				store.set(profile, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
				store.set(AcceleratedRunner.otherProfile(profile), AccountMembershipStore.SMART_TRACKING_KEY, other);
			})
			.at(200, "profile switch values and another character's values arrive", c ->
			{
				c.configEvent(null, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
				c.configEvent(null, MembershipCountdownConfig.EXPIRY_DATE_KEY, "2031-01-01");
				c.configEvent(null, MembershipCountdownConfig.RESET_SMART_KEY, "true");
				c.configEvent("rsprofile.other", MembershipCountdownConfig.TRACKING_MODE_KEY, "AUTOMATIC");
			})
			.at(201, "nothing changed for either character", c ->
			{
				c.saved(MembershipCountdownConfig.TRACKING_MODE_KEY, null);
				c.saved(MembershipCountdownConfig.EXPIRY_DATE_KEY, null);
				c.saved(AccountMembershipStore.SMART_TRACKING_KEY, smart);
				c.check("other character untouched", other, c.otherSim(AccountMembershipStore.SMART_TRACKING_KEY));
				c.status(TrackingStatus.SMART_PROVISIONAL);
				c.check("no settings chat", 0, c.chats(""));
			})
			.build();
	}

	static AcceleratedScenario prolongedZero()
	{
		return AcceleratedScenario.builder("Zero for over 2 minutes after login")
			.days(14)
			.seed(observations(ESTIMATED_14, 14))
			.at(100, "relog; the value stays 0", c -> c.relog(0, 0))
			.at(250, "still 0 after the settle time", c -> c.status(TrackingStatus.NO_ACTIVE_MEMBERSHIP))
			.at(260, "value arrives and fits the estimate", c -> c.setDays(14))
			.at(400, "nothing lost", c ->
			{
				nothingLost(c, ESTIMATED_14);
				c.confidence(Confidence.ESTIMATED);
			})
			.build();
	}

	static AcceleratedScenario estimatedMismatch()
	{
		return AcceleratedScenario.builder("Estimated no longer fits the game's days")
			.days(10)
			.seed(observations(ESTIMATED_14, 10))
			.at(0, "dropped with a reason; whole days", c ->
			{
				c.confidence(Confidence.INSUFFICIENT_DATA);
				c.status(TrackingStatus.SMART_INSUFFICIENT_DATA);
				c.line("10 days left");
				c.accepted(2);
				c.tooltipContains("Previous estimate dropped:</br>The game's day count did not match it.");
			})
			.at(3 * HOUR, "a live rollover recovers", c ->
			{
				c.setDays(9);
				c.confidence(Confidence.PROVISIONAL);
				c.countdown(9 * DAY);
			})
			.build();
	}

	static AcceleratedScenario unreadableData()
	{
		String unreadable = "9|0|from,a,newer|version";
		return AcceleratedScenario.builder("Unreadable saved data is kept")
			.days(14)
			.seed(observations(unreadable, 14))
			.at(0, "copy kept, learning", c ->
			{
				c.saved(AccountMembershipStore.SMART_TRACKING_UNREADABLE_KEY, unreadable);
				c.confidence(Confidence.LEARNING);
				c.line("14 days left");
				c.tooltipContains("Saved data could not be read; a copy was kept.");
			})
			.at(600, "a live rollover is saved; the copy stays", c ->
			{
				c.setDays(13);
				c.confidence(Confidence.PROVISIONAL);
				c.saved(AccountMembershipStore.SMART_TRACKING_UNREADABLE_KEY, unreadable);
			})
			.build();
	}

	/** Simulated Manual mode with an expiration 14 days after the scenario start (UTC). */
	private static AcceleratedScenario.Seed manualExpiration()
	{
		return (store, profile, start) ->
		{
			java.time.LocalDateTime end = java.time.LocalDateTime.ofEpochSecond(start + 14 * DAY, 0, java.time.ZoneOffset.UTC);
			store.set(profile, MembershipCountdownConfig.TRACKING_MODE_KEY, "MANUAL");
			store.set(profile, MembershipCountdownConfig.EXPIRY_DATE_KEY, end.toLocalDate().toString());
			store.set(profile, MembershipCountdownConfig.EXPIRY_TIME_KEY, end.toLocalTime().toString() + ":00");
			store.set(profile, MembershipCountdownConfig.TIME_ZONE_KEY, "UTC");
			store.set(profile, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
		};
	}

	static AcceleratedScenario manualConfirmedZero()
	{
		return AcceleratedScenario.builder("Manual date while the game confirms 0 days")
			.days(0)
			.seed(manualExpiration())
			.at(30, "0 not yet confirmed: no warning", c -> c.status(TrackingStatus.MANUAL_CONFIGURED))
			.at(130, "0 confirmed in a settled session: outdated", c ->
			{
				c.status(TrackingStatus.MANUAL_OUTDATED);
				c.notified("fewer membership days", 1);
			})
			.build();
	}

	static AcceleratedScenario manualTemporaryZero()
	{
		return AcceleratedScenario.builder("Manual date through a hop's temporary 0")
			.days(14)
			.seed(manualExpiration())
			.at(200, "hop with 0 while loading", c ->
			{
				c.gameState(net.runelite.api.GameState.HOPPING);
				c.refresh();
				c.gameState(net.runelite.api.GameState.LOADING);
				c.setDays(0);
				c.gameState(net.runelite.api.GameState.LOGGED_IN);
			})
			.at(260, "value back", c -> c.setDays(14))
			.at(500, "no warning", c ->
			{
				c.status(TrackingStatus.MANUAL_CONFIGURED);
				c.notified("", 0);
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

	// --- Bond redemption after a confirmed expiry, before the 2-minute settle time (fixed in 1.3.1) ---

	/** When the simulated client restarts into an F2P world; redemption times count from here. */
	private static final long RESTART = 100;

	/** Confirmed expired character with six accepted live day changes, restarted at {@link #RESTART} with 0 days. */
	private static AcceleratedScenario.Builder expiredAndRestarted(String name)
	{
		long ended = S - 1500;
		StringBuilder old = new StringBuilder("1|0|");
		for (int left = 6; left >= 1; left--)
		{
			old.append(left < 6 ? ";" : "").append(left + 1).append(',').append(left).append(',')
				.append(ended - left * DAY).append(",1,SESSION,1");
		}
		return AcceleratedScenario.builder(name)
			.seed((store, profile, start) ->
			{
				store.set(profile, AccountMembershipStore.SMART_TRACKING_KEY, old.toString());
				store.set(profile, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "1");
				store.set(profile, AccountMembershipStore.EXPIRED_AT_KEY, Long.toString(ended));
			})
			.at(RESTART, "client restart into an F2P world: still Expired", c ->
			{
				c.reload();
				c.status(TrackingStatus.EXPIRED);
				c.line("Expired");
				c.accepted(6);
			});
	}

	/** The new period replaced the old one, without any estimate. */
	private static void learningWithoutEstimate(AcceleratedRunner.Context c, int days)
	{
		c.confidence(Confidence.LEARNING);
		c.status(TrackingStatus.SMART_LEARNING);
		c.line(days + " days left");
		c.activation(0);
		c.expiry(-1);
		c.observations(0);
		c.pending(null);
		c.saved(AccountMembershipStore.EXPIRED_AT_KEY, null);
	}

	static AcceleratedScenario earlyBondAfterExpiry()
	{
		long redeemed = RESTART + 92;
		long relog = redeemed + 61;
		return expiredAndRestarted("Early Bond redemption after confirmed expiry")
			.at(redeemed, "redemption 92 s into the session: pending from that moment", c ->
			{
				c.redemption(14);
				c.pending((S + redeemed) + ",14");
				c.status(TrackingStatus.MEMBERSHIP_PENDING);
				c.line("None");
				c.accepted(6);
			})
			.at(relog, "members' world, 14 days: provisional from the redemption, old period cleared", c ->
			{
				c.relog(14, 14);
				c.confidence(Confidence.PROVISIONAL);
				c.status(TrackingStatus.SMART_PROVISIONAL);
				c.activation(S + redeemed);
				c.expiry(S + redeemed + 14 * DAY);
				c.countdown(14 * DAY - 61);
				c.observations(0);
				c.pending(null);
				c.saved(AccountMembershipStore.EXPIRED_AT_KEY, null);
				c.saved(AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
				c.notified("Membership renewed", 1);
			})
			.at(relog + 130, "unchanged once the new session settled", c ->
			{
				c.status(TrackingStatus.SMART_PROVISIONAL);
				c.expiry(S + redeemed + 14 * DAY);
			})
			.build();
	}

	static AcceleratedScenario bondBeforeSafetyBoundary()
	{
		return expiredAndRestarted("Bond redemption before the 60 s safety boundary")
			.at(RESTART + 59, "redemption 59 s into the session: not used", c ->
			{
				c.redemption(14);
				c.pending(null);
				c.status(TrackingStatus.EXPIRED);
			})
			.at(RESTART + 150, "14 days: a new period in Learning", c ->
			{
				c.relog(14, 14);
				learningWithoutEstimate(c, 14);
			})
			.build();
	}

	static AcceleratedScenario pendingBondSurvivesRestart()
	{
		long redeemed = RESTART + 92;
		return expiredAndRestarted("Early Bond redemption survives a client restart")
			.at(redeemed, "redemption 92 s into the session", c ->
			{
				c.redemption(14);
				c.pending((S + redeemed) + ",14");
			})
			.at(redeemed + 1800, "client restart before the days arrive", c ->
			{
				c.reload();
				c.pending((S + redeemed) + ",14");
				c.status(TrackingStatus.MEMBERSHIP_PENDING);
			})
			.at(redeemed + 1900, "14 days: provisional from the redemption", c ->
			{
				c.relog(14, 14);
				c.confidence(Confidence.PROVISIONAL);
				c.status(TrackingStatus.SMART_PROVISIONAL);
				c.activation(S + redeemed);
				c.expiry(S + redeemed + 14 * DAY);
				c.countdown(14 * DAY - 1900);
				c.pending(null);
			})
			.build();
	}

	static AcceleratedScenario incompatibleBondDays()
	{
		long redeemed = RESTART + 92;
		return expiredAndRestarted("Early Bond redemption with incompatible days")
			.at(redeemed, "14-day redemption", c ->
			{
				c.redemption(14);
				c.pending((S + redeemed) + ",14");
			})
			.at(redeemed + 61, "the game reports 28 days: redemption time not used", c ->
			{
				c.relog(0, 28);
				learningWithoutEstimate(c, 28);
			})
			.build();
	}
}
