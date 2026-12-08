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

- While learning, it shows whole days. It needs two day changes observed **live** (while you stay logged in,
  without logging out or switching worlds), on different days and at a consistent time of day.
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
    provisional estimate is dropped and whole days are shown while learning continues.
  - A provisional estimate never shows *Likely expired* and never marks membership as *Expired*; at its end it
    shows the game's remaining days until the game itself reports 0.
  - Membership noticed only at login without a redemption message, or an extension of active membership, gives no
    provisional estimate.
- Day changes noticed only at login or after a world switch are recorded but not trusted, because their exact time
  is unknown.
- If the estimate stops matching the game, it falls back to whole days (*Insufficient data*).
- When the estimate passes while the game still reports a day, the line reads *Likely expired*. Once the game
  reports 0 days, it reads *Expired*. If membership is renewed, the plugin notices, notifies you and starts learning
  again.
- A new membership after a period without one, including an expiry that happened while you were logged out,
  starts fresh: day changes learned during the previous membership are discarded.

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
- "No membership" is only trusted after the game has reported 0 days for two minutes of a session. If membership
  data ever took that long to arrive for a member, the plugin could treat it as a new membership and relearn.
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
- **Notifications are delivered by RuneLite.** RuneLite's own *Notifications* settings (wrench → RuneLite →
  Notifications) decide whether you see them. With tray notifications, game message notifications and
  "send notifications when focused" all off, a notification sent while you look at the game is not visible.
  Turn on *Game message notification* to also get them in the chat box.
- **Two-line layout:** the Account tab has little vertical space above the *Open Store* button, so two lines use
  tighter line spacing than the game. If they do not fit, a single line is shown. The original layout is restored
  when you switch back or disable the plugin.

## Per-character data and privacy

- All membership data is stored in RuneLite's per-character (RuneScape profile) configuration on your computer:
  tracking mode, manual expiration, last known day count, learned observations, notification state and whether an
  expiry was confirmed. Characters never share data, and character names are not used as identifiers.
- The plugin only **reads** membership values that the game sends to the client (the remaining days and the member
  flag); it never changes game state.
- **No data leaves your computer:** the plugin makes no network requests and uses no external services.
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
  activation, an extension and a reload). At Instant speed the whole run takes well under a second.
- *Stop automated testing* - stops safely. Turning off TEST MODE or accelerated testing, or logging out, also stops it.
- *Show last test report* - writes the summary and failed scenarios to the chat. The full report is in *Last test
  report* (close and reopen the settings to refresh it) and in the client log.

Reading the report: every scenario is PASS only when its checks ran and none failed. Each failure gives the
scenario, the check, the expected and actual value, the simulated time, the tracking status, the confidence and the
day values. The report separates what was verified (the plugin's behaviour for the scripted inputs) from what was
simulated (assumed server behaviour, such as when the days change) and from what still needs a real account. Runs
use only the TEST MODE data, which they clear when they finish; real character data is compared before and after
every scenario. Some checks fail by design when warnings, notifications or the estimate are turned off; the report
notes this. Character switching, Manual and Automatic modes and settings changed while logged out are covered by the
headless tests instead.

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
