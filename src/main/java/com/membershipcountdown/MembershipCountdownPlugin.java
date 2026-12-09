package com.membershipcountdown;

import com.google.inject.Provides;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Point;
import net.runelite.api.events.BeforeRender;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.ScriptPostFired;
import net.runelite.api.events.VarClientIntChanged;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.VarClientID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.Notifier;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.ProfileChanged;
import net.runelite.client.events.RuneScapeProfileChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.task.Schedule;
import net.runelite.client.ui.overlay.tooltip.Tooltip;
import net.runelite.client.ui.overlay.tooltip.TooltipManager;
import net.runelite.client.util.Text;

@Slf4j
@PluginDescriptor(
	name = "Membership Countdown",
	description = "Shows remaining membership in the Account tab: game days, a learned estimate, or a countdown to your entered expiration",
	tags = {"membership", "account", "countdown", "timer", "expiry", "bond"}
)
public class MembershipCountdownPlugin extends Plugin
{
	private static final List<String> INPUT_KEYS = Arrays.asList(
		MembershipCountdownConfig.TRACKING_MODE_KEY,
		MembershipCountdownConfig.EXPIRY_DATE_KEY,
		MembershipCountdownConfig.EXPIRY_TIME_KEY,
		MembershipCountdownConfig.TIME_ZONE_KEY);
	private static final String CHAT_PREFIX = "Membership Countdown: ";
	/** After login, how long missing game days count as "waiting" rather than "no membership". */
	private static final long WAITING_SECONDS = 60;
	/** The game's message right after a Bond is redeemed; its days only appear after a relog. */
	private static final Pattern REDEMPTION_MESSAGE = Pattern.compile(
		"^You've gained (\\d{1,4}) days? of membership\\.(?: Please log out before attempting to log into members' worlds\\.)?$");
	/** The game's message at the next login. Never a redemption time: it may describe an offline purchase. */
	private static final Pattern LOGIN_MESSAGE = Pattern.compile(
		"^You have gained (\\d{1,4}) days? of membership since you last logged in!$");
	/** The same redemption message again within this time is the same event, not another Bond. */
	static final long DUPLICATE_MESSAGE_SECONDS = 10;

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private ConfigManager configManager;

	@Inject
	private MembershipCountdownConfig config;

	@Inject
	private Notifier notifier;

	@Inject
	private TooltipManager tooltipManager;

	@Inject
	private MembershipWidget membershipWidget;

	@Inject
	private AccountMembershipStore store;

	/** Time source; the real UTC clock in the game, replaced by a controllable clock in tests. */
	Clock clock = Clock.systemUTC();
	/**
	 * True while a settings change comes from the user. RuneLite's config panel changes values on the
	 * Swing thread; profile switches (manual or automatic) post their changes from RuneLite's executor,
	 * and this plugin's own panel mirroring runs on the client thread. Replaceable in tests.
	 */
	BooleanSupplier userEditThread = SwingUtilities::isEventDispatchThread;

	// TEST MODE seam: developer-only simulation, driven by MembershipCountdownTestModePlugin in
	// src/test (never in the release jar). While active, days come from the simulator instead of
	// varp 1780 and all per-character data goes to a separate config group.
	static final String TEST_MODE_GROUP = "membershipcountdown-testmode";
	/** Simulated membership days; null when TEST MODE is off. */
	private IntSupplier testModeDays;
	/** TEST MODE only: receives simulated notifications and chat instead of the player (automated runs). */
	private Consumer<String> testModeSink;
	private AccountMembershipStore realStore;
	private Clock realClock;

	// Session state (client level). Only touched on the client thread.
	/** True from logout / hop / connection loss until the next LOGGED_IN. */
	private boolean interrupted = true;
	/** What last broke continuous observation: LOGIN, HOP, RECONNECT or PLUGIN_START. */
	private String lastInterruption = "LOGIN";
	private long sessionStart;
	private int lastPlayerMember = Integer.MIN_VALUE;
	private int lastRecurring = Integer.MIN_VALUE;
	/** Set while undoing a settings edit made with no character logged in, to ignore its own event. */
	private boolean revertingPanelEdit;

	// Runtime state for the active character. Only touched on the client thread.
	/** RuneScape profile key of the logged-in character, or null when none is identified. */
	private String activeProfileKey;
	private TrackingMode mode = TrackingMode.AUTOMATIC;
	private Instant expiry;
	private WarningState manualWarnings;
	private int lastKnownDays = -1;
	/** Game days seen during the current uninterrupted session, or -1. */
	private int currentDays = -1;
	private long lastDayChangeAt;
	private SmartTracker smart = new SmartTracker();
	private long autoPeriodStart;
	/** When the game confirmed this character's membership ended, or 0. */
	private long expiredAt;
	/** When a settled session showed no membership after an earlier period (persisted), or 0. */
	private long inactiveAt;
	/** No membership confirmed in this uninterrupted, settled session: new days now are a live activation. */
	private boolean inactiveThisSession;
	/** When the game's redemption message was seen (persisted per character), or 0; see {@link #pendingDays}. */
	private long pendingAt;
	private int pendingDays;
	/** Last redemption message accepted, to recognise a repeat of the same event. */
	private long lastRedemptionMessageAt;
	/** Days named by the game's login message in this session, or 0. */
	private int loginGainedDays;
	/** A per-character setting edited with no character logged in was undone; explained at the next login. */
	private boolean rejectedPanelEdit;
	private WarningState autoWarnings;
	private TrackingStatus status;
	private String tooltipText;
	/** The line last put in the Account tab, or null while the game's own text is shown. */
	private String shownLine;
	/** The character's saved Smart Tracking data could not be read on this load (a copy was kept). */
	private boolean smartUnreadable;

	@Provides
	MembershipCountdownConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(MembershipCountdownConfig.class);
	}

	@Override
	protected void startUp()
	{
		membershipWidget.setDebugLog(this::debug);
		clientThread.invoke(() ->
		{
			beginPluginSession();
			loadActiveCharacter();
		});
	}

	/**
	 * Session state for a (re)started plugin. RuneLite reuses the plugin object when it is turned off and
	 * on, and while off it sees no logouts, hops or logins, so nothing from before may be trusted: a
	 * stale "uninterrupted, settled" session made the 0 days every login starts with look like a lapse
	 * (fixed in V1.2.3). Logged in: a fresh, unsettled session. Otherwise: interrupted until the next login.
	 */
	private void beginPluginSession()
	{
		interrupted = client.getGameState() != GameState.LOGGED_IN;
		lastInterruption = "PLUGIN_START";
		sessionStart = nowSeconds();
		currentDays = -1;
		inactiveThisSession = false;
		loginGainedDays = 0;
		lastRedemptionMessageAt = 0;
	}

	@Override
	protected void shutDown()
	{
		clientThread.invoke(() ->
		{
			restoreLine();
			membershipWidget.reset();
			leaveTestMode();
			clearRuntimeState();
		});
	}

	@Subscribe
	public void onRuneScapeProfileChanged(RuneScapeProfileChanged event)
	{
		clientThread.invoke(this::loadActiveCharacter);
	}

	@Subscribe
	public void onProfileChanged(ProfileChanged event)
	{
		// A RuneLite config profile switch replaces the panel fields; re-mirror the active character.
		clientThread.invoke(this::loadActiveCharacter);
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		switch (event.getGameState())
		{
			case LOGIN_SCREEN:
				markInterrupted("LOGIN");
				leaveTestMode();
				loadActiveCharacter();
				break;
			case HOPPING:
				markInterrupted("HOP");
				break;
			case CONNECTION_LOST:
				markInterrupted("RECONNECT");
				break;
			case LOGGED_IN:
				if (interrupted)
				{
					interrupted = false;
					sessionStart = nowSeconds();
					debug("Session started after " + lastInterruption + ": " + gameSnapshot());
				}
				if (!Objects.equals(activeProfileKey, configManager.getRSProfileKey()))
				{
					loadActiveCharacter();
				}
				break;
			default:
				break;
		}
	}

	@Subscribe
	public void onVarbitChanged(VarbitChanged event)
	{
		if (event.getVarpId() == VarPlayerID.ACCOUNT_CREDIT && testModeDays == null)
		{
			onGameDays(client.getVarpValue(VarPlayerID.ACCOUNT_CREDIT));
			refresh();
		}
	}

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		if (testModeDays != null)
		{
			return; // TEST MODE feeds simulated messages through simulateGameMessage instead
		}
		onGameMessage(event.getType(), event.getName(), event.getMessage());
	}

	/**
	 * Recognises the game's own membership messages. Only GAMEMESSAGE lines without a sender qualify:
	 * players cannot send that type, and the duplicate MESBOX copy is ignored.
	 */
	private void onGameMessage(ChatMessageType type, String name, String message)
	{
		if (type != ChatMessageType.GAMEMESSAGE || (name != null && !name.isEmpty()) || message == null
			|| activeProfileKey == null)
		{
			return;
		}
		String text = Text.removeTags(message.replace("<br>", " ").replaceAll("@[a-z_]+@", "")).trim();
		Matcher redemption = REDEMPTION_MESSAGE.matcher(text);
		if (redemption.matches())
		{
			onRedemptionMessage(Integer.parseInt(redemption.group(1)));
			return;
		}
		Matcher login = LOGIN_MESSAGE.matcher(text);
		if (login.matches())
		{
			loginGainedDays = Integer.parseInt(login.group(1));
			debug("Game login message: gained " + loginGainedDays + " days since the last login"
				+ (pendingAt > 0 ? " (pending activation: " + pendingDays + " days)" : " (no redemption seen)"));
		}
	}

	/** The game confirmed a redemption; its days only appear after a relog, so it is kept as pending. */
	private void onRedemptionMessage(int days)
	{
		long now = nowSeconds();
		if (days <= 0)
		{
			return;
		}
		if (lastRedemptionMessageAt > 0 && now >= lastRedemptionMessageAt
			&& now - lastRedemptionMessageAt < DUPLICATE_MESSAGE_SECONDS)
		{
			debug("Repeated redemption message ignored");
			return;
		}
		if (!inactiveThisSession || currentDays > 0)
		{
			// Only a settled session without membership gives a trustworthy start; otherwise days may already run.
			debug("Redemption message (" + days + " days) without a settled no-membership session; not used for an estimate");
			return;
		}
		lastRedemptionMessageAt = now;
		if (pendingAt > 0)
		{
			pendingDays += days; // another Bond later in the same wait: same start, more days
		}
		else
		{
			pendingAt = now;
			pendingDays = days;
		}
		savePending();
		debug("Membership redemption seen at " + Instant.ofEpochSecond(now) + ": " + days + " days; pending activation "
			+ pendingDays + " days from " + Instant.ofEpochSecond(pendingAt) + " until the game reports them");
		refresh();
	}

	/** Reads the character's pending activation; unreadable data counts as none. */
	private void loadPending()
	{
		pendingAt = 0;
		pendingDays = 0;
		String stored = store.get(activeProfileKey, AccountMembershipStore.PENDING_ACTIVATION_KEY);
		String[] parts = stored == null ? new String[0] : stored.split(",");
		if (parts.length == 2)
		{
			long at = parseLong(parts[0]);
			int days = parseInt(parts[1], 0);
			if (at > 0 && days > 0)
			{
				pendingAt = at;
				pendingDays = days;
			}
		}
	}

	private void savePending()
	{
		store.set(activeProfileKey, AccountMembershipStore.PENDING_ACTIVATION_KEY,
			pendingAt > 0 ? pendingAt + "," + pendingDays : null);
	}

	private void clearPending()
	{
		if (pendingAt > 0)
		{
			pendingAt = 0;
			pendingDays = 0;
			savePending();
		}
	}

	/** Drops a pending activation whose days would already have run out (or a nonsensical one). */
	private void dropStalePending(long now)
	{
		if (pendingAt > 0 && (now >= pendingAt + pendingDays * SmartTracker.DAY || pendingAt > now + 60))
		{
			debug("Pending activation from " + Instant.ofEpochSecond(pendingAt) + " expired unused");
			clearPending();
		}
	}

	/** Pending redemption agrees with the game's first days (and the login message, if seen). */
	private boolean pendingFits(int value, long now)
	{
		return pendingAt > 0
			&& (loginGainedDays <= 0 || loginGainedDays == pendingDays)
			&& SmartTracker.fitsGameDays(value, pendingAt + pendingDays * SmartTracker.DAY - now);
	}

	@Subscribe
	public void onVarClientIntChanged(VarClientIntChanged event)
	{
		int index = event.getIndex();
		if (index != VarClientID.PLAYERMEMBER && index != VarClientID.RECURRING_MEMBERSHIP)
		{
			return;
		}
		// The event also fires when the game re-sets the same value; only log real changes.
		int playerMember = client.getVarcIntValue(VarClientID.PLAYERMEMBER);
		int recurring = client.getVarcIntValue(VarClientID.RECURRING_MEMBERSHIP);
		if (playerMember != lastPlayerMember || recurring != lastRecurring)
		{
			lastPlayerMember = playerMember;
			lastRecurring = recurring;
			debug("Membership client var changed: " + gameSnapshot());
		}
	}

	@Subscribe
	public void onWidgetLoaded(WidgetLoaded event)
	{
		if (event.getGroupId() == InterfaceID.ACCOUNT)
		{
			// The interface was (re)built: old widget references and captured text are stale.
			membershipWidget.reset();
			clientThread.invokeLater(this::refresh);
		}
	}

	@Subscribe
	public void onScriptPostFired(ScriptPostFired event)
	{
		membershipWidget.onScriptFinished();
	}

	@Subscribe
	public void onBeforeRender(BeforeRender event)
	{
		if (tooltipText == null)
		{
			return;
		}
		Widget widget = membershipWidget.visibleWidget();
		Point mouse = widget == null ? null : client.getMouseCanvasPosition();
		if (mouse != null && widget.getBounds().contains(mouse.getX(), mouse.getY()))
		{
			tooltipManager.add(new Tooltip(tooltipText));
		}
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (!MembershipCountdownConfig.GROUP.equals(event.getGroup()))
		{
			return;
		}
		String key = event.getKey();
		String value = event.getNewValue();
		boolean userEdit = event.getProfile() == null && userEditThread.getAsBoolean();
		if ((INPUT_KEYS.contains(key) || MembershipCountdownConfig.RESET_SMART_KEY.equals(key)) && !userEdit)
		{
			// A RuneLite profile switch, another character's saved value, or this plugin's own mirroring:
			// never a change to the active character. ProfileChanged re-mirrors the character's values.
			return;
		}
		if (INPUT_KEYS.contains(key))
		{
			String oldValue = event.getOldValue();
			clientThread.invoke(() -> onInputEdited(key, value, oldValue));
		}
		else if (MembershipCountdownConfig.RESET_SMART_KEY.equals(key))
		{
			if ("true".equals(value))
			{
				clientThread.invoke(this::resetSmartTracking);
			}
		}
		else if (!AccountMembershipStore.INTERNAL_KEYS.contains(key))
		{
			clientThread.invoke(this::refresh);
		}
	}

	@Schedule(period = 1, unit = ChronoUnit.SECONDS)
	public void scheduleRefresh()
	{
		clientThread.invokeLater(this::refresh);
	}

	private void markInterrupted(String context)
	{
		if (!interrupted)
		{
			debug("Session interrupted (" + context + "); next membership day change will not count as a live rollover");
		}
		interrupted = true;
		lastInterruption = context;
		currentDays = -1;
		inactiveThisSession = false;
		loginGainedDays = 0;
		lastRedemptionMessageAt = 0;
	}

	/** Swaps runtime state to whichever character is logged in now (or none). */
	private void loadActiveCharacter()
	{
		restoreLine();
		membershipWidget.reset();
		clearRuntimeState();

		activeProfileKey = client.getGameState() == GameState.LOGGED_IN ? configManager.getRSProfileKey() : null;
		if (activeProfileKey == null)
		{
			// Panel fields keep the last character's values: blanking them here left a panel opened at
			// the login screen showing "Automatic" while the next character ran another mode.
			return;
		}

		boolean migratedToManual = false;
		boolean panelModeChanged = false;
		if (testModeDays != null)
		{
			// TEST MODE seam: Smart Tracking unless a scenario stored another mode in the simulated data.
			String simulatedMode = store.get(activeProfileKey, MembershipCountdownConfig.TRACKING_MODE_KEY);
			mode = simulatedMode == null ? TrackingMode.SMART : TrackingMode.resolve(simulatedMode, "", "");
		}
		else
		{
			migratedToManual = migrateTrackingMode();
			panelModeChanged = mirrorInputsToConfigPanel();
			mode = TrackingMode.resolve(store.get(activeProfileKey, MembershipCountdownConfig.TRACKING_MODE_KEY), "", "");
		}
		lastKnownDays = parseInt(store.get(activeProfileKey, AccountMembershipStore.LAST_KNOWN_DAYS_KEY), -1);
		String savedSmart = store.get(activeProfileKey, AccountMembershipStore.SMART_TRACKING_KEY);
		smart = SmartTracker.parse(savedSmart);
		smartUnreadable = smart.isUnreadable();
		if (smartUnreadable)
		{
			// Never lose data this version cannot read (corrupt, or written by a newer version): keep one
			// copy before anything is saved over it. An existing copy is never replaced.
			if (store.get(activeProfileKey, AccountMembershipStore.SMART_TRACKING_UNREADABLE_KEY) == null)
			{
				store.set(activeProfileKey, AccountMembershipStore.SMART_TRACKING_UNREADABLE_KEY, savedSmart);
			}
			debug("Saved Smart Tracking data could not be read (" + savedSmart.length()
				+ " characters); a copy was kept and learning starts again");
		}
		autoPeriodStart = parseLong(store.get(activeProfileKey, AccountMembershipStore.AUTO_PERIOD_KEY));
		autoWarnings = WarningState.parse(store.get(activeProfileKey, AccountMembershipStore.AUTO_WARNING_STATE_KEY), autoPeriodStart);
		expiredAt = parseLong(store.get(activeProfileKey, AccountMembershipStore.EXPIRED_AT_KEY));
		inactiveAt = parseLong(store.get(activeProfileKey, AccountMembershipStore.INACTIVE_AT_KEY));
		loadPending();
		ExpirationParser.Result manual = loadManualExpiry();
		debug("Loaded character settings: mode=" + mode.name() + ", lastKnownDays=" + lastKnownDays
			+ ", smart=" + smart.confidence() + " (" + smart.acceptedCount() + " accepted of "
			+ smart.getObservations().size() + " observations), saved manual expiration valid=" + manual.isValid());

		// The settings panel never redraws by itself, so say which mode is really active.
		if (rejectedPanelEdit && testModeDays == null)
		{
			rejectedPanelEdit = false;
			chat("A setting change made while logged out was not saved: Tracking mode and Manual expiration are "
				+ "saved per character, so change them while logged in. This character uses the " + mode
				+ " tracking mode. Close and reopen the plugin settings to see its values.");
		}
		else if (migratedToManual)
		{
			chat("Tracking mode set to Manual because this character has a manual expiration from V1.0. "
				+ "Choose Automatic in the plugin settings to use the game's membership days.");
		}
		else if (panelModeChanged)
		{
			chat("This character uses the " + mode + " tracking mode. "
				+ "If the plugin settings are open, close and reopen them to see it.");
		}
		onGameDays(readGameDays());
		refresh();
	}

	/**
	 * V1.0 characters have no stored mode. Keep anyone who entered manual data on Manual so no
	 * saved expiration is ignored; everyone else starts on Automatic. Runs once per character.
	 *
	 * @return true when this call migrated the character to Manual
	 */
	private boolean migrateTrackingMode()
	{
		String stored = store.get(activeProfileKey, MembershipCountdownConfig.TRACKING_MODE_KEY);
		TrackingMode resolved = TrackingMode.resolve(stored,
			store.getInput(activeProfileKey, MembershipCountdownConfig.EXPIRY_DATE_KEY),
			store.getInput(activeProfileKey, MembershipCountdownConfig.EXPIRY_TIME_KEY));
		if (resolved.name().equals(stored))
		{
			return false;
		}
		store.set(activeProfileKey, MembershipCountdownConfig.TRACKING_MODE_KEY, resolved.name());
		debug("Tracking mode for this character set to " + resolved.name()
			+ (resolved == TrackingMode.MANUAL ? " (kept existing manual expiration)" : " (new character)"));
		return resolved == TrackingMode.MANUAL;
	}

	/**
	 * Parses the active character's saved manual inputs and keeps the stored timestamp in sync.
	 * The countdown state is only loaded in Manual mode; Automatic and Smart never see it, while
	 * the saved inputs stay untouched for a later switch back to Manual.
	 */
	private ExpirationParser.Result loadManualExpiry()
	{
		ExpirationParser.Result result = ExpirationParser.parse(
			store.getInput(activeProfileKey, MembershipCountdownConfig.EXPIRY_DATE_KEY),
			store.getInput(activeProfileKey, MembershipCountdownConfig.EXPIRY_TIME_KEY),
			store.getInput(activeProfileKey, MembershipCountdownConfig.TIME_ZONE_KEY));

		Instant parsed = result.getExpiry();
		store.set(activeProfileKey, AccountMembershipStore.EXPIRY_TIMESTAMP_KEY,
			parsed == null ? null : Long.toString(parsed.getEpochSecond()));
		if (mode == TrackingMode.MANUAL && parsed != null)
		{
			expiry = parsed;
			manualWarnings = WarningState.parse(store.get(activeProfileKey, AccountMembershipStore.WARNING_STATE_KEY), parsed.getEpochSecond());
		}
		else
		{
			expiry = null;
			manualWarnings = null;
		}
		refresh();
		return result;
	}

	private void onInputEdited(String key, String value, String oldValue)
	{
		if (revertingPanelEdit)
		{
			return;
		}
		if (activeProfileKey == null)
		{
			// No character identified: never save; put the field back to what it showed before.
			revertingPanelEdit = true;
			try
			{
				if (oldValue == null)
				{
					configManager.unsetConfiguration(MembershipCountdownConfig.GROUP, key);
				}
				else
				{
					configManager.setConfiguration(MembershipCountdownConfig.GROUP, key, oldValue);
				}
			}
			finally
			{
				revertingPanelEdit = false;
			}
			debug("Ignored a change to " + key + " because no character is logged in");
			rejectedPanelEdit = true;
			return;
		}
		if (testModeDays != null)
		{
			chat("TEST MODE is on: this setting change was not saved. Turn TEST MODE off first.");
			return;
		}
		if (!store.setInput(activeProfileKey, key, value))
		{
			return; // unchanged, or our own mirror write
		}
		if (MembershipCountdownConfig.TRACKING_MODE_KEY.equals(key))
		{
			mode = TrackingMode.resolve(store.getInput(activeProfileKey, key), "", "");
			// Drop whatever the previous mode put in the widget and its runtime countdown state.
			restoreLine();
			loadManualExpiry();
			debug("Tracking mode changed to " + mode.name());
			chat("Tracking mode for this character: " + mode + ".");
			return;
		}
		ExpirationParser.Result result = loadManualExpiry();
		String note = mode == TrackingMode.MANUAL ? "" : " (used when Tracking mode is Manual)";
		if (result.getError() != null)
		{
			chat(result.getError() + note);
		}
		else if (result.isValid())
		{
			chat("Manual expiration saved for this character" + note + ".");
		}
	}

	private void resetSmartTracking()
	{
		if (activeProfileKey != null)
		{
			smart.reset();
			saveSmart();
			clearPending();
			debug("Smart Tracking observations reset by user");
			chat("Smart Tracking observations reset for this character.");
			refresh();
		}
		configManager.unsetConfiguration(MembershipCountdownConfig.GROUP, MembershipCountdownConfig.RESET_SMART_KEY);
	}

	/**
	 * Shows the active character's saved inputs in the shared config panel fields.
	 *
	 * @return true if the tracking mode field had to change (an open panel may now be stale)
	 */
	private boolean mirrorInputsToConfigPanel()
	{
		boolean modeChanged = false;
		for (String key : INPUT_KEYS)
		{
			String wanted = store.getInput(activeProfileKey, key);
			String shown = configManager.getConfiguration(MembershipCountdownConfig.GROUP, key);
			if (!wanted.equals(shown == null ? "" : shown.trim()))
			{
				configManager.setConfiguration(MembershipCountdownConfig.GROUP, key, wanted);
				modeChanged |= MembershipCountdownConfig.TRACKING_MODE_KEY.equals(key);
			}
		}
		return modeChanged;
	}

	/**
	 * Handles a membership day value from varp 1780 (whole days, sent by the server). Detects
	 * extensions, records decreases for Smart Tracking and keeps the last known value per character.
	 */
	private void onGameDays(int value)
	{
		if (activeProfileKey == null || !gameDaysUsable())
		{
			// Hopping, loading after a hop, reconnecting or logged out: the client may still hold the old
			// world's value or a cleared 0. Neither says anything about membership (fixed in V1.2.3).
			return;
		}
		long now = nowSeconds();
		if (value <= 0)
		{
			// 0 means no membership credit, or no data received yet: never a usable observation. Only a
			// drop seen in a settled session is the game ending membership, never one right after a
			// login or hop, when the value may be stale or not yet sent.
			if (currentDays > 0 && now - sessionStart >= SmartTracker.SETTLE_SECONDS)
			{
				debug("Membership days dropped to " + value + ": " + gameSnapshot());
				// Seen live in this session (not the 0 every login starts with): the game ended membership.
				markExpired(now, "the game's day count dropped to 0 while logged in");
			}
			currentDays = -1;
			return;
		}
		if (expiredAt > 0)
		{
			if (estimateStillFits(value, now))
			{
				// The marked end is contradicted by days that fit the running estimate: it was not real.
				debug("Membership days " + value + " match the current estimate; expiry marker from "
					+ Instant.ofEpochSecond(expiredAt) + " withdrawn, tracking data kept");
				expiredAt = 0;
				store.set(activeProfileKey, AccountMembershipStore.EXPIRED_AT_KEY, null);
			}
			else
			{
				onNewPeriod(value, now);
				return;
			}
		}
		if (pendingAt > 0 || inactiveAt > 0 || inactiveThisSession)
		{
			if (estimateStillFits(value, now))
			{
				// Fits the old period's estimate: the "no membership" was a data delay, not a lapse.
				debug("Membership days " + value + " match the current estimate; not a new membership period");
				clearInactive();
			}
			else
			{
				onNewPeriod(value, now);
				return;
			}
		}

		boolean continuous = currentDays > 0;
		int previous = continuous ? currentDays : lastKnownDays;
		SmartTracker.Change change = SmartTracker.classify(previous, value);
		SmartTracker.Confidence before = smart.confidence();
		currentDays = value;
		if (!continuous || change != SmartTracker.Change.NONE)
		{
			lastDayChangeAt = now;
		}
		if (change != SmartTracker.Change.NONE)
		{
			debug("Membership days " + previous + " -> " + value + " at " + Instant.ofEpochSecond(now)
				+ (continuous ? " (seen live)" : " (first value after " + lastInterruption + ")") + ": " + gameSnapshot());
		}

		if (change == SmartTracker.Change.EXTENSION)
		{
			onExtension(previous, value, continuous, now);
		}
		else if (change == SmartTracker.Change.DECREASE)
		{
			long activation = smart.getActivationEpoch();
			SmartTracker.Observation o = smart.recordDecrease(previous, value, now, continuous, now - sessionStart, lastInterruption);
			saveSmart();
			debug("Smart Tracking observation " + (o.accepted ? "ACCEPTED" : "rejected: " + o.rejectReason));
			if (o.accepted && activation > 0 && smart.acceptedCount() == 1)
			{
				// Research data: does the counter tick down at the activation's time of day?
				debug("First live rollover is " + SmartTracker.timeOfDayDistance(now, activation)
					+ " s from the activation's time of day; provisional estimate re-anchored to it");
			}
		}
		if (smart.confidence() != before)
		{
			debug("Smart Tracking confidence " + before + " -> " + smart.confidence());
		}

		if (value != lastKnownDays)
		{
			lastKnownDays = value;
			store.set(activeProfileKey, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, Integer.toString(value));
		}
		if (autoPeriodStart <= 0)
		{
			startNewMembershipPeriod(now);
		}
	}

	/** Membership days are only trusted while logged in, in a session not interrupted by a hop or reconnect. */
	private boolean gameDaysUsable()
	{
		return !interrupted && client.getGameState() == GameState.LOGGED_IN;
	}

	/**
	 * These days continue the period the saved data describes (no pending redemption): its estimate, or
	 * for Insufficient data its latest rollover, still fits them. Then a 0 before them was missing data,
	 * not an end of membership, and nothing is reset. Learning data has no timeline to check.
	 */
	private boolean estimateStillFits(int value, long now)
	{
		return pendingAt == 0 && smart.timelineFits(value, now);
	}

	private void clearInactive()
	{
		inactiveAt = 0;
		inactiveThisSession = false;
		store.set(activeProfileKey, AccountMembershipStore.INACTIVE_AT_KEY, null);
	}

	/**
	 * Safety net, run once per refresh: picks up varp 1780 even if no VarbitChanged event reached
	 * the plugin for it. In V1.1.0 the value arrived after the character was loaded without the
	 * plugin seeing it, so Manual validation never compared against the game's days.
	 */
	private void syncGameDays()
	{
		int value = readGameDays();
		if (value != Math.max(currentDays, 0))
		{
			onGameDays(value);
		}
	}

	private void onExtension(int previous, int value, boolean continuous, long now)
	{
		int increase = value - previous;
		// The rollover time may change with a new purchase, so old observations are no longer trusted.
		smart.reset();
		saveSmart();
		clearPending();
		startNewMembershipPeriod(now);
		debug("Membership extension detected: +" + increase + " days; Smart Tracking observations cleared");

		if (config.warningsEnabled() && config.notifyExtension())
		{
			// Seen live it is an extension. Otherwise offline days may hide part of the increase, and the
			// membership may have ended and been renewed meanwhile: say only what the game's days show.
			String message = continuous
				? "Membership increased by " + increase + (increase == 1 ? " day." : " days.")
				: "The game now reports " + value + " membership days, " + increase
				+ (increase == 1 ? " day" : " days") + " more than when this character was last seen"
				+ " (extended or renewed while away).";
			if (mode == TrackingMode.MANUAL)
			{
				message += " Your saved expiration information may need updating.";
				if (manualWarnings != null && manualWarnings.markOutdated())
				{
					saveManualWarnings(); // this already covers the "may be outdated" warning
				}
			}
			notifyUser(message);
		}
	}

	/** Records that the game confirmed the end of membership; kept per character until renewal. */
	private void markExpired(long now, String reason)
	{
		if (expiredAt > 0)
		{
			return;
		}
		expiredAt = now;
		store.set(activeProfileKey, AccountMembershipStore.EXPIRED_AT_KEY, Long.toString(now));
		long estimate = smart.estimatedExpiry();
		debug("Membership expired: " + reason + " at " + Instant.ofEpochSecond(now)
			+ (estimate > 0 ? "; Smart Tracking estimate was " + Instant.ofEpochSecond(estimate)
			+ " (" + (now - estimate) + " s difference)" : ""));
	}

	/**
	 * Membership days appeared after confirmed inactivity: a confirmed expiry, or a settled session with
	 * no membership (Bond, subscription, another device...). Starts a new membership period.
	 */
	private void onNewPeriod(int value, long now)
	{
		// Only a 0 confirmed earlier in this same settled session gives a trustworthy activation time.
		boolean live = inactiveThisSession;
		// The game's redemption message is earlier and more exact, but only if the game's days agree with it.
		boolean fromMessage = pendingFits(value, now);
		long redeemedAt = pendingAt;
		int redeemedDays = pendingDays;
		if (pendingAt > 0 && !fromMessage)
		{
			debug("Pending activation (" + pendingDays + " days from " + Instant.ofEpochSecond(pendingAt)
				+ ") does not match the game's " + value + " days" + (loginGainedDays > 0 ? " / login message "
				+ loginGainedDays + " days" : "") + "; not used");
		}
		clearPending();
		boolean renewal = expiredAt > 0 || lastKnownDays > 0;
		expiredAt = 0;
		inactiveAt = 0;
		inactiveThisSession = false;
		store.set(activeProfileKey, AccountMembershipStore.EXPIRED_AT_KEY, null);
		store.set(activeProfileKey, AccountMembershipStore.INACTIVE_AT_KEY, null);
		currentDays = value;
		lastDayChangeAt = now;
		lastKnownDays = value;
		store.set(activeProfileKey, AccountMembershipStore.LAST_KNOWN_DAYS_KEY, Integer.toString(value));
		// A new purchase may come with a new rollover time, so old observations are no longer trusted.
		if (fromMessage)
		{
			smart.recordActivation(redeemedAt, redeemedDays);
		}
		else if (live)
		{
			smart.recordActivation(now, value);
		}
		else
		{
			smart.reset();
		}
		saveSmart();
		startNewMembershipPeriod(now);
		debug("New membership period: game reports " + value + " days at " + Instant.ofEpochSecond(now)
			+ (fromMessage ? " (provisional estimate from the redemption message at " + Instant.ofEpochSecond(redeemedAt) + ")"
			: live ? " (activation seen live: provisional estimate)" : " (first value after " + lastInterruption + ")")
			+ "; previous Smart Tracking observations cleared: " + gameSnapshot());
		if (renewal && config.warningsEnabled() && config.notifyExtension())
		{
			notifyUser("Membership renewed: the game reports " + value + (value == 1 ? " day." : " days."));
		}
	}

	/** A settled session shows no membership days: the next days that appear start a new period. */
	private void confirmInactive(long now)
	{
		if (inactiveThisSession)
		{
			return;
		}
		inactiveThisSession = true;
		debug("No membership confirmed in a settled session: " + gameSnapshot());
		if (inactiveAt == 0 && expiredAt == 0 && lastKnownDays > 0)
		{
			inactiveAt = now;
			store.set(activeProfileKey, AccountMembershipStore.INACTIVE_AT_KEY, Long.toString(now));
		}
	}

	/** New membership period (first sighting or extension): day warnings may fire again once. */
	private void startNewMembershipPeriod(long now)
	{
		autoPeriodStart = now;
		store.set(activeProfileKey, AccountMembershipStore.AUTO_PERIOD_KEY, Long.toString(now));
		autoWarnings = WarningState.parse(null, now);
	}

	/** Recomputes what to show for the active mode and updates the widget, status and warnings. */
	private void refresh()
	{
		if (activeProfileKey == null)
		{
			setStatus(null);
			return;
		}
		syncGameDays();
		long now = nowSeconds();
		dropStalePending(now);
		if (currentDays <= 0 && !interrupted && now - sessionStart >= SmartTracker.SETTLE_SECONDS)
		{
			confirmInactive(now);
		}
		if (mode == TrackingMode.MANUAL)
		{
			refreshManual(now);
		}
		else
		{
			refreshFromGameDays(now);
		}
	}

	/** Automatic and Smart Tracking modes. */
	private void refreshFromGameDays(long now)
	{
		int days = currentDays;
		if (mode == TrackingMode.SMART && days > 0)
		{
			long unchangedSince = Math.max(sessionStart + SmartTracker.SETTLE_SECONDS, lastDayChangeAt);
			if (smart.checkProvisional(days, now))
			{
				saveSmart();
				debug("Provisional estimate dropped (" + smart.getInvalidation().reason + "); the game reports "
					+ days + " day(s)");
			}
			else if (smart.checkContradiction(unchangedSince, now))
			{
				saveSmart();
				debug("A predicted rollover passed without a day change; Smart Tracking marked insufficient");
			}
			else if (smart.checkExpiryPassed(days, now))
			{
				saveSmart();
				debug("Estimated expiry passed over 10 minutes ago but the game still reports " + days
					+ " day(s); estimate discarded, Smart Tracking marked insufficient");
			}
		}

		boolean colors = config.dynamicColors();
		if (days <= 0)
		{
			boolean settled = !interrupted && now - sessionStart >= WAITING_SECONDS;
			long estimate = smart.estimatedExpiry();
			// Only a confirmed estimate: a provisional one never turns into an Expired status by itself.
			if (settled && mode == TrackingMode.SMART && smart.confidence() == SmartTracker.Confidence.ESTIMATED
				&& now >= estimate)
			{
				// Not seen live (e.g. logged out across it), but the estimate passed and the game reports no days.
				markExpired(now, "estimated expiry passed and the game reports no membership days");
			}
			if (pendingAt > 0)
			{
				// The game still shows no membership until a relog; keep its text and explain.
				showNoMembership(colors);
				setStatus(TrackingStatus.MEMBERSHIP_PENDING);
				return;
			}
			if (expiredAt > 0 && !interrupted)
			{
				setStatus(TrackingStatus.EXPIRED);
				showLine(CountdownFormatter.expiredLine(colors), null);
				return;
			}
			showNoMembership(colors);
			setStatus(settled ? TrackingStatus.NO_ACTIVE_MEMBERSHIP : TrackingStatus.WAITING_FOR_GAME_DATA);
			return;
		}

		processDayWarnings(days);
		long remaining = mode == TrackingMode.SMART && config.showEstimate()
			? smart.estimateRemainingSeconds(days, now) : SmartTracker.NO_ESTIMATE;
		boolean likelyExpired = remaining != SmartTracker.NO_ESTIMATE && remaining <= 0;
		// One status per refresh, so the debug log only records real changes.
		setStatus(likelyExpired ? TrackingStatus.SMART_LIKELY_EXPIRED
			: mode == TrackingMode.SMART ? TrackingStatus.forSmart(smart.confidence()) : TrackingStatus.AUTOMATIC_AVAILABLE);

		if (remaining != SmartTracker.NO_ESTIMATE)
		{
			if (likelyExpired)
			{
				// The estimate has passed but the game still reports days: never wrap to another day.
				showLine(CountdownFormatter.likelyExpiredLine(colors), null);
				if (autoWarnings != null && autoWarnings.markLikelyExpired())
				{
					store.set(activeProfileKey, AccountMembershipStore.AUTO_WARNING_STATE_KEY, autoWarnings.serialize());
					debug("Smart Tracking estimate passed at " + Instant.ofEpochSecond(smart.estimatedExpiry())
						+ " while the game still reports " + days + " day(s)");
					if (config.warningsEnabled() && config.notifyLikelyExpired())
					{
						notifyUser("Your membership has likely expired (Smart Tracking estimate). You may be able to stay "
							+ "on your current members' world until you log out, switch worlds or are logged out.");
					}
				}
				return;
			}
			boolean seconds = config.showSmartSeconds();
			// With seconds: fall back to minutes if too wide. Without: fall back to hours.
			showLine(
				CountdownFormatter.estimatedLine(remaining, colors, true, seconds),
				CountdownFormatter.estimatedLine(remaining, colors, seconds, false));
			return;
		}
		boolean twoLines = config.membershipLayout() == MembershipLayout.TWO_LINES;
		if (testModeDays == null && (days > CountdownFormatter.MAX_DISPLAY_DAYS || (!colors && !twoLines)))
		{
			restoreLine(); // the game's own text already says exactly this
		}
		else
		{
			showLine(CountdownFormatter.dayLine(days, colors), null);
		}
	}

	/** Day-level warnings from whole game days: never an hour-based claim. */
	private void processDayWarnings(int days)
	{
		if (!config.warningsEnabled() || autoWarnings == null)
		{
			return;
		}
		Set<WarningState.Warning> enabled = enabledWarnings();
		enabled.remove(WarningState.Warning.ONE_HOUR);
		WarningState.Warning warning = autoWarnings.processCountdown(days * CountdownFormatter.DAY, enabled);
		store.set(activeProfileKey, AccountMembershipStore.AUTO_WARNING_STATE_KEY, autoWarnings.serialize());
		if (warning != null)
		{
			notifyUser("The game reports " + days + (days == 1 ? " day" : " days") + " of membership left.");
		}
	}

	/** Manual mode: V1.0 behaviour, countdown from the entered absolute expiration. */
	private void refreshManual(long now)
	{
		if (expiry == null)
		{
			restoreLine();
			setStatus(TrackingStatus.MANUAL_MISSING);
			return;
		}

		long remaining = Math.max(0, expiry.getEpochSecond() - now);
		// 0 only counts once a settled, uninterrupted session confirmed it; never the 0 of a login or hop.
		int gameDays = currentDays > 0 ? currentDays : inactiveThisSession && !interrupted ? 0 : -1;
		MembershipValidator.Result validation = config.validateMembership()
			? MembershipValidator.validate(remaining, gameDays)
			: MembershipValidator.Result.UNAVAILABLE;
		if (validation.isDiscrepancy())
		{
			restoreLine();
			setStatus(TrackingStatus.MANUAL_OUTDATED);
			if (config.warningsEnabled() && config.notifyOutdated() && manualWarnings.markOutdated())
			{
				saveManualWarnings();
				notifyUser(validation == MembershipValidator.Result.GAME_REPORTS_MORE
					? "The game reports more membership days than your entered expiration. "
					+ "Your membership may have been extended - please update the expiration date."
					: "The game reports fewer membership days than your entered expiration. "
					+ "Your expiration information may be outdated - please update it.");
			}
			return;
		}
		setStatus(TrackingStatus.MANUAL_CONFIGURED);

		if (config.warningsEnabled())
		{
			WarningState.Warning warning = manualWarnings.processCountdown(remaining, enabledWarnings());
			saveManualWarnings();
			if (warning != null)
			{
				notifyUser("Your OSRS membership expires in " + warning.label
					+ " or less (based on your entered expiration).");
			}
		}

		boolean colors = config.dynamicColors();
		showLine(
			CountdownFormatter.membershipLine(remaining, config.showSeconds(), colors),
			CountdownFormatter.membershipLine(remaining, false, colors));
	}

	private void setStatus(TrackingStatus newStatus)
	{
		if (newStatus != status)
		{
			debug("Tracking status: " + (newStatus == null ? "none" : newStatus.label));
		}
		status = newStatus;
		if (newStatus == null)
		{
			tooltipText = null;
			return;
		}
		StringBuilder text = new StringBuilder("Membership Countdown</br>");
		if (testModeDays != null)
		{
			text.append("TEST MODE - simulated data, not your membership</br>");
		}
		text.append(newStatus.label);
		if (newStatus == TrackingStatus.SMART_PROVISIONAL)
		{
			text.append("</br>").append(provisionalSource());
		}
		if (mode == TrackingMode.SMART)
		{
			text.append("</br>Live rollovers observed: ").append(smart.acceptedCount());
			if (smartUnreadable)
			{
				text.append("</br>Saved data could not be read; a copy was kept.");
			}
		}
		if (newStatus == TrackingStatus.SMART_ESTIMATED)
		{
			text.append("</br>~ = estimate, not exact");
		}
		else if (newStatus == TrackingStatus.SMART_PROVISIONAL)
		{
			text.append("</br>~ = provisional estimate, not a confirmed expiration");
		}
		else if (newStatus == TrackingStatus.SMART_LEARNING || newStatus == TrackingStatus.SMART_INSUFFICIENT_DATA)
		{
			SmartTracker.Invalidation dropped = smart.getInvalidation();
			if (dropped != null)
			{
				text.append("</br>Previous estimate dropped: ").append(dropped.reason).append('.');
			}
			if (newStatus == TrackingStatus.SMART_LEARNING || dropped != null)
			{
				text.append("</br>Waiting for a live rollover.");
			}
		}
		tooltipText = text.toString();
	}

	/** Which data a provisional estimate comes from, for the tooltip. */
	private String provisionalSource()
	{
		if (smart.acceptedCount() == 0)
		{
			return "Estimated from membership activation.";
		}
		if (smart.reanchoredAfterConflict())
		{
			return "Re-anchored to the latest rollover (an earlier one was at a different time).";
		}
		return smart.getActivationEpoch() > 0 ? "Estimated from membership activation, re-anchored to a live rollover."
			: "Estimated from first rollover.";
	}

	private Set<WarningState.Warning> enabledWarnings()
	{
		Set<WarningState.Warning> enabled = EnumSet.noneOf(WarningState.Warning.class);
		if (config.notifyThreeDays())
		{
			enabled.add(WarningState.Warning.THREE_DAYS);
		}
		if (config.notifyTwentyFourHours())
		{
			enabled.add(WarningState.Warning.TWENTY_FOUR_HOURS);
		}
		if (config.notifyOneHour())
		{
			enabled.add(WarningState.Warning.ONE_HOUR);
		}
		return enabled;
	}

	private void saveManualWarnings()
	{
		store.set(activeProfileKey, AccountMembershipStore.WARNING_STATE_KEY, manualWarnings.serialize());
	}

	private void saveSmart()
	{
		store.set(activeProfileKey, AccountMembershipStore.SMART_TRACKING_KEY, smart.serialize());
	}

	/** Membership-related game values for debug logs. No names or account identifiers. */
	private String gameSnapshot()
	{
		return (testModeDays == null ? "" : "simulatedDays=" + testModeDays.getAsInt() + ", ")
			+ "varp1780(account_credit)=" + client.getVarpValue(VarPlayerID.ACCOUNT_CREDIT)
			+ ", varc103(playermember)=" + client.getVarcIntValue(VarClientID.PLAYERMEMBER)
			+ ", varc226(recurring_membership)=" + client.getVarcIntValue(VarClientID.RECURRING_MEMBERSHIP)
			+ ", varp4731(login_time, research only)=" + client.getVarpValue(VarPlayerID.LOGIN_TIME)
			+ ", world=" + client.getWorld();
	}

	private void debug(String message)
	{
		// Diagnostics only: visible when RuneLite runs with --debug. Only meaningful events are logged.
		log.debug("[Membership Countdown] {}{}", testModeDays == null ? "" : "[TEST MODE] ", message);
	}

	private void notifyUser(String message)
	{
		if (testModeDays == null)
		{
			notifier.notify(message);
			return;
		}
		if (testModeSink != null)
		{
			testModeSink.accept("notify: " + message);
			return;
		}
		notifier.notify("[TEST MODE] " + message);
		// TEST MODE seam: RuneLite may show nothing for a notification while the client is focused
		// (its own Notification settings), so simulations also echo each one to the chat.
		if (client.getGameState() == GameState.LOGGED_IN)
		{
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "[TEST MODE] Notification: " + message, null);
		}
	}

	/**
	 * No membership: the game's own text says so. In TEST MODE that text belongs to the real character
	 * (who may be a member), so a labelled simulated "None" is shown instead.
	 */
	private void showNoMembership(boolean colors)
	{
		if (testModeDays == null)
		{
			restoreLine();
			return;
		}
		showLine(CountdownFormatter.PREFIX + (colors ? "<col=" + CountdownFormatter.RED + ">None</col>" : "None"), null);
	}

	private void restoreLine()
	{
		shownLine = null;
		membershipWidget.restore();
	}

	/** Puts a line in the Account tab; in TEST MODE the "Membership:" label becomes "TEST MODE:". */
	private void showLine(String line, String fallback)
	{
		shownLine = testModeLabel(line);
		membershipWidget.show(testModeLabel(line), testModeLabel(fallback),
			config.membershipLayout() == MembershipLayout.TWO_LINES);
	}

	private String testModeLabel(String line)
	{
		return testModeDays == null || line == null ? line : line.replaceFirst("^" + CountdownFormatter.PREFIX, "TEST MODE: ");
	}

	/** Membership days from the game (varp 1780), or the simulated value while TEST MODE is on. */
	private int readGameDays()
	{
		return testModeDays != null ? testModeDays.getAsInt() : client.getVarpValue(VarPlayerID.ACCOUNT_CREDIT);
	}

	// ---- TEST MODE seam: package-private hooks for MembershipCountdownTestModePlugin (src/test). ----

	boolean isTestModeActive()
	{
		return testModeDays != null;
	}

	/**
	 * Starts simulating for the logged-in character. Real varp 1780, the real clock and the real
	 * per-character data are left alone: days come from {@code simulatedDays}, time from
	 * {@code simulatedClock}, and every read and write goes to {@link #TEST_MODE_GROUP}.
	 * Client thread only.
	 *
	 * @return false when no character is logged in
	 */
	boolean enterTestMode(Clock simulatedClock, IntSupplier simulatedDays)
	{
		if (activeProfileKey == null || testModeDays != null)
		{
			return testModeDays != null;
		}
		realStore = store;
		realClock = clock;
		store = new AccountMembershipStore(configManager, TEST_MODE_GROUP);
		clock = simulatedClock;
		testModeDays = simulatedDays;
		startFreshSession("TEST_MODE_START");
		chat("TEST MODE on. The Account tab now shows SIMULATED data, not your membership.");
		return true;
	}

	/** Back to real data. Client thread only. */
	void exitTestMode()
	{
		if (testModeDays == null)
		{
			return;
		}
		leaveTestMode();
		startFreshSession("TEST_MODE_END");
		chat("TEST MODE off. Showing your real membership again.");
	}

	/** Simulated world hop: the next simulated day change will not count as a live rollover. */
	void simulateWorldHop()
	{
		if (testModeDays != null)
		{
			markInterrupted("HOP");
			startFreshSession("HOP");
		}
	}

	/**
	 * Restarts the running simulation on new simulated days and a new clock (a new session on the
	 * simulated data), without leaving TEST MODE. Client thread only.
	 *
	 * @return false when TEST MODE is off
	 */
	boolean restartTestMode(Clock simulatedClock, IntSupplier simulatedDays)
	{
		if (testModeDays == null)
		{
			return false;
		}
		clock = simulatedClock;
		testModeDays = simulatedDays;
		// The same session start as startUp(), so simulated restarts exercise the real start-up code.
		beginPluginSession();
		loadActiveCharacter();
		return true;
	}

	/** Automated runs: simulated notifications and chat go to {@code sink} (null: back to the player). */
	void setTestModeSink(Consumer<String> sink)
	{
		testModeSink = testModeDays == null ? null : sink;
	}

	/** One refresh now, on the current simulated clock. Client thread only. */
	void refreshNow()
	{
		refresh();
	}

	/** What the Account tab shows (TEST MODE label included), or null when the game's own text is left. */
	String shownLine()
	{
		return shownLine;
	}

	TrackingStatus currentStatus()
	{
		return status;
	}

	String currentTooltip()
	{
		return tooltipText;
	}

	/** A simulated chat line through the same checks as real ones; real chat is ignored while simulating. */
	void simulateGameMessage(ChatMessageType type, String name, String message)
	{
		if (testModeDays != null)
		{
			onGameMessage(type, name, message);
		}
	}

	/**
	 * Simulated plugin turn-off (same plugin object) without leaving TEST MODE: the runtime reset of
	 * {@link #shutDown()}. The caller stops refreshing until {@link #simulatePluginOn()}.
	 */
	void simulatePluginOff()
	{
		if (testModeDays != null)
		{
			restoreLine();
			membershipWidget.reset();
			clearRuntimeState();
		}
	}

	/** Simulated turn-on of the same plugin object while logged in: the session start of {@link #startUp()}. */
	void simulatePluginOn()
	{
		if (testModeDays != null)
		{
			beginPluginSession();
			loadActiveCharacter();
		}
	}

	/** Simulated logout and login on the same character: a new, unsettled session. */
	void simulateRelog()
	{
		if (testModeDays != null)
		{
			markInterrupted("LOGIN");
			startFreshSession("LOGIN");
		}
	}

	/** Deletes the simulated data of the logged-in character. Real data is never touched. */
	void clearTestModeData()
	{
		if (testModeDays == null || activeProfileKey == null)
		{
			return;
		}
		for (String key : AccountMembershipStore.INTERNAL_KEYS)
		{
			store.set(activeProfileKey, key, null);
		}
		for (String key : INPUT_KEYS)
		{
			store.set(activeProfileKey, key, null); // simulated mode and manual inputs, if a scenario set them
		}
		startFreshSession("TEST_MODE_START");
	}

	private void startFreshSession(String context)
	{
		interrupted = false;
		lastInterruption = context;
		sessionStart = nowSeconds();
		loadActiveCharacter();
	}

	/** Restores the real data source, store and clock (no reload). */
	private void leaveTestMode()
	{
		if (testModeDays == null)
		{
			return;
		}
		restoreLine();
		testModeDays = null;
		testModeSink = null;
		store = realStore;
		clock = realClock;
		realStore = null;
		realClock = null;
	}

	private void chat(String message)
	{
		if (testModeDays != null && testModeSink != null)
		{
			testModeSink.accept("chat: " + message);
			return;
		}
		if (client.getGameState() == GameState.LOGGED_IN)
		{
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", CHAT_PREFIX + message, null);
		}
	}

	private void clearRuntimeState()
	{
		activeProfileKey = null;
		mode = TrackingMode.AUTOMATIC;
		expiry = null;
		manualWarnings = null;
		lastKnownDays = -1;
		currentDays = -1;
		lastDayChangeAt = 0;
		smart = new SmartTracker();
		autoPeriodStart = 0;
		expiredAt = 0;
		inactiveAt = 0;
		inactiveThisSession = false;
		pendingAt = 0;
		pendingDays = 0;
		lastRedemptionMessageAt = 0;
		autoWarnings = null;
		smartUnreadable = false;
		setStatus(null);
	}

	private long nowSeconds()
	{
		return clock.instant().getEpochSecond();
	}

	private static int parseInt(String value, int fallback)
	{
		try
		{
			return value == null ? fallback : Integer.parseInt(value);
		}
		catch (NumberFormatException e)
		{
			return fallback;
		}
	}

	private static long parseLong(String value)
	{
		try
		{
			return value == null ? 0 : Long.parseLong(value);
		}
		catch (NumberFormatException e)
		{
			return 0;
		}
	}
}
