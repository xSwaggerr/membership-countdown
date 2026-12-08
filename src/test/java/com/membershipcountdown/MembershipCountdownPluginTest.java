package com.membershipcountdown;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

/**
 * Manual development launcher (starts the RuneLite client). Not a unit test: it has no @Test
 * methods, so "gradlew test" / "gradlew build" never run it. Start it only yourself via
 * "gradlew run" or your IDE.
 */
public class MembershipCountdownPluginTest
{
	public static void main(String[] args) throws Exception
	{
		// TEST MODE plugin is developer-only and exists only in this dev client, never in the release jar.
		ExternalPluginManager.loadBuiltin(MembershipCountdownPlugin.class, MembershipCountdownTestModePlugin.class);
		RuneLite.main(args);
	}
}
