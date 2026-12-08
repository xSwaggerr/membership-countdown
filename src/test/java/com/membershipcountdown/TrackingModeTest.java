package com.membershipcountdown;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class TrackingModeTest
{
	@Test
	public void newCharactersStartOnAutomatic()
	{
		assertEquals(TrackingMode.AUTOMATIC, TrackingMode.resolve(null, "", ""));
		assertEquals(TrackingMode.AUTOMATIC, TrackingMode.resolve(null, null, " "));
	}

	@Test
	public void v10ManualDataMigratesToManual()
	{
		assertEquals(TrackingMode.MANUAL, TrackingMode.resolve(null, "2027-02-17", "18:30:00"));
		// even incomplete input is kept visible rather than silently ignored
		assertEquals(TrackingMode.MANUAL, TrackingMode.resolve(null, "2027-02-17", ""));
	}

	@Test
	public void storedModeWins()
	{
		assertEquals(TrackingMode.SMART, TrackingMode.resolve("SMART", "2027-02-17", "18:30:00"));
		assertEquals(TrackingMode.AUTOMATIC, TrackingMode.resolve("AUTOMATIC", "2027-02-17", "18:30:00"));
		assertEquals(TrackingMode.MANUAL, TrackingMode.resolve("MANUAL", "", ""));
	}

	@Test
	public void unknownStoredValueFallsBackLikeMigration()
	{
		assertEquals(TrackingMode.AUTOMATIC, TrackingMode.resolve("Automatic", "", ""));
		assertEquals(TrackingMode.MANUAL, TrackingMode.resolve("bogus", "2027-02-17", ""));
	}

	@Test
	public void storeDefaults()
	{
		assertEquals("AUTOMATIC", AccountMembershipStore.defaultInput(MembershipCountdownConfig.TRACKING_MODE_KEY));
		assertEquals("UTC", AccountMembershipStore.defaultInput(MembershipCountdownConfig.TIME_ZONE_KEY));
		assertEquals("", AccountMembershipStore.defaultInput(MembershipCountdownConfig.EXPIRY_DATE_KEY));
	}
}
