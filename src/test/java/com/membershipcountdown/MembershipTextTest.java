package com.membershipcountdown;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class MembershipTextTest
{
	@Test
	public void recognisesEveryNativeFormatFromScript2503()
	{
		assertTrue(MembershipText.isNative("Membership: 84 days left"));
		assertTrue(MembershipText.isNative("Membership: 1 day left"));
		assertTrue(MembershipText.isNative("Membership: <col=ff0000>1 day left</col>"));
		assertTrue(MembershipText.isNative("Membership: <col=ff0000>3 days left</col>"));
		assertTrue(MembershipText.isNative("Membership: 99999+ days left"));
		assertTrue("matched so a confirmed expiry can say Expired", MembershipText.isNative("Membership: <col=ff0000>None</col>"));
		assertFalse(MembershipText.isNative("Membership: <col=ff0000>Expired</col>"));
		assertFalse(MembershipText.isNative("Membership: Likely expired"));
		assertFalse(MembershipText.isNative("Membership: 84d 12h 36m 52s"));
		assertFalse(MembershipText.isNative("Membership: ~83d 12h 36m"));
		assertFalse(MembershipText.isNative("Membership expired"));
		assertFalse(MembershipText.isNative(null));
	}

	@Test
	public void replacesOnlyTheMembershipLine()
	{
		assertEquals("Membership: 84d 1h 2m 3s",
			MembershipText.replace("Membership: 84 days left", "Membership: 84d 1h 2m 3s"));
		assertEquals("Account<br>Membership: X<br>Inbox",
			MembershipText.replace("Account<br>Membership: 84 days left<br>Inbox", "Membership: X"));
		assertEquals("no dangling </col> from the native red text", "Membership: X",
			MembershipText.replace("Membership: <col=ff0000>3 days left</col>", "Membership: X"));
		assertEquals("Membership: X", MembershipText.replace("Membership: 99999+ days left", "Membership: X"));
		assertEquals("Membership: X", MembershipText.replace("Membership: <col=ff0000>None</col>", "Membership: X"));
		assertNull(MembershipText.replace("Membership expired", "Membership: X"));
		assertNull(MembershipText.replace(null, "Membership: X"));
	}
}
