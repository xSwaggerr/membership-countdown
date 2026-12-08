package com.membershipcountdown;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds and replaces the native membership line. The game builds it in clientscript 2503
 * (account_billing_update) as "Membership: N days left", "1 day left", "99999+ days left", with
 * optional red &lt;col&gt; tags, or "Membership: None" when there are no days (replaced only by a
 * confirmed "Expired").
 * Any other text in the same widget is left untouched.
 */
final class MembershipText
{
	private static final String GAP = "(?:\\s|<[^>]*>)*";
	// "None" is matched too, so a confirmed expiry can say "Expired" there; the plugin only writes to it
	// for a character whose membership it saw end, so real non-members keep the game's text.
	private static final Pattern NATIVE_LINE = Pattern.compile(
		"Membership:" + GAP + "(?:[0-9][0-9,]*\\+?" + GAP + "days?(?:" + GAP + "left)?|None)(?:</col>)?",
		Pattern.CASE_INSENSITIVE);

	private MembershipText()
	{
	}

	static boolean isNative(String text)
	{
		return text != null && NATIVE_LINE.matcher(text).find();
	}

	/** Native text with its membership line replaced, or null if the text has no membership line. */
	static String replace(String nativeText, String newLine)
	{
		if (nativeText == null)
		{
			return null;
		}
		Matcher m = NATIVE_LINE.matcher(nativeText);
		if (!m.find())
		{
			return null;
		}
		return nativeText.substring(0, m.start()) + newLine + nativeText.substring(m.end());
	}
}
