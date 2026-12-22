# Membership Countdown

A [RuneLite](https://runelite.net) plugin for Old School RuneScape by **xSwagger**.

Membership Countdown shows how much membership you have left directly in the game's own **Account** tab, in place
of the usual `Membership: 84 days left` line. Depending on the tracking mode, it shows the game's remaining days,
an estimated countdown learned from the game, or a precise countdown to an expiration time you enter.

```
Membership: 84 days left          (Automatic)
Membership: ~83d 12h 36m          (Smart Tracking, estimated)
Membership: 84d 12h 36m 52s       (Manual)
```

No overlay is added: the plugin edits the existing Account tab text, keeping the game's font, shadow and colours.

## Features

- **Three tracking modes**, selectable per character: Automatic, Smart Tracking and Manual.
- **Works with Bonds and subscriptions.** Automatic and Smart Tracking need no input.
- **Optional seconds** for the Smart Tracking estimate.
- **Single-line or two-line layout** (`Membership:` above the time).
- **Dynamic colours:** yellow at 3 days or less, red under 24 hours and when expired.
- **Notifications** for low membership, extensions and renewals, and when membership has likely expired.
- **Expiration states:** *Likely expired* when the estimate has passed, *Expired* once the game confirms it.
- **Per-character tracking:** every character has its own mode, settings and learned data.
- **Detailed tooltip:** hover the membership line to see the plugin version, mode, status, the estimated
  expiration and next expected day change (Smart Tracking), learning progress, or your entered expiration (Manual).
- **Flexible Manual entry:** `HH:mm` or `HH:mm:ss`, any time zone, and clear messages that name the field to fix.
- **Information section:** the installed version, a link to the project page and a bug-report link that shows a
  privacy-safe summary in chat.
- **One-time messages:** a short welcome for new installations and a notice after the plugin is updated.

## Tracking modes

### Automatic
Shows the whole number of membership days that the game itself reports. It needs no setup and works for both
Bond-based membership and recurring subscriptions. The game only provides whole days, so the plugin never shows
hours, minutes or seconds in this mode.

### Smart Tracking
Learns **when** your membership day counter ticks down by watching it while you play, and then shows an estimated
countdown such as `Membership: ~10d 19h 34m`. The `~` always marks the value as an estimate.

- While learning (no usable data yet), it shows whole days, e.g. `14 days left`.
- **Provisional estimate after the first day change:** as soon as one day change is observed **live** (while you
  stay logged in, without logging out or switching worlds, at least two minutes into the session), the countdown
  starts: the time of that change plus the days the game reported right after it, e.g. `Membership: ~12d 23h 59m`.
  Tooltip: *Status: Provisional* / *Learning progress: 1 of 2* / *Based on the first observed day change.* A day
  change observed live by version 1.2.2 is reused automatically after updating.
- **Estimated after two:** a second live day change at the same time of day (within 5 minutes) on a later day makes
  it a normal *Estimated* countdown. If a newer live day change happens at a different time of day, the estimate is
  re-anchored to the newer one and stays *Provisional* (*Re-anchored to the latest day change*); it is never
  promoted on inconsistent data.
- **Provisional estimate after activation:** when you redeem a Bond on a character that has had no membership
  for at least two minutes of the session (one minute if the plugin already showed *Expired*, since 1.3.1), the game
  confirms it in chat ("You've gained 14 days of membership.")
  but keeps showing *None* until you log out and back in. The plugin remembers the time of that message (tooltip:
  *Membership activation pending* / *Log out and back in to apply it.*). After the relog, if the game's days agree
  with it, the countdown starts from the **redemption time**, e.g. `Membership: ~13d 23h 57m`, and the tooltip reads
  *Status: Provisional* / *Based on Bond or membership activation.* A Bond redeemed before that wait is over gives no
  estimate: after the relog the plugin shows whole days (*Learning*) until it sees a live day change. If membership days ever appear while
  you stay logged in, that moment is used instead. This is a guess, not a confirmed expiration: it assumes the day
  counter ticks down at the time of day you redeemed, which has not been verified.
  - Only the game's own messages count (game messages without a sender); player chat is ignored. The login
    message ("You have gained 14 days of membership since you last logged in!") is only used as a check, never as
    the redemption time, because membership may have been bought while you were logged out.
  - A pending activation is kept per character across logouts, world hops and restarts. It is discarded when the
    game's days or the login message disagree with it, or once its days would have run out.
  - The first live day change re-anchors the estimate to that change's time; the second one makes it a normal
    *Estimated* countdown.
  - If the game disagrees (the counter drops earlier, or not within 10 minutes of the predicted time), the
    provisional estimate is dropped and whole days are shown while learning continues. The tooltip says why
    (*Previous estimate dropped: ...* / *Waiting for a live day change.*). The original activation time is kept as
    history but never used again automatically.
  - A provisional estimate never shows *Likely expired* and cannot by itself mark membership as *Expired*; at its
    end it shows the game's remaining days until the game itself reports 0. A 0-day value that the game reports
    while you stay logged in, in a settled session (at least two minutes in, not hopping or loading), still
    confirms the expiry and shows *Expired*.
  - Membership noticed only at login without a redemption message, or an extension of active membership, gives no
    provisional estimate.
- Day changes noticed only at login or after a world switch are recorded but not trusted, because their exact time
  is unknown.
- If the estimate stops matching the game, it falls back to whole days (*Insufficient data*).
- When the estimate passes while the game still reports a day, the line reads *Likely expired*. Once the game
  reports 0 days, it reads *Expired*. If membership is renewed, the plugin notices, notifies you and starts learning
  again. A saved *Expired* marker that the learned estimate clearly contradicts (the game's days still match it) is
  withdrawn instead of discarding the learned data.
- An increase in days noticed only at login is reported neutrally ("extended or renewed while away"), because the
  plugin cannot tell an extension from a renewal it did not see.
- A new membership after a period without one, including an expiry that happened while you were logged out,
  starts fresh: day changes learned during the previous membership are discarded.
- Learned data is kept per character when the plugin is turned off and on, while it stays off across logouts,
  character switches and client restarts, and for any length of time. The countdown accounts for the real time that
  passed meanwhile; day changes that happened while the plugin was off are not counted as live observations.

#### Smart Tracking states

| Status | Meaning |
|---|---|
| Learning | No usable day change seen live yet. Whole days are shown. |
| Provisional | A first estimate exists (from one live day change or a Bond/membership activation) but is not yet confirmed. Since 1.3.1 also an *Estimated* estimate kept after a missed day change (*A predicted day change did not come; kept from earlier day changes.*). |
| Estimated | The plugin's confidence requirement is met: the two most recent live day changes happened at the same time of day. The expiration is still an estimate, not a time confirmed by the game. |
| Insufficient data | The game disagreed with the estimate: its day count did not fit, the estimate ran out while the game still reported days, or a predicted day change did not come for an estimate that was not yet *Estimated*. Whole days are shown until a new live day change is seen (since 1.3.1, an estimate dropped while the plugin was not actually watching can also come back on its own; see *Accuracy and limitations*). |
| Likely expired | The estimate has passed but the game still reports a day. This is not a confirmed expiry. |
| Membership expired | The game confirmed that membership ended (it reported 0 days in a settled session). |
| Membership activation pending | A Bond was redeemed; the game shows the new days only after you log out and back in. |

#### Learning progress
The tooltip shows **Learning progress: 0, 1 or 2 of 2**: how many of the most recent live day changes happened at
the same time of day. Two make the estimate *Estimated*; after a dropped estimate, or one kept after a missed day change, it
shows *on hold* until the next live day change. It also shows **Day changes seen live**, the total number
of trusted day changes kept for the current membership. The total can be higher than the progress (for example
after a day change at a different time of day re-anchored the estimate); only the consistent ones count toward
confidence.

### Manual
A countdown to an expiration date, time and time zone that you enter yourself, for example from your Jagex account
page. Use Manual if you know your exact expiration time and want a precise countdown to it.

- **Date:** `YYYY-MM-DD`, for example `2027-02-17`. Impossible dates such as `2027-02-30` are rejected, never adjusted.
- **Time:** 24-hour `HH:mm` or `HH:mm:ss`, for example `18:30` or `18:30:00`. Without seconds, `:00` is used, so
  `18:30` and `18:30:00` mean exactly the same time. Values saved by earlier versions keep their meaning.
- **Time zone:** `UTC`, a region such as `Europe/Helsinki` or `America/New_York`, or a fixed offset such as
  `+02:00`. An empty time zone means UTC. Regions follow daylight saving time; fixed offsets do not.
- **Daylight saving:** a time that does not exist because the clocks jump forward is rejected with an explanation.
  A time that happens twice because the clocks go back uses the earlier of the two.
- **Local time zone suggestion:** when you first set up Manual mode on a character that has never had a time zone
  saved, a chat message names your computer's time zone (for example `Europe/Helsinki`) once. It is only a
  suggestion; the plugin never changes your time zone.
- **Feedback:** after you change a Manual field, a chat message names the field that needs attention (missing or
  invalid date, missing or invalid time, invalid time zone) or confirms the expiration was saved. The tooltip shows
  *Missing expiration* or *Invalid expiration* with the reason.
- **Check against game days** (on by default) compares a valid entry with the game's remaining days. If they clearly
  disagree, the game's own membership text is shown and the tooltip says *Expiration may be outdated*. This means
  your entry may be out of date, not that it is badly formatted.

## Account tab tooltip

Hover the membership line in the Account tab to see:

- the plugin version (*Membership Countdown v1.3.1*) and, while TEST MODE is used in development, a TEST MODE line;
- the tracking mode and status;
- **Smart Tracking:** the *Estimated expiration* and the *Next expected day change* as dates and times in your
  computer's time zone, with the UTC offset at that moment (for example `23 Dec 2026, 21:00 (UTC+02:00)`), so daylight
  saving is taken into account; learning progress and day changes seen live; and `~ Estimated time, not exact`. If a
  predicted day change is due but the game has not updated yet, it says *Day change expected at ...* /
  *Waiting for the game to update.* No times are shown while learning, after an estimate was dropped, or when the
  estimate does not currently match the game;
- **with Show estimated countdown off:** the status and learning progress, and a note that the Account tab shows the
  game's days. No estimated times are shown;
- **Manual:** the entered expiration and time zone, and your local time when your time zone differs, or the reason
  the entry cannot be used;
- **Automatic:** the game's remaining days.

## Accuracy and limitations

- **Smart Tracking is an estimate, not an exact expiration time.** The game client only receives whole membership
  days; the exact expiration time is not available to plugins. Smart Tracking assumes that the day counter drops at
  the same time each day and that membership ends at the final drop. In real-world testing one
  membership was followed to its natural end: the game ended it 5 minutes and 35 seconds before the estimated time.
  An earlier observed update came about a minute after its estimate. These are single observations; no specific
  accuracy is guaranteed.
- Seconds are display precision only; they do not make the estimate more accurate.
- **Closing RuneLite, staying offline or letting the computer sleep does not drop an estimate.** Since 1.3.1, a pause
  of more than a minute between the plugin's once-a-second checks (computer sleep, a paused process or a system
  clock jump) ends live observation, like a world hop: no day change is judged "missed" over that time, and the
  game's days are trusted again only after a reconnect or about a minute of live server ticks. A predicted day change
  is still treated as missed when the plugin watched the game continuously and it did not come.
- **A missed day change no longer hides an established estimate** (since 1.3.1). When an *Estimated* estimate's
  predicted day change does not come while the plugin is watching, the estimate is kept as *Provisional* with the
  same expiration, and no further day change is predicted for it. It stays only while the game's whole days still
  fit it: a day count that does not fit, or the estimate running out while the game still reports days (after the
  10-minute grace), drops it to whole days, and it never turns into *Likely expired* or *Expired* by itself. A new
  live day change makes it *Estimated* again (at the same time of day) or re-anchors it (at another time).
  Saved data from 1.3.0 with such a drop is shown the same way; nothing is rewritten. Fitting whole days do **not**
  confirm the time: a kept estimate may still be off, by up to about a day under the plugin's model, and repeated
  missed day changes are not counted separately, so it depends on the game's day count to catch a wrong one.
  An active *Estimated* estimate being kept this way is covered by automated tests and simulations, but has not yet been
  verified on a real character.
- Up to 1.3.0 a computer waking from sleep could drop an estimate with *A predicted rollover did not happen*. Since
  1.3.1 such an estimate is restored automatically, unchanged and without new observations, when the drop was
  recorded at least 30 minutes after the predicted day change plus its 10-minute grace (live watching records it
  within seconds) and the game's current days, seen two minutes into a session, still fit it. A drop recorded on time,
  or at a time that could be a whole number of days late, is not restored: it waits for the next live day change.
  A genuine miss that was only noticed late (for example, after switching to Smart Tracking mid-session) could also
  be restored; if the estimate is really wrong, the next predicted day change drops it again.
- A **provisional** estimate (from a live activation) is less certain still: if the game's daily drop happens at a
  different time of day than the activation, it can be off by up to a day until the first live day change corrects
  it. A Bond's first day may also not be a full 24 hours.
- Bond detection relies on the exact wording of the game's redemption and login messages, as seen in real use;
  if the game words them differently, the plugin simply falls back to learning from the game's days. In real testing
  the plugin recognised an actual redemption message, but the session was not yet two minutes old, so the rule at that
  time did not use it for an estimate. The corrected rule in 1.3.1 (one minute after a confirmed expiry) has passed
  automated tests and simulations in the development client; it has **not** yet been verified with another real Bond.
- The wait before a redemption counts is deliberate: right after a login, 0 days can simply mean that the game has not
  sent the membership data yet. After logging in, wait at least one minute on a character shown as *Expired* (two
  minutes otherwise) before redeeming a Bond; an earlier redemption leads to *Learning* instead of an estimate.
- "No membership" is only trusted after the game has reported 0 days for two minutes of a session. Values read while
  hopping worlds, loading or reconnecting are ignored. If membership data ever took longer than two minutes to arrive,
  learned data that still matches the returning days is kept; only *Learning* data (which has no timeline to compare)
  would be restarted as a new membership. These protections are designed for the transitions tested so far; not
  every possible world-hop, reconnect or expiry sequence can be ruled out.
- Free-to-play worlds: in real-client testing, a character's learned data survived visiting a free-to-play world,
  staying there for more than three minutes and returning to a members' world. Other cases have not been verified,
  such as a day change or a membership expiry happening while on a free-to-play world, or very long stays there.
- A day change noticed only at login after a long time away cannot always be told apart from a Bond redeemed shortly
  before the previous membership ended; the plugin then starts learning again rather than guess.
- Learned data is saved to disk by RuneLite itself (every few minutes and when the client closes normally). If the
  client is killed or crashes, the last few minutes of changes can be lost; RuneLite offers no safe way for a plugin to
  save earlier.
- If saved tracking data cannot be read (for example after using a newer version and going back), the plugin keeps
  a copy, says so in the tooltip and starts learning again. An older version may still overwrite newer data; going
  back to an older version is not supported.
- A wrong estimate can show *Likely expired* for up to 10 minutes before the plugin falls back to whole days.
- Smart Tracking needs live day changes: it reaches *Estimated* only after two consistent ones, so a new character
  shows whole days at first. One real membership has been followed to its natural expiry (see above); that is not a
  general measure of accuracy.
- Manual mode is exactly as accurate as the time you enter. Typing `UTC` when no time zone was ever saved is the
  same as leaving the default, so the one-time local time zone suggestion may still appear.
- RuneLite's settings panel may keep showing an action tick box (such as *Open GitHub page*) as ticked after it ran.
  Close and reopen the plugin settings to see it cleared.
- After a membership expires, you may be able to stay on your current members' world for a while; this has not been
  tested beyond a few seconds.

## Installation

Membership Countdown is available on the RuneLite Plugin Hub:

1. Open RuneLite and click the **Plugin Hub** button (the plug icon) in the configuration panel.
2. Search for **Membership Countdown** and click **Install**.

New versions are delivered through the Plugin Hub after review, so a version described here may reach the Plugin
Hub a little later. The plugin can also be run from source (see *Development*).

## Configuration

Open the plugin's settings (wrench icon → *Membership Countdown*). **Log in first:** *Tracking mode* and the
*Manual Settings* fields belong to the character that is currently logged in. All other settings are shared
preferences for every character in the current RuneLite settings profile. Hover a setting to read its description.

| Section | Setting | Default | Description |
|---|---|---|---|
| Membership Tracking | Tracking mode | Automatic | Automatic, Smart Tracking or Manual. Saved per character. |
| Manual Settings | Expiration date | empty | `YYYY-MM-DD`. Saved per character. |
| | Expiration time | empty | Required: 24-hour `HH:mm` or `HH:mm:ss`. Saved per character. |
| | Time zone | UTC | `UTC`, a region such as `Europe/Helsinki`, or an offset such as `+02:00`. Saved per character. |
| | Check against game days | on | Shows the game's text instead of your countdown if your entry clearly conflicts with the game's days. |
| Smart Tracking | Show estimated countdown | on | Off shows whole game days and disables *Likely expired*. Learning continues and learned data is kept. |
| Appearance | Display layout | Single line | Single line, or `Membership:` above the time (falls back to one line if two do not fit). |
| | Seconds (Manual) | on | Seconds in the Manual countdown if the line fits. |
| | Seconds (Smart) | off | Seconds in Smart estimates; display precision only. |
| | Dynamic colors | on | Yellow at 3 days or less; red under 24 hours (or 1 game day) and when expired or likely expired. |
| Notifications | Enable notifications | on | Master switch for every notification below. |
| | 3 days remaining | on | Once at 3 days left (Manual: your expiration; Automatic and Smart: the game's days). |
| | 1 day remaining | on | Manual: once at 24 hours left. Automatic and Smart: once when the game reports 1 day. |
| | 1 hour left (Manual) | on | Once at 1 hour before your entered expiration. |
| | Membership extended | on | Each time the game's membership days go up, including a renewal. |
| | Manual data mismatch | on | Once when the game's days conflict with your Manual expiration. Requires *Check against game days*. |
| | Likely expired (Smart) | on | Once when an estimate passes while the game still reports days. Requires *Show estimated countdown*. |
| | Plugin update notification | on | A chat message once when the plugin is updated (see below). |
| Advanced (collapsed) | Reset learned observations | off | Deletes the logged-in character's learned Smart Tracking data, after a confirmation. |
| Information (collapsed) | Open GitHub page | off | Opens this project's GitHub page. |
| | Report a bug | off | Opens GitHub Issues and shows a privacy-safe summary in chat. |

The *Information* section's title shows the installed version, for example *Information – v1.3.1*.

### Resetting
- **RuneLite's general *Reset* button** (at the bottom of the plugin's settings) restores the shared preferences to
  their defaults. It keeps each character's tracking mode and Manual expiration, and it does not delete learned
  Smart Tracking observations or Bond activation data.
- **Reset learned observations** (Advanced) asks for confirmation first. It deletes only the logged-in character's
  learned day changes and Bond activation data, and cannot be undone; Smart Tracking then shows whole days until it
  learns again. If the character changes before the reset runs, nothing is deleted. It unticks itself.

### Notifications and chat messages
- Membership notifications are delivered by RuneLite. **RuneLite's own *Notifications* settings** (wrench →
  RuneLite → Notifications) decide whether you see them. With tray notifications, game message notifications and
  "send notifications when focused" all off, a notification sent while you look at the game is not visible.
  Turn on *Game message notification* to also get them in the chat box.
- **Plugin update notification:** after the plugin is updated, a chat message says so once, for example
  `Updated from v1.3.0 to v1.3.1! Check GitHub for what's new.` (or `Updated to v1.3.1!` when the previous version
  is unknown). It compares the installed version with the version recorded on this computer: it does not check
  GitHub, download or install anything, or make network requests. It respects *Enable notifications*, and is shown
  once per installed version in each RuneLite settings profile.
- **Welcome message:** a new installation gets a short introduction to the three tracking modes in chat, once,
  after the first login. Existing installations get the update notice or nothing instead. It respects *Enable
  notifications*; if that is off, the welcome is skipped for good.

### Information
- **Open GitHub page** opens this project's page in your browser.
- **Report a bug** opens the project's GitHub Issues page and, while you are logged in, shows a short diagnostic
  summary in chat: plugin version, TEST MODE state, tracking mode, status and (for Smart Tracking) the number of
  learned day changes. It contains no names, account identifiers, dates or times. It is only shown to you; nothing is
  sent automatically, and you choose what to include in a report.
- These pages open only when you tick the action yourself.

Notes:
- The RuneLite settings panel does not redraw itself. After switching characters, close and reopen the plugin's
  settings to see that character's values. A chat message names the active tracking mode when you log in, and the
  tooltip always shows it.
- Tracking mode and Manual expiration can only be changed while logged in. A change made at the login screen is
  undone, and a chat message explains this at the next login.
- Switching RuneLite settings profiles does not change a character's tracking mode or Manual expiration; those
  belong to the character, not to the settings profile. Settings events for other characters are ignored.
- **Two-line layout:** the Account tab has little vertical space above the *Open Store* button, so two lines use
  tighter line spacing than the game. If they do not fit, a single line is shown. The original layout is restored
  when you switch back or disable the plugin.
- If a version record is missing (for example in a RuneLite settings profile never used with 1.3.0) and the first
  character you log in with has never been tracked by this plugin, an existing installation is treated as new and
  shows the welcome instead of the update notice.

## Per-character data and privacy

- All membership data is stored in RuneLite's per-character (RuneScape profile) configuration: tracking mode,
  manual expiration, last known day count, learned observations, notification state and whether an expiry was
  confirmed. Characters never share data, and character names are not used as identifiers.
- The plugin only **reads** membership values that the game sends to the client (the remaining days and the member
  flag); it never changes game state.
- **The plugin makes no network requests** and uses no external services, telemetry or analytics. It does not check
  for updates online. Its data is saved by RuneLite like any other plugin setting: if you use a RuneLite account,
  RuneLite may sync your plugin settings, including this plugin's stored tracking data, to RuneLite's servers.
  Without a RuneLite account it stays on your computer.
- Your browser is opened only when you tick *Open GitHub page* or *Report a bug*, and only to this project's fixed
  GitHub pages. The bug-report summary is shown in your chat and never uploaded.
- Besides per-character data, the plugin stores the last installed version (to show the update notice once) in the
  settings profile, and per character whether the time zone suggestion was shown.
- Diagnostic messages are written to the RuneLite log only at debug level (see *Development*) and never include
  names, account identifiers or credentials.

## Development

Requirements: a Java **JDK** 11 or newer (a JRE is not enough).

```
./gradlew test          # run the headless unit tests (does not start RuneLite)
./gradlew build         # compile and test
./gradlew run           # start a RuneLite development client with the plugin loaded
```

On Windows use `gradlew.bat`. The development client runs in RuneLite's developer mode, which also provides the
*Jagex Auth* sidebar panel for logging in with a Jagex Account; see
[Using Jagex Accounts](https://github.com/runelite/runelite/wiki/Using-Jagex-Accounts). In IntelliJ IDEA you can also
run the `main` method of `src/test/java/com/membershipcountdown/MembershipCountdownPluginTest.java`.

**Diagnostics:** start the development client with `--debug` (the `run` task already does). The plugin then logs
membership value changes, Smart Tracking decisions and status changes at debug level, prefixed with
`[Membership Countdown]`.

### Tests
The `src/test` folder contains headless JUnit tests, including simulations that run the real plugin logic with a
controllable clock and a fake game client. All dates, times and membership data
in the tests are synthetic; the message texts match the game's own.

### TEST MODE (development only)
`src/test` also contains a developer-only plugin, *Membership Countdown TEST MODE*, that is loaded only by the
development launcher in developer mode. It feeds simulated membership days and a simulated clock to the plugin, so
day changes, expiry, renewal and incorrect estimates can be watched in the Account tab within minutes, including
eight scripted scenarios (expiry, renewal, wrong estimates, a live activation, recovery from an expiry the plugin did
not see, and a real Bond redemption whose days only appear after a relog). Simulated data is stored in a separate
configuration group and is clearly labelled `TEST MODE`. It never changes game values or real character data. TEST MODE is test code: it is not part of
the plugin jar built for release or by the Plugin Hub.

**Accelerated Testing** (a section of the TEST MODE settings) runs the scenarios automatically on a virtual clock
and checks the results itself, through the real plugin logic. Turn on *TEST MODE* and *Enable accelerated testing*
while logged in, choose a *Simulation speed* (Normal, 10x, 100x, 1000x, or Instant, which jumps from one scripted
event to the next), then tick:

- *Run full membership lifecycle* - about 14 simulated days: no membership, Bond redemption message (the duplicate
  message box ignored), pending activation, relog with the login message, Provisional countdown from the redemption
  time, two daily rollovers (re-anchored, then Estimated), daily drops, the 3-day and 24-hour warnings exactly once,
  *Likely expired*, the game's final change 52 seconds late, *Expired*, and a renewal that clears the old data,
  starts a new Provisional countdown and notifies once.
- *Run all scenarios* - scenarios A-G, the lifecycle and extra edge cases (missed, inconsistent and early
  rollovers, invalidated Provisional estimates, temporary zeros while hopping or logging in, duplicate and multiple
  Bonds, invalid and player messages, a login message without a redemption, mismatching days, a stale pending
  activation, an extension and a reload), plus the plugin turned off and on, a client restart while it is off, two
  days off with missed day changes, separate characters, a first-rollover countdown, a dropped rollover estimate,
  reused 1.2.2 data, the reported lifecycle, world hops (old days, then 0 while loading; slow hops), a lost
  connection, a genuine expiry and renewal, profile-switch and other characters' settings events, a prolonged 0, an
  Estimated mismatch, unreadable saved data, Manual dates against a confirmed or temporary 0, and a Bond redeemed
  early in the session after a confirmed expiry (used, too early, across a restart, incompatible days). Turning the plugin off and on and restarting the client are
  simulated with the plugin's own start-up code; they are not real RuneLite restarts. At Instant speed the whole run takes well under a second.
- *Preview update notice* and *Preview welcome message* show those chat messages for review without reading or
  changing the real installed-version record.
- *Stop automated testing* - stops safely. Turning off TEST MODE or accelerated testing, or logging out, also stops it.
- *Show last test report* - writes the latest run's summary, failed scenarios and failed checks to the chat, one
  field per line (*FAIL*, *Check*, *Expected*, *Actual*, then the simulated time, status, confidence and days), as
  plain text. The full report is in the client log. The report is kept by the plugin and is not a
  settings field, so an open settings panel can no longer replace it with an older one; after a client restart the
  last saved report is shown.

Reading the report: every scenario is PASS only when its checks ran and none failed. Each failure gives the
scenario, the check, the expected and actual value, the simulated time, the tracking status, the confidence and the
day values. The report separates what was verified (the plugin's behaviour for the scripted inputs) from what was
simulated (assumed server behaviour, such as when the days change) and from what still needs a real account. Runs
use only the TEST MODE data, which they clear when they finish; real character data is compared before and after
every scenario. Each report starts with the run's date and time, the plugin version, the scenario and check counts
and the settings that change what the plugin shows or sends (estimate, membership validation, warnings and each
notification). Checks follow your own values for these, which runs only read: with a setting off they verify the
behaviour with it off (for example, whole days instead of a countdown, or no notification) instead of failing, and
the report notes each setting that is off. Seconds, colours and the layout do not affect the checks. Real character
and RuneLite profile switches, Automatic mode, settings changed while logged out and every combination of the
settings above are covered by the headless tests instead.

## Project structure

```
src/main/java/com/membershipcountdown/
  MembershipCountdownPlugin.java   events, sessions, per-mode display, notifications, tooltip
  MembershipCountdownConfig.java   settings
  SmartTracker.java                observation rules, confidence and the estimate
  AccountMembershipStore.java      per-character storage
  ExpirationParser.java            Manual date, time and time zone parsing
  CountdownFormatter.java          text and colours
  MembershipWidget.java            Account tab widget update and restore
  MembershipLayout.java            single/two-line layout rules
  MembershipText.java              recognising the game's membership line
  MembershipValidator.java         Manual entry vs game days
  TrackingMode.java, TrackingStatus.java, WarningState.java
src/test/java/com/membershipcountdown/   unit tests, simulations, TEST MODE, development launcher
```

## Changelog

- **1.3.1 – Smart Tracking Reliability Fix** (released December 22, 2026):
  - Smart Tracking no longer treats time when the plugin was not running (computer sleep, hibernation, a paused
    process or a system clock jump) as live observation, so it cannot report *A predicted rollover did not happen*
    for a day change it never had the chance to see.
  - After such a pause, the game's day count is not used to judge the estimate until fresh data has arrived (a
    reconnect, or about a minute of live server ticks), so a value from before the pause cannot drop it either.
  - Estimates dropped that way by earlier versions are restored automatically when the saved drop time shows it was
    not a live verdict and the game's current days still fit; others still wait for the next live day change. Not
    every previously dropped estimate can be restored.
  - A predicted day change that does not come while the plugin is watching continuously is still detected on time.
    An established (*Estimated*) estimate is now kept as *Provisional* with its unchanged expiration while the game's
    days still fit it, instead of disappearing; the tooltip says *A predicted day change did not come; kept from
    earlier day changes.* and shows no next expected day change. Days that no longer fit, or the estimate running
    out while days remain, still drop it; a new live day change confirms or re-anchors it. Estimates dropped this way
    in 1.3.0 are shown the same way, without rewriting saved data. Other estimates are dropped as before. The
    estimate is calculated as before; it is not more exact.
  - A Bond redeemed one to two minutes after logging in on a character already shown as *Expired* now gives the
    *Provisional* estimate from its redemption time; before, the redemption was ignored until two minutes had passed. A
    redemption in the first minute still leads to *Learning*. Verified with automated tests and simulations, not yet
    with another real Bond.
  - Added offline, sleep, clock-jump, recovery, kept-estimate, missed-rollover and Bond redemption regression tests.
- **1.3.0 – User Experience Update:**
  - *Settings and usability:* redesigned settings panel with seven sections (Membership Tracking, Manual
    Settings, Smart Tracking, Appearance, Notifications, Advanced, Information); clearer setting names; short
    descriptions on several lines; Advanced and Information collapsed by default; a one-time welcome message for new
    installations.
  - *Account tooltip:* redesigned, with the plugin version, mode and status, clearer status explanations, the
    estimated expiration and next expected day change in your local time zone, learning progress (0-2 of 2) and day
    changes seen live. Only the presentation changed: the Smart Tracking estimate is calculated as before.
  - *Manual mode:* times as `HH:mm` or `HH:mm:ss`; a one-time local time zone suggestion; stricter validation
    with messages that name the field to fix; the tooltip explains a missing or invalid entry.
  - *Information and notifications:* links to the GitHub page and to GitHub Issues; a privacy-safe diagnostic
    summary for bug reports, shown only in your chat; a one-time notice after the plugin is updated (new *Plugin
    update notification* setting).
  - *Safety and fixes:* *Reset learned observations* now asks for confirmation and only resets the character it was
    confirmed for; RuneLite's general *Reset* no longer overwrites a character's tracking mode and Manual expiration
    (previously a Manual character could be switched to Automatic and lose its entered expiration); setting
    changes made just before a character switch are saved for the character they were made for; TEST MODE
    data can no longer receive a real character's settings or resets; the update notice uses the correct RuneLite
    settings profile when profiles are switched before logging in.
  - Developer-only TEST MODE: previews of the update and welcome messages, and a test report that stays readable in
    the game's chat.
- **1.2.3:**
  - Smart Tracking shows a *Provisional* countdown after the first day change it sees live, and becomes
    *Estimated* after two consistent ones. Day changes learned by 1.2.2 are reused.
  - Better protection against false expiries, false renewal notifications and lost learned data during world
    hops, loading screens, reconnects, logins and when the plugin is turned back on.
  - Switching RuneLite settings profiles no longer changes a character's tracking settings or shows a false
    "not saved" message.
  - An estimate that stops matching the game falls back to whole days, and the tooltip says why.
  - An increase in days noticed only at login is described neutrally ("extended or renewed while away").
  - Saved tracking data that cannot be read is kept as a copy instead of being overwritten.
  - Manual mode warns when the game confirms 0 days but your entered date is later (if validation is on).
  - Developer-only TEST MODE: more scenarios, checks that follow your own settings, and a test report that is
    no longer replaced by an older one.
  - Estimates remain estimates, not guaranteed expiration times.
- **1.2.2:** Smart Tracking shows a *Provisional* estimate from the moment a Bond is redeemed (the game's
  redemption message, checked against the game's days after the relog it requires) or from membership days that
  appear while logged in, refined by later live day changes. A setting changed at the login screen is now
  explained at the next login. Developer-only TEST MODE: Accelerated Testing runs every scenario, including a full
  membership lifecycle, on a virtual clock with automatic checks and a test report; simulated "no membership" is now
  shown as *None* in the Account tab instead of the real character's days. Fixed day changes learned in an earlier
  membership being kept after an expiry the plugin did not see, which could mix old and new data.
- **1.2.1:** publication preparation: debug diagnostics now use debug-level logging only (the *Enable debug logging*
  setting was removed), synthetic test data, public README, Plugin Hub build settings. No change to tracking.
- **1.2.0:** Smart Tracking is no longer labelled experimental. No change to the calculation.
- **1.1.5:** a wrong Smart Tracking estimate is discarded 10 minutes after it passes, regardless of login time.
  TEST MODE also writes notifications to the chat.
- **1.1.4:** fixed the Smart Tracking countdown jumping up by 24 hours when the game's day counter updated a few
  seconds late. New *Likely expired* and *Expired* states with recovery on renewal.
- **1.1.3:** optional seconds for the Smart Tracking estimate; single/two-line layout setting.
- **1.1.2:** headless simulation tests with a controllable clock; developer-only TEST MODE.
- **1.1.1:** fixed a character staying in Manual mode while the settings panel showed Automatic.
- **1.1.0:** Automatic and Smart Tracking modes, extension detection, status tooltip.
- **1.0.0:** Manual countdown in the Account tab.

## Acknowledgements

This plugin was developed with substantial assistance from **Claude Code** (Anthropic), an AI coding assistant,
under the direction, review and in-game testing of the author.

## License

BSD 2-Clause "Simplified" License. See [LICENSE](LICENSE).
