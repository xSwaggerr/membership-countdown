package com.membershipcountdown;

public enum MembershipLayout
{
	SINGLE_LINE("Single line"),
	TWO_LINES("Two lines");

	private final String label;

	MembershipLayout(String label)
	{
		this.label = label;
	}

	@Override
	public String toString()
	{
		return label;
	}

	/**
	 * Native line spacing is 18 px, but the Account tab only has 23 px above the Open Store button
	 * (Account interface 109: billing_text at y=3, store_button at y=23 in the same 190 x 88 layer).
	 * Below this spacing two p12 lines would crowd into each other, so a single line is kept instead.
	 */
	static final int MIN_TWO_LINE_HEIGHT = 11;
	static final String LINE_BREAK = "<br>";

	/** "Membership: ~10d 3h" becomes "Membership:" + line break + "~10d 3h"; null when there is no label to split. */
	static String split(String line)
	{
		if (line == null)
		{
			return null;
		}
		for (String label : new String[]{CountdownFormatter.PREFIX, "TEST MODE: "})
		{
			if (line.startsWith(label))
			{
				return label.trim() + LINE_BREAK + line.substring(label.length());
			}
		}
		return null;
	}

	/**
	 * Line spacing for two lines in {@code availableHeight} pixels, never more than the native
	 * spacing; -1 when two lines would be too cramped to read.
	 */
	static int twoLineHeight(int availableHeight, int nativeLineHeight)
	{
		int lineHeight = Math.min(nativeLineHeight, availableHeight / 2);
		return lineHeight >= MIN_TWO_LINE_HEIGHT ? lineHeight : -1;
	}
}
