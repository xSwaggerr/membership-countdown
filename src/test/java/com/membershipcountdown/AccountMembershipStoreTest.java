package com.membershipcountdown;

import java.util.HashMap;
import java.util.Map;
import net.runelite.client.config.ConfigManager;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Before;
import org.junit.Test;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class AccountMembershipStoreTest
{
	private static final String A = "rsprofile.aaaa";
	private static final String B = "rsprofile.bbbb";
	private static final String DATE = MembershipCountdownConfig.EXPIRY_DATE_KEY;
	private static final String ZONE = MembershipCountdownConfig.TIME_ZONE_KEY;

	private final Map<String, String> backing = new HashMap<>();
	private ConfigManager configManager;
	private AccountMembershipStore store;

	@Before
	public void setUp()
	{
		configManager = mock(ConfigManager.class);
		when(configManager.getConfiguration(anyString(), anyString(), anyString()))
			.thenAnswer(i -> backing.get(i.getArgument(1) + "/" + i.getArgument(2)));
		doAnswer(i -> backing.put(i.getArgument(1) + "/" + i.getArgument(2), i.getArgument(3)))
			.when(configManager).setConfiguration(anyString(), anyString(), anyString(), anyString());
		doAnswer(i -> backing.remove(i.getArgument(1) + "/" + i.getArgument(2)))
			.when(configManager).unsetConfiguration(anyString(), anyString(), anyString());
		store = new AccountMembershipStore(configManager);
	}

	@Test
	public void charactersNeverShareData()
	{
		assertTrue(store.setInput(A, DATE, "2027-01-01"));
		assertEquals("2027-01-01", store.getInput(A, DATE));
		assertEquals("", store.getInput(B, DATE));

		store.setInput(B, DATE, "2028-05-05");
		assertEquals("2027-01-01", store.getInput(A, DATE));
		assertEquals("2028-05-05", store.getInput(B, DATE));
	}

	@Test
	public void trackingDataIsPerCharacter()
	{
		store.set(A, AccountMembershipStore.SMART_TRACKING_KEY, "1|0|84,83,1000,1,SESSION,1");
		store.set(A, MembershipCountdownConfig.TRACKING_MODE_KEY, "SMART");
		store.set(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "83");
		assertNull(store.get(B, AccountMembershipStore.SMART_TRACKING_KEY));
		assertEquals("AUTOMATIC", store.getInput(B, MembershipCountdownConfig.TRACKING_MODE_KEY));
		assertNull(store.get(B, AccountMembershipStore.LAST_KNOWN_DAYS_KEY));
		assertEquals("SMART", store.getInput(A, MembershipCountdownConfig.TRACKING_MODE_KEY));
	}

	@Test
	public void timeZoneDefaultsToUtc()
	{
		assertEquals("UTC", store.getInput(A, ZONE));
		assertFalse("default value needs no write", store.setInput(A, ZONE, "UTC"));
		verify(configManager, never()).setConfiguration(anyString(), anyString(), anyString(), anyString());
	}

	@Test
	public void unchangedValuesAreNotWritten()
	{
		store.setInput(A, DATE, "2027-01-01");
		assertFalse(store.setInput(A, DATE, " 2027-01-01 "));
		store.set(A, AccountMembershipStore.WARNING_STATE_KEY, "1|ONE_HOUR");
		store.set(A, AccountMembershipStore.WARNING_STATE_KEY, "1|ONE_HOUR");
		verify(configManager).setConfiguration(AccountMembershipStore.GROUP, A, AccountMembershipStore.WARNING_STATE_KEY, "1|ONE_HOUR");
	}

	@Test
	public void clearingRemovesKey()
	{
		store.setInput(A, DATE, "2027-01-01");
		store.setInput(A, DATE, "");
		assertNull(store.get(A, DATE));
		verify(configManager).unsetConfiguration(AccountMembershipStore.GROUP, A, DATE);
	}

	@Test(expected = NullPointerException.class)
	public void refusesWritesWithoutCharacter()
	{
		store.setInput(null, DATE, "2027-01-01");
	}
}
