package com.membershipcountdown;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

/** The README's newest changelog entry, the build version and the version constant always agree (test-time files only). */
public class ReleaseVersionTest
{
	@Test
	public void latestChangelogEntryMatchesTheVersionConstantAndTheBuild() throws IOException
	{
		String readme = new String(Files.readAllBytes(Paths.get("README.md")), StandardCharsets.UTF_8)
			.replace("\r\n", "\n"); // either line ending style
		int changelog = readme.indexOf("\n## Changelog\n");
		assertTrue("README has a changelog", changelog >= 0);
		Matcher latest = Pattern.compile("\n- \\*\\*(\\d+\\.\\d+\\.\\d+)\\b").matcher(readme);
		assertTrue("changelog has an entry", latest.find(changelog));
		assertEquals("newest README changelog entry", MembershipCountdownConfig.VERSION, latest.group(1));

		String gradle = new String(Files.readAllBytes(Paths.get("build.gradle")), StandardCharsets.UTF_8);
		Matcher build = Pattern.compile("(?m)^version = '([^']+)'").matcher(gradle);
		assertTrue(build.find());
		assertEquals("build.gradle version", MembershipCountdownConfig.VERSION, build.group(1));
	}
}
