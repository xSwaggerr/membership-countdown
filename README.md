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
- **Status tooltip:** hover the membership line to see what the plugin is doing.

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
  Tooltip: *Smart Tracking - Provisional* / *Estimated from first rollover.* / *Live rollovers observed: 1*. A day
  change observed live by version 1.2.2 is reused automatically after updating.
- **Estimated after two:** a second live day change at the same time of day (within 5 minutes) on a later day makes
  it a normal *Estimated* countdown. If a newer live day change happens at a different time of day, the estimate is
  re-anchored to the newer one and stays *Provisional* (*Re-anchored to the latest rollover*); it is never promoted
  on inconsistent data.
- **Provisional estimate after activation:** when you redeem a Bond on a character that has had no membership
  for at least two minutes of the session, the game confirms it in chat ("You've gained 14 days of membership.")
  but keeps showing *None* until you log out and back in. The plugin remembers the time of that message (tooltip:
  *Membership activation pending - log out and back in to apply*). After the relog, if the game's days agree with
  it, the countdown starts from the **redemption time**, e.g. `Membership: ~13d 23h 57m`, and the tooltip reads
  *Smart Tracking - Provisional* / *Estimated from membership activation.* If membership days ever appear while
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
    (*Previous estimate dropped: ...* / *Waiting for a live rollover.*). The original activation time is kept as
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

### Manual
A countdown to an expiration date, time and time zone that you enter yourself, for example from your Jagex account
page. Optionally, it checks your entry against the game's remaining days and tells you if they disagree.

## Accuracy and limitations

- **Smart Tracking is an estimate, not an exact expiration time.** The game client only receives whole membership
  days; the exact expiration time is not available to plugins. Smart Tracking assumes that the day counter drops at
  the same time each day and that membership ends at the final drop. In real-world testing the game's update arrived
  about a minute after the estimate, but no specific accuracy is guaranteed.
- Seconds are display precision only; they do not make the estimate more accurate.
- A **provisional** estimate (from a live activation) is less certain still: if the game's daily drop happens at a
  different time of day than the activation, it can be off by up to a day until the first live day change corrects
  it. A Bond's first day may also not be a full 24 hours.
- Bond detection relies on the exact wording of the game's redemption and login messages, as seen in one real
  redemption. The detection itself has so far been tested only with simulated messages; if the game words them
  differently, the plugin simply falls back to learning from the game's days.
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
- Manual mode is exactly as accurate as the time you enter.
- After a membership expires, you may be able to stay on your current members' world for a while; this has not been
  tested beyond a few seconds.

## Installation

**Plugin Hub publication is pending.** Once Membership Countdown is available on the RuneLite Plugin Hub:

1. Open RuneLite and click the **Plugin Hub** button (the plug icon) in the configuration panel.
2. Search for **Membership Countdown** and click **Install**.

Until then, the plugin can only be run from source (see *Development*).

## Configuration

Open the plugin's settings (wrench icon → *Membership Countdown*). **Log in first:** the settings in the
*Membership* section belong to the character that is currently logged in.

| Section | Setting | Description |
|---|---|---|
| Membership (per character) | Tracking mode | Automatic, Smart Tracking or Manual |
| | Expiration date / time / Time zone | Manual mode only: `YYYY-MM-DD`, 24-hour `HH:mm:ss`, and `UTC`, a region such as `Europe/London`, or an offset such as `+02:00` |
| Smart Tracking | Reset learned observations | Deletes the learned data of the current character |
| Display | Show seconds (Manual) | Seconds in the Manual countdown |
| | Show seconds (Smart Tracking) | Seconds in the estimate (off by default) |
| | Dynamic colors | Yellow/red warning colours on the remaining time only |
| | Show Smart estimate (~) | Off shows whole days only in Smart Tracking |
| | Validate manual expiration | Compares a Manual entry with the game's days |
| | Membership layout | Single line or two lines |
| Notifications | (several) | 3 days, 24 hours / 1 day, 1 hour (Manual only), membership extended or renewed, manual info may be outdated, membership likely expired |

Notes:
- The RuneLite settings panel does not redraw itself. After switching characters, close and reopen the plugin's
  settings to see that character's values. A chat message names the active tracking mode when you log in, and the
  tooltip always shows it.
- Tracking mode and Manual expiration can only be changed while logged in. A change made at the login screen is
  undone, and a chat message explains this at the next login.
- Switching RuneLite settings profiles does not change a character's tracking mode or Manual expiration; those
  belong to the character, not to the settings profile. Settings events for other characters are ignored. This has
  been tested with simulated profile switches only.
- **Notifications are delivered by RuneLite.** RuneLite's own *Notifications* settings (wrench → RuneLite →
  Notifications) decide whether you see them. With tray notifications, game message notifications and
  "send notifications when focused" all off, a notification sent while you look at the game is not visible.
  Turn on *Game message notification* to also get them in the chat box.
- **Two-line layout:** the Account tab has little vertical space above the *Open Store* button, so two lines use
  tighter line spacing than the game. If they do not fit, a single line is shown. The original layout is restored
  when you switch back or disable the plugin.

## Per-character data and privacy

- All membership data is stored in RuneLite's per-character (RuneScape profile) configuration: tracking mode,
  manual expiration, last known day count, learned observations, notification state and whether an expiry was
  confirmed. Characters never share data, and character names are not used as identifiers.
- The plugin only **reads** membership values that the game sends to the client (the remaining days and the member
  flag); it never changes game state.
- **The plugin makes no network requests** and uses no external services. Its data is saved by RuneLite like any
  other plugin setting: if you use a RuneLite account, RuneLite may sync your plugin settings, including this
  plugin's stored tracking data, to RuneLite's servers. Without a RuneLite account it stays on your computer.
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
controllable clock and a fake game client. All test data is synthetic.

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
  Estimated mismatch, unreadable saved data and Manual dates against a confirmed or temporary 0. Turning the plugin off and on and restarting the client are
  simulated with the plugin's own start-up code; they are not real RuneLite restarts. At Instant speed the whole run takes well under a second.
- *Stop automated testing* - stops safely. Turning off TEST MODE or accelerated testing, or logging out, also stops it.
- *Show last test report* - writes the latest run's summary, failed scenarios and failed checks (expected and
  actual values) to the chat. The full report is in the client log. The report is kept by the plugin and is not a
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
