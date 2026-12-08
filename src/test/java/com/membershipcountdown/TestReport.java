package com.membershipcountdown;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Developer-only: results of an automated TEST MODE run. Test sources only. */
final class TestReport
{
	static final class ScenarioResult
	{
		final String name;
		int passed;
		int failed;
		String abortReason;

		ScenarioResult(String name)
		{
			this.name = name;
		}

		/** PASS only when checks actually ran and none failed. */
		boolean isPass()
		{
			return failed == 0 && passed > 0 && abortReason == null;
		}
	}

	private static final int MAX_LISTED_FAILURES = 25;

	final List<ScenarioResult> results = new ArrayList<>();
	final List<String> failures = new ArrayList<>();
	final List<String> notes = new ArrayList<>();
	String stopReason;
	long elapsedNanos;
	long virtualSeconds;

	ScenarioResult begin(String name)
	{
		ScenarioResult result = new ScenarioResult(name);
		results.add(result);
		return result;
	}

	int passed()
	{
		return results.stream().mapToInt(r -> r.passed).sum();
	}

	int failed()
	{
		return results.stream().mapToInt(r -> r.failed).sum();
	}

	boolean allPassed()
	{
		return stopReason == null && !results.isEmpty() && results.stream().allMatch(ScenarioResult::isPass);
	}

	String summaryLine()
	{
		long scenariosPassed = results.stream().filter(ScenarioResult::isPass).count();
		return (allPassed() ? "PASS" : stopReason != null ? "STOPPED" : "FAIL") + ": " + scenariosPassed + "/"
			+ results.size() + " scenarios, " + passed() + " checks passed, " + failed() + " failed, "
			+ String.format(Locale.ROOT, "%.1f", elapsedNanos / 1e9) + " s";
	}

	String format()
	{
		StringBuilder sb = new StringBuilder("Membership Countdown - Automated Test Report\n");
		for (ScenarioResult r : results)
		{
			sb.append("- ").append(r.name).append(": ").append(r.isPass() ? "PASS" : "FAIL")
				.append(" (").append(r.passed).append(" passed, ").append(r.failed).append(" failed)");
			if (r.abortReason != null)
			{
				sb.append(" - stopped early: ").append(r.abortReason);
			}
			sb.append('\n');
		}
		if (stopReason != null)
		{
			sb.append("Run stopped: ").append(stopReason).append('\n');
		}
		sb.append("Passed checks: ").append(passed()).append('\n')
			.append("Failed checks: ").append(failed()).append('\n')
			.append(String.format(Locale.ROOT, "Execution time: %.2f s (%.1f simulated days)%n",
				elapsedNanos / 1e9, virtualSeconds / 86400.0));
		for (String note : notes)
		{
			sb.append("Note: ").append(note).append('\n');
		}
		if (!failures.isEmpty())
		{
			sb.append("Failures:\n");
			failures.stream().limit(MAX_LISTED_FAILURES).forEach(f -> sb.append("  ").append(f).append('\n'));
			if (failures.size() > MAX_LISTED_FAILURES)
			{
				sb.append("  ... and ").append(failures.size() - MAX_LISTED_FAILURES).append(" more\n");
			}
		}
		sb.append("Verified plugin behavior: the real plugin's tracking logic produced the checked states, "
			+ "countdowns, observations, pending activations and notifications for the scripted inputs.\n")
			.append("Simulated server behavior (assumed, not verified): Bond days appear only after a relog; "
				+ "daily drops at scripted times; the final drop 52 s late; message texts as seen in one real redemption.\n")
			.append("Real-world uncertainties: whether membership days count from redemption or from the relog, "
				+ "when the real daily drop happens, and other message wordings.\n")
			.append("Covered by headless tests only: character switching, Manual and Automatic modes, setting "
				+ "changes while logged out, release jar contents.");
		return sb.toString();
	}
}
