package com.membershipcountdown;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Developer-only: one scripted, automatically checked TEST MODE scenario. Steps run at virtual times
 * (seconds after the scenario start) on the real plugin; checks compare its actual state with the
 * expected one. Test sources only: never part of the release jar.
 */
final class AcceleratedScenario
{
	/** Writes the scenario's starting data into the simulated (TEST MODE) store. */
	interface Seed
	{
		void prepare(AccountMembershipStore simStore, String profile, long start);
	}

	interface Action
	{
		void run(AcceleratedRunner.Context context);
	}

	static final class Step
	{
		final long at;
		final String label;
		final Action action;

		Step(long at, String label, Action action)
		{
			this.at = at;
			this.label = label;
			this.action = action;
		}
	}

	final String name;
	final int initialDays;
	final Seed seed;
	final List<Step> steps;

	private AcceleratedScenario(String name, int initialDays, Seed seed, List<Step> steps)
	{
		this.name = name;
		this.initialDays = initialDays;
		this.seed = seed;
		this.steps = steps;
	}

	static Builder builder(String name)
	{
		return new Builder(name);
	}

	static final class Builder
	{
		private final String name;
		private int initialDays;
		private Seed seed = (store, profile, start) -> { };
		private final List<Step> steps = new ArrayList<>();

		private Builder(String name)
		{
			this.name = name;
		}

		/** Simulated membership days when the scenario starts. */
		Builder days(int days)
		{
			initialDays = days;
			return this;
		}

		Builder seed(Seed seed)
		{
			this.seed = seed;
			return this;
		}

		/** A step at {@code at} seconds after the start; steps at the same time keep their order. */
		Builder at(long at, String label, Action action)
		{
			steps.add(new Step(at, label, action));
			return this;
		}

		AcceleratedScenario build()
		{
			List<Step> sorted = new ArrayList<>(steps);
			sorted.sort(Comparator.comparingLong(s -> s.at)); // stable: same-time steps keep their order
			return new AcceleratedScenario(name, initialDays, seed, Collections.unmodifiableList(sorted));
		}
	}
}
