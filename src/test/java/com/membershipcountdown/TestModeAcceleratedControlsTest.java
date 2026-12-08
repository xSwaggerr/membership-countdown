package com.membershipcountdown;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.PluginManager;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Before;
import org.junit.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The TEST MODE plugin's Accelerated Testing controls, driving the real plugin headlessly. */
public class TestModeAcceleratedControlsTest extends PluginTestHarness
{
	private static final String TM = MembershipCountdownTestModeConfig.GROUP;
	private MembershipCountdownTestModePlugin testMode;
	private boolean accelerated = true;
	private AcceleratedSpeed speed = AcceleratedSpeed.INSTANT;

	@Override
	Clock baseClock()
	{
		return Clock.fixed(Instant.ofEpochSecond(1799590800L), ZoneOffset.UTC);
	}

	@Before
	public void startTestModePlugin()
	{
		saveFor(A, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, "14");
		gameDays = 14;
		login(A);
		PluginManager pluginManager = mock(PluginManager.class);
		when(pluginManager.getPlugins()).thenReturn(Collections.singletonList(plugin));
		when(pluginManager.isPluginEnabled(plugin)).thenReturn(true);
		MembershipCountdownTestModeConfig testConfig = new MembershipCountdownTestModeConfig()
		{
			@Override
			public boolean enabled()
			{
				return true;
			}

			@Override
			public boolean acceleratedEnabled()
			{
				return accelerated;
			}

			@Override
			public AcceleratedSpeed simulationSpeed()
			{
				return speed;
			}

			@Override
			public String lastReport()
			{
				String value = config.get(TM + "." + MembershipCountdownTestModeConfig.LAST_REPORT);
				return value == null ? "" : value;
			}
		};
		testMode = injector.createChildInjector(binder ->
		{
			binder.bind(PluginManager.class).toInstance(pluginManager);
			binder.bind(MembershipCountdownTestModeConfig.class).toInstance(testConfig);
		}).getInstance(MembershipCountdownTestModePlugin.class);
		testMode.startUp();
		assertTrue(plugin.isTestModeActive());
	}

	private void press(String button)
	{
		ConfigChanged event = new ConfigChanged();
		event.setGroup(TM);
		event.setKey(button);
		event.setNewValue("true");
		testMode.onConfigChanged(event);
	}

	private void ticks(int count)
	{
		for (int i = 0; i < count; i++)
		{
			testMode.runnerTick();
		}
	}

	private String lastReport()
	{
		return config.get(TM + "." + MembershipCountdownTestModeConfig.LAST_REPORT);
	}

	@Test
	public void runAllProducesAPassingReportAndACleanSimulation()
	{
		press(MembershipCountdownTestModeConfig.RUN_ALL);
		ticks(30); // instant: one scenario per tick
		String report = lastReport();
		assertNotNull(report);
		assertTrue(report, report.contains("- Scenario G: PASS"));
		assertTrue(report, report.contains("- Full membership lifecycle: PASS"));
		assertTrue(report, report.contains("Failed checks: 0"));
		verify(client).addChatMessage(any(), anyString(), contains("automated test finished - PASS: 22/22 scenarios"), any());
		verify(notifier, never()).notify(anyString());
		assertTrue("manual TEST MODE continues", plugin.isTestModeActive());
		assertEquals("TEST MODE: 14 days left", widgetText);

		press(MembershipCountdownTestModeConfig.SHOW_REPORT);
		verify(client, atLeastOnce()).addChatMessage(any(), anyString(), contains("Failed checks: 0"), any());
	}

	@Test
	public void lifecycleButtonRunsOnlyTheLifecycle()
	{
		press(MembershipCountdownTestModeConfig.RUN_LIFECYCLE);
		ticks(2);
		assertTrue(lastReport(), lastReport().startsWith("Membership Countdown - Automated Test Report\n- Full membership lifecycle: PASS"));
		assertFalse(lastReport().contains("Scenario A"));
	}

	@Test
	public void manualButtonsAndSecondRunsWaitWhileRunning()
	{
		speed = AcceleratedSpeed.X10;
		press(MembershipCountdownTestModeConfig.RUN_ALL);
		press(MembershipCountdownTestModeConfig.RUN_LIFECYCLE);
		press(MembershipCountdownTestModeConfig.ROLLOVER);
		verify(client, atLeastOnce()).addChatMessage(any(), anyString(), contains("an automated test is running"), any());
		press(MembershipCountdownTestModeConfig.STOP_AUTOMATED);
		assertTrue(lastReport(), lastReport().contains("Run stopped: stopped by the user"));
		assertNull("simulation cleaned", config.get(A + "." + MembershipCountdownPlugin.TEST_MODE_GROUP + "."
			+ AccountMembershipStore.PENDING_ACTIVATION_KEY));
	}

	@Test
	public void needsAcceleratedTestingEnabled()
	{
		accelerated = false;
		press(MembershipCountdownTestModeConfig.RUN_ALL);
		ticks(3);
		assertNull(lastReport());
		verify(client).addChatMessage(any(), anyString(), contains("turn on 'Enable accelerated testing' first"), any());
	}

	@Test
	public void turningTestModeOffStopsTheRunAndRestoresTheRealDisplay()
	{
		speed = AcceleratedSpeed.X100;
		press(MembershipCountdownTestModeConfig.RUN_ALL);
		ConfigChanged off = new ConfigChanged();
		off.setGroup(TM);
		off.setKey(MembershipCountdownTestModeConfig.ENABLED);
		off.setNewValue("false");
		testMode.onConfigChanged(off);
		assertFalse(plugin.isTestModeActive());
		assertTrue(lastReport().contains("Run stopped: TEST MODE turned off"));
		assertEquals(NATIVE, widgetText);
		ticks(5); // nothing scheduled any more
		assertFalse(plugin.isTestModeActive());
	}
}
