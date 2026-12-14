package com.membershipcountdown;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;

/**
 * Turns the user's date, time and time zone text into an absolute expiration instant.
 */
final class ExpirationParser
{
	private static final DateTimeFormatter DATE_FORMAT =
		DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);
	/** 24-hour, seconds optional (since 1.3.0): "18:30" is exactly "18:30:00". */
	private static final DateTimeFormatter TIME_FORMAT =
		DateTimeFormatter.ofPattern("HH:mm[:ss]").withResolverStyle(ResolverStyle.STRICT);

	/** Which field needs attention, with a short explanation for the tooltip. */
	enum Problem
	{
		DATE_MISSING("Expiration date is missing.", "Enter a date in YYYY-MM-DD format."),
		TIME_MISSING("Expiration time is missing.", "Use HH:mm or HH:mm:ss."),
		DATE_INVALID("Invalid expiration date.", "Use YYYY-MM-DD, for example 2027-02-17."),
		TIME_INVALID("Invalid expiration time.", "Use HH:mm or HH:mm:ss."),
		ZONE_INVALID("Invalid time zone.", "Use UTC or a valid region/offset."),
		TIME_SKIPPED("This time does not exist in that zone", "(skipped by a daylight saving change).");

		final String what;
		final String fix;

		Problem(String what, String fix)
		{
			this.what = what;
			this.fix = fix;
		}
	}

	private ExpirationParser()
	{
	}

	static Result parse(String date, String time, String zone)
	{
		date = trim(date);
		time = trim(time);
		zone = trim(zone);

		if (date.isEmpty() && time.isEmpty())
		{
			return Result.NOT_CONFIGURED;
		}
		if (date.isEmpty())
		{
			return Result.error(Problem.DATE_MISSING, "Expiration date is missing. Use YYYY-MM-DD.");
		}
		if (time.isEmpty())
		{
			// Never guess a time of day: without it the countdown could be off by up to 24 hours.
			return Result.error(Problem.TIME_MISSING, "Expiration time is missing. Use HH:mm or HH:mm:ss.");
		}

		LocalDate localDate;
		try
		{
			localDate = LocalDate.parse(date, DATE_FORMAT);
		}
		catch (DateTimeParseException e)
		{
			return Result.error(Problem.DATE_INVALID, "Invalid expiration date \"" + date + "\". Use YYYY-MM-DD.");
		}

		LocalTime localTime;
		try
		{
			localTime = LocalTime.parse(time, TIME_FORMAT);
		}
		catch (DateTimeParseException e)
		{
			return Result.error(Problem.TIME_INVALID, "Invalid expiration time \"" + time + "\". Use 24-hour HH:mm or HH:mm:ss.");
		}

		ZoneId zoneId;
		try
		{
			zoneId = ZoneId.of(zone.isEmpty() ? MembershipCountdownConfig.DEFAULT_TIME_ZONE : zone);
		}
		catch (DateTimeException e)
		{
			return Result.error(Problem.ZONE_INVALID, "Invalid time zone \"" + zone
				+ "\". Use UTC, a region such as Europe/London, or an offset such as +02:00.");
		}

		LocalDateTime localDateTime = LocalDateTime.of(localDate, localTime);
		if (zoneId.getRules().getValidOffsets(localDateTime).isEmpty())
		{
			return Result.error(Problem.TIME_SKIPPED, "The time " + time + " on " + date + " does not exist in " + zoneId
				+ " (skipped by a daylight saving change).");
		}

		// In a daylight-saving overlap (a repeated hour) the earlier offset is used.
		Instant expiry = ZonedDateTime.ofLocal(localDateTime, zoneId, null).toInstant();
		return Result.valid(expiry);
	}

	private static String trim(String value)
	{
		return value == null ? "" : value.trim();
	}

	static final class Result
	{
		static final Result NOT_CONFIGURED = new Result(null, null, null);

		private final Instant expiry;
		private final String error;
		private final Problem problem;

		private Result(Instant expiry, String error, Problem problem)
		{
			this.expiry = expiry;
			this.error = error;
			this.problem = problem;
		}

		static Result valid(Instant expiry)
		{
			return new Result(expiry, null, null);
		}

		static Result error(Problem problem, String error)
		{
			return new Result(null, error, problem);
		}

		/** The field that needs attention, or null when valid or not configured. */
		Problem getProblem()
		{
			return problem;
		}

		boolean isValid()
		{
			return expiry != null;
		}

		boolean isConfigured()
		{
			return this != NOT_CONFIGURED;
		}

		/** Absolute expiration time, or null when not configured or invalid. */
		Instant getExpiry()
		{
			return expiry;
		}

		/** Human-readable validation error, or null. */
		String getError()
		{
			return error;
		}
	}
}
