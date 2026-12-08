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
	private static final DateTimeFormatter TIME_FORMAT =
		DateTimeFormatter.ofPattern("HH:mm:ss").withResolverStyle(ResolverStyle.STRICT);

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
			return Result.error("Expiration date is missing (expected YYYY-MM-DD).");
		}
		if (time.isEmpty())
		{
			// Never guess a time of day: without it the countdown could be off by up to 24 hours.
			return Result.error("Expiration time is missing (expected HH:mm:ss).");
		}

		LocalDate localDate;
		try
		{
			localDate = LocalDate.parse(date, DATE_FORMAT);
		}
		catch (DateTimeParseException e)
		{
			return Result.error("Invalid expiration date \"" + date + "\" (expected YYYY-MM-DD).");
		}

		LocalTime localTime;
		try
		{
			localTime = LocalTime.parse(time, TIME_FORMAT);
		}
		catch (DateTimeParseException e)
		{
			return Result.error("Invalid expiration time \"" + time + "\" (expected 24-hour HH:mm:ss).");
		}

		ZoneId zoneId;
		try
		{
			zoneId = ZoneId.of(zone.isEmpty() ? MembershipCountdownConfig.DEFAULT_TIME_ZONE : zone);
		}
		catch (DateTimeException e)
		{
			return Result.error("Unknown time zone \"" + zone + "\" (use UTC, a region such as Europe/London, or an offset such as +02:00).");
		}

		LocalDateTime localDateTime = LocalDateTime.of(localDate, localTime);
		if (zoneId.getRules().getValidOffsets(localDateTime).isEmpty())
		{
			return Result.error("The time " + time + " on " + date + " does not exist in " + zoneId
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
		static final Result NOT_CONFIGURED = new Result(null, null);

		private final Instant expiry;
		private final String error;

		private Result(Instant expiry, String error)
		{
			this.expiry = expiry;
			this.error = error;
		}

		static Result valid(Instant expiry)
		{
			return new Result(expiry, null);
		}

		static Result error(String error)
		{
			return new Result(null, error);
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
