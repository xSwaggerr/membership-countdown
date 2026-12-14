package com.membershipcountdown;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import org.junit.Test;

/**
 * Guards the settings panel layout (1.3.0) and, above all, that the layout change kept every key, type,
 * default and name exactly as in 1.2.3, so existing users' saved settings are read unchanged.
 */
public class ConfigLayoutTest
{
	/**
	 * key -> {getter, type, default, display name}. Getter, type and default are the 1.2.3 values, recorded
	 * before any 1.3.0 change; the display names are the ones approved for 1.3.0 (names are not stored).
	 */
	private static final Map<String, Object[]> V123_ITEMS = new LinkedHashMap<>();

	static
	{
		item("trackingMode", "trackingMode", TrackingMode.class, TrackingMode.AUTOMATIC, "Tracking mode");
		item("expiryDate", "expiryDate", String.class, "", "Expiration date");
		item("expiryTime", "expiryTime", String.class, "", "Expiration time");
		item("timeZone", "timeZone", String.class, "UTC", "Time zone");
		item("resetSmartTracking", "resetSmartTracking", boolean.class, false, "Reset learned observations");
		item("showSeconds", "showSeconds", boolean.class, true, "Seconds (Manual)");
		item("showSmartSeconds", "showSmartSeconds", boolean.class, false, "Seconds (Smart)");
		item("membershipLayout", "membershipLayout", MembershipLayout.class, MembershipLayout.SINGLE_LINE, "Display layout");
		item("dynamicColors", "dynamicColors", boolean.class, true, "Dynamic colors");
		item("showEstimate", "showEstimate", boolean.class, true, "Show estimated countdown");
		item("validateMembership", "validateMembership", boolean.class, true, "Check against game days");
		item("warningsEnabled", "warningsEnabled", boolean.class, true, "Enable notifications");
		item("notifyThreeDays", "notifyThreeDays", boolean.class, true, "3 days remaining");
		item("notifyTwentyFourHours", "notifyTwentyFourHours", boolean.class, true, "1 day remaining");
		item("notifyOneHour", "notifyOneHour", boolean.class, true, "1 hour left (Manual)");
		item("notifyExtension", "notifyExtension", boolean.class, true, "Membership extended");
		item("notifyOutdated", "notifyOutdated", boolean.class, true, "Manual data mismatch");
		item("notifyLikelyExpired", "notifyLikelyExpired", boolean.class, true, "Likely expired (Smart)");
	}

	/** The 18 descriptions approved in Batch 1 (recorded from the approved panel; Batch 3 must not change them). */
	private static final Map<String, String> APPROVED_DESCRIPTIONS = new LinkedHashMap<>();

	static
	{
		APPROVED_DESCRIPTIONS.put("trackingMode", "Automatic: whole game days.<br>Manual: countdown to your entered expiration.<br>Smart: learned estimate (~), not an exact time.<br>Saved separately for each character.");
		APPROVED_DESCRIPTIONS.put("expiryDate", "Format YYYY-MM-DD, for example 2027-02-17.");
		APPROVED_DESCRIPTIONS.put("expiryTime", "Required. 24-hour HH:mm or HH:mm:ss, for example 18:30 or 18:30:00.");
		APPROVED_DESCRIPTIONS.put("timeZone", "UTC, a region such as Europe/Helsinki, or an offset such as +02:00.");
		APPROVED_DESCRIPTIONS.put("validateMembership", "Shows the game's membership text instead of your countdown<br>if your expiration clearly conflicts with the game's days.");
		APPROVED_DESCRIPTIONS.put("showEstimate", "Shows the Smart estimate (~). Off shows whole game days<br>and disables Likely expired. Learned data is kept.");
		APPROVED_DESCRIPTIONS.put("membershipLayout", "One line, or 'Membership:' above the time.<br>Two lines fall back to one if they don't fit.");
		APPROVED_DESCRIPTIONS.put("showSeconds", "Shows seconds in the Manual countdown if the line fits.");
		APPROVED_DESCRIPTIONS.put("showSmartSeconds", "Shows seconds in Smart estimates without improving their accuracy.");
		APPROVED_DESCRIPTIONS.put("dynamicColors", "Yellow at 3 days or less; red under 24 hours (or 1 game day)<br>and when expired or likely expired.");
		APPROVED_DESCRIPTIONS.put("warningsEnabled", "Master switch for all notifications below.");
		APPROVED_DESCRIPTIONS.put("notifyThreeDays", "Once at 3 days left: by your Manual expiration,<br>or by the game's days in Automatic and Smart.");
		APPROVED_DESCRIPTIONS.put("notifyTwentyFourHours", "Manual: once at 24 hours left.<br>Automatic and Smart: once when the game reports 1 day (not exact).");
		APPROVED_DESCRIPTIONS.put("notifyOneHour", "Once at 1 hour before your entered expiration.");
		APPROVED_DESCRIPTIONS.put("notifyExtension", "Each time the game's membership days go up, including a renewal.");
		APPROVED_DESCRIPTIONS.put("notifyOutdated", "Once when the game's days conflict with your Manual expiration.<br>Requires Check against game days.");
		APPROVED_DESCRIPTIONS.put("notifyLikelyExpired", "Once when an Estimated countdown passes while the game still reports days.<br>Not a confirmed expiry. Requires Show estimated countdown.");
		APPROVED_DESCRIPTIONS.put("resetSmartTracking", "Deletes the logged-in character's learned day changes and Bond activation data.<br>Shows whole days until it learns again. Unticks itself.");
	}

	/** 1.3.0 Batch 3: the only settings added since 1.2.3 (momentary actions): key -> {getter, name, description}. */
	private static final Map<String, String[]> NEW_ACTIONS = new LinkedHashMap<>();

	static
	{
		NEW_ACTIONS.put("openGitHubPage", new String[]{"openGitHubPage", "Open GitHub page",
			"Opens the Membership Countdown GitHub repository."});
		NEW_ACTIONS.put("reportBug", new String[]{"reportBug", "Report a bug",
			"Opens GitHub Issues and shows a privacy-safe diagnostic summary in chat.<br>Nothing is sent automatically."});
	}

	/** Section name -> its settings (keys) in panel order, sections in panel order. */
	private static final Map<String, List<String>> LAYOUT = new LinkedHashMap<>();

	static
	{
		LAYOUT.put("Membership Tracking", Arrays.asList("trackingMode"));
		LAYOUT.put("Manual Settings", Arrays.asList("expiryDate", "expiryTime", "timeZone", "validateMembership"));
		LAYOUT.put("Smart Tracking", Arrays.asList("showEstimate"));
		LAYOUT.put("Appearance", Arrays.asList("membershipLayout", "showSeconds", "showSmartSeconds", "dynamicColors"));
		LAYOUT.put("Notifications", Arrays.asList("warningsEnabled", "notifyThreeDays", "notifyTwentyFourHours",
			"notifyOneHour", "notifyExtension", "notifyOutdated", "notifyLikelyExpired", "notifyPluginUpdate"));
		LAYOUT.put("Advanced", Arrays.asList("resetSmartTracking"));
		LAYOUT.put("Information \u2013 v1.3.0", Arrays.asList("openGitHubPage", "reportBug"));
	}

	private static void item(String key, String getter, Class<?> type, Object defaultValue, String name)
	{
		V123_ITEMS.put(key, new Object[]{getter, type, defaultValue, name});
	}

	private static Map<String, Method> itemsByKey()
	{
		Map<String, Method> items = new LinkedHashMap<>();
		for (Method m : MembershipCountdownConfig.class.getDeclaredMethods())
		{
			ConfigItem item = m.getAnnotation(ConfigItem.class);
			if (item != null)
			{
				assertTrue("duplicate key " + item.keyName(), items.put(item.keyName(), m) == null);
			}
		}
		return items;
	}

	/** Section field value (the identifier items refer to) -> annotation. */
	private static Map<String, ConfigSection> sectionsById() throws IllegalAccessException
	{
		Map<String, ConfigSection> sections = new LinkedHashMap<>();
		for (Field f : MembershipCountdownConfig.class.getDeclaredFields())
		{
			ConfigSection section = f.getAnnotation(ConfigSection.class);
			if (section != null)
			{
				sections.put((String) f.get(null), section);
			}
		}
		return sections;
	}

	/** The interface's own default value, as RuneLite reads it for a key that was never saved. */
	private static Object defaultOf(Method m) throws Throwable
	{
		Class<?> c = MembershipCountdownConfig.class;
		return MethodHandles.privateLookupIn(c, MethodHandles.lookup()).unreflectSpecial(m, c)
			.invoke(new MembershipCountdownConfig() { });
	}

	@Test
	public void groupIsUnchanged()
	{
		assertEquals("membershipcountdown", MembershipCountdownConfig.class.getAnnotation(ConfigGroup.class).value());
		assertEquals("membershipcountdown", MembershipCountdownConfig.GROUP);
	}

	@Test
	public void keysTypesAndDefaultsAreUnchangedFrom123AndNamesAreTheApprovedOnes()
	{
		Map<String, Method> items = itemsByKey();
		java.util.Set<String> expectedKeys = new java.util.HashSet<>(V123_ITEMS.keySet());
		expectedKeys.addAll(NEW_ACTIONS.keySet());
		expectedKeys.add("notifyPluginUpdate");
		assertEquals("only the two Information actions and the update notification were added", expectedKeys,
			items.keySet());
		for (Map.Entry<String, Object[]> e : V123_ITEMS.entrySet())
		{
			Method m = items.get(e.getKey());
			Object[] expected = e.getValue();
			ConfigItem item = m.getAnnotation(ConfigItem.class);
			assertEquals(e.getKey() + " getter", expected[0], m.getName());
			assertEquals(e.getKey() + " type", expected[1], m.getReturnType());
			Object actualDefault;
			try
			{
				actualDefault = defaultOf(m);
			}
			catch (Throwable ex)
			{
				throw new AssertionError(ex);
			}
			assertEquals(e.getKey() + " default", expected[2], actualDefault);
			assertEquals(e.getKey() + " name", expected[3], item.name());
			assertFalse(e.getKey() + " hidden", item.hidden());
			assertFalse(e.getKey() + " secret", item.secret());
			// Only the destructive reset asks for confirmation (RuneLite's native Yes/No dialog).
			assertEquals(e.getKey() + " warning", e.getKey().equals("resetSmartTracking"), !item.warning().isEmpty());
		}
	}

	/**
	 * RuneLite shows a setting's tooltip as {@code "<html>" + name + ":<br>" + description + "</html>"} and does
	 * not wrap it, so descriptions use {@code <br>} for line breaks and must stay short.
	 */
	private static final int MAX_VISIBLE_CHARS = 160;
	private static final int MAX_LINE_CHARS = 80;

	private static String description(Map<String, Method> items, String key)
	{
		return items.get(key).getAnnotation(ConfigItem.class).description();
	}

	@Test
	public void everyDescriptionIsShortValidTooltipHtml()
	{
		for (Map.Entry<String, Method> e : itemsByKey().entrySet())
		{
			String description = e.getValue().getAnnotation(ConfigItem.class).description();
			String key = e.getKey();
			assertFalse(key + " description is empty", description.trim().isEmpty());
			assertTrue(key + " description is a sentence", description.endsWith("."));
			// Newlines are collapsed in an HTML tooltip; <br> is the only markup used.
			assertFalse(key + " has a newline", description.contains("\n"));
			assertFalse(key + " uses markup other than <br>", description.replace("<br>", "").matches(".*[<>&].*"));
			assertFalse(key + " starts or ends with <br>", description.startsWith("<br>") || description.endsWith("<br>"));
			assertFalse(key + " has an empty line", description.contains("<br><br>"));
			assertTrue(key + " is concise", description.replace("<br>", " ").length() <= MAX_VISIBLE_CHARS);
			for (String line : description.split("<br>"))
			{
				assertTrue(key + " line too long: " + line, line.length() <= MAX_LINE_CHARS);
				assertTrue(key + " line has stray spaces", line.equals(line.trim()));
			}
		}
	}

	@Test
	public void descriptionsKeepFormatsAndWarnings()
	{
		Map<String, Method> items = itemsByKey();
		for (Method m : items.values())
		{
			// Outdated since 1.1.3: Smart Tracking estimates can show seconds.
			assertFalse(m.getName(), m.getAnnotation(ConfigItem.class).description().contains("never show seconds"));
		}
		// Since 1.3.0 both strict 24-hour formats are accepted, and both are documented; nothing else.
		String time = description(items, "expiryTime");
		assertTrue(time.contains("HH:mm or HH:mm:ss"));
		assertTrue(time.contains("24-hour") && time.contains("Required"));
		assertFalse(time.contains("AM") || time.contains("PM"));
		assertTrue(description(items, "expiryDate").contains("YYYY-MM-DD"));
		String zone = description(items, "timeZone");
		assertTrue(zone.contains("UTC") && zone.contains("Europe/") && zone.contains("+02:00"));

		String mode = description(items, "trackingMode");
		assertTrue(mode.contains("Automatic") && mode.contains("Manual") && mode.contains("Smart"));
		assertTrue("Smart is approximate", mode.contains("not an exact time"));
		assertTrue("per character", mode.contains("each character"));

		String estimate = description(items, "showEstimate");
		assertTrue(estimate.contains("Likely expired") && estimate.contains("Learned data is kept"));
		assertTrue(description(items, "showSmartSeconds").contains("without improving their accuracy"));
		assertTrue(description(items, "notifyTwentyFourHours").contains("not exact"));
		assertTrue(description(items, "notifyOutdated").contains("Requires Check against game days"));
		String likely = description(items, "notifyLikelyExpired");
		assertTrue(likely.contains("Not a confirmed expiry") && likely.contains("Requires Show estimated countdown"));
		String reset = description(items, "resetSmartTracking");
		assertTrue(reset.startsWith("Deletes") && reset.contains("logged-in character")
			&& reset.contains("day changes") && reset.contains("Bond activation"));
	}

	@Test
	public void sectionsAreInTheIntendedOrder() throws IllegalAccessException
	{
		List<Map.Entry<String, ConfigSection>> sections = new ArrayList<>(sectionsById().entrySet());
		sections.sort(Comparator.comparingInt(e -> e.getValue().position()));
		List<String> names = new ArrayList<>();
		Set<Integer> positions = new HashSet<>();
		for (Map.Entry<String, ConfigSection> e : sections)
		{
			names.add(e.getValue().name());
			assertTrue("unique section position", positions.add(e.getValue().position()));
		}
		assertEquals(new ArrayList<>(LAYOUT.keySet()), names);
	}

	@Test
	public void onlyAdvancedAndInformationAreCollapsedByDefault() throws IllegalAccessException
	{
		for (ConfigSection section : sectionsById().values())
		{
			boolean collapsed = "Advanced".equals(section.name()) || section.name().startsWith("Information");
			assertEquals(section.name(), collapsed, section.closedByDefault());
		}
	}

	@Test
	public void sectionIdentifiersOf123AreKept() throws IllegalAccessException
	{
		Map<String, ConfigSection> sections = sectionsById();
		assertEquals("Membership Tracking", sections.get("membershipSection").name());
		assertEquals("Smart Tracking", sections.get("smartSection").name());
		assertEquals("Appearance", sections.get("displaySection").name());
		assertEquals("Notifications", sections.get("notificationSection").name());
	}

	@Test
	public void everySettingIsInItsIntendedSectionAndOrder() throws IllegalAccessException
	{
		Map<String, ConfigSection> sections = sectionsById();
		Map<String, Method> items = itemsByKey();
		Set<String> placed = new HashSet<>();
		for (Map.Entry<String, List<String>> expected : LAYOUT.entrySet())
		{
			List<Method> inSection = new ArrayList<>();
			for (Method m : items.values())
			{
				ConfigSection section = sections.get(m.getAnnotation(ConfigItem.class).section());
				assertNotNull(m.getName() + " is in a declared section", section);
				if (section.name().equals(expected.getKey()))
				{
					inSection.add(m);
				}
			}
			inSection.sort(Comparator.comparingInt(m -> m.getAnnotation(ConfigItem.class).position()));
			List<String> keys = new ArrayList<>();
			Set<Integer> positions = new HashSet<>();
			for (Method m : inSection)
			{
				ConfigItem item = m.getAnnotation(ConfigItem.class);
				keys.add(item.keyName());
				assertTrue("unique position in " + expected.getKey(), positions.add(item.position()));
			}
			assertEquals(expected.getKey(), expected.getValue(), keys);
			placed.addAll(keys);
		}
		assertEquals("every setting placed exactly once", items.keySet(), placed);
	}

	@Test
	public void approvedDescriptionsAreUnchanged()
	{
		Map<String, Method> items = itemsByKey();
		for (Map.Entry<String, String> e : APPROVED_DESCRIPTIONS.entrySet())
		{
			assertEquals(e.getKey(), e.getValue(), items.get(e.getKey()).getAnnotation(ConfigItem.class).description());
		}
		assertEquals(18, APPROVED_DESCRIPTIONS.size());
	}

	@Test
	public void theTwoInformationActionsAreMomentaryAndOffByDefault() throws Throwable
	{
		Map<String, Method> items = itemsByKey();
		for (Map.Entry<String, String[]> e : NEW_ACTIONS.entrySet())
		{
			Method m = items.get(e.getKey());
			ConfigItem item = m.getAnnotation(ConfigItem.class);
			assertEquals(e.getValue()[0], m.getName());
			assertEquals(boolean.class, m.getReturnType());
			assertEquals(false, defaultOf(m));
			assertEquals(e.getValue()[1], item.name());
			assertEquals(e.getValue()[2], item.description());
			assertEquals("informationSection", item.section());
			assertFalse(item.hidden());
			assertEquals("", item.warning());
		}
	}

	@Test
	public void informationSectionShowsTheInstalledVersion() throws IllegalAccessException
	{
		ConfigSection information = sectionsById().get("informationSection");
		assertEquals("Information \u2013 v" + MembershipCountdownConfig.VERSION, information.name());
		assertEquals(6, information.position());
		assertTrue(information.closedByDefault());
	}

	@Test
	public void pluginUpdateNotificationIsTheLastNotificationAndOnByDefault() throws Throwable
	{
		Method m = itemsByKey().get("notifyPluginUpdate");
		ConfigItem item = m.getAnnotation(ConfigItem.class);
		assertEquals("notifyPluginUpdate", m.getName());
		assertEquals(boolean.class, m.getReturnType());
		assertEquals(true, defaultOf(m));
		assertEquals("Plugin update notification", item.name());
		assertEquals("Shows a chat message once when the plugin is updated.", item.description());
		assertEquals("notificationSection", item.section());
		assertEquals(7, item.position());
		assertEquals("", item.warning());
		assertFalse(item.hidden());
	}

	@Test
	public void theInstalledVersionRecordIsNotASetting()
	{
		assertFalse("General Reset must never touch it", itemsByKey().containsKey(MembershipCountdownConfig.INSTALLED_VERSION_KEY));
	}
}
