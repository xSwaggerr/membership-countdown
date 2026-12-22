package com.membershipcountdown;

import com.google.inject.Guice;
import com.google.inject.Injector;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import net.runelite.api.Client;
import net.runelite.api.FontTypeFace;
import net.runelite.api.GameState;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.Notifier;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.RuneScapeProfileChanged;
import net.runelite.client.ui.overlay.tooltip.TooltipManager;
import org.junit.Before;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Drives the real plugin headlessly with mocked RuneLite services: an in-memory ConfigManager that
 * posts ConfigChanged synchronously like the real one, a client thread that runs tasks immediately,
 * a fake varp 1780 the test controls, a fake Account-tab text widget and a controllable clock.
 * Nothing here touches a real client, game variable or server.
 */
abstract class PluginTestHarness
{
	static final String A = "rsprofile.aaaa";
	static final String B = "rsprofile.bbbb";
	static final String G = MembershipCountdownConfig.GROUP;
	static final String NATIVE = "Membership: 14 days left";
	/** 14 days ahead, so Manual-mode validation agrees with the game's 14 days. */
	static final String MANUAL_DATE = LocalDate.now(ZoneId.of("Europe/London")).plusDays(14).toString();

	final Map<String, String> config = new HashMap<>();
	Client client;
	ConfigManager configManager;
	Notifier notifier;
	Injector injector;
	MembershipCountdownPlugin plugin;
	AdjustableClock clock;
	String widgetText = NATIVE;
	/** Every text the plugin set on the Account tab line, in order (also brief ones). */
	final java.util.List<String> widgetHistory = new java.util.ArrayList<>();
	GameState gameState = GameState.LOGIN_SCREEN;
	String rsProfile;
	int gameDays = 14;
	// Native Account-tab geometry of billing_text (interface 109 dump): y=3, height=22, line spacing 18,
	// 190 px wide; the Open Store button starts 23 px below the top of the same layer.
	int widgetY = 3;
	int widgetHeight = 22;
	int widgetLineHeight = 18;
	int widgetWidth = 190;
	int storeButtonY = 23;
	/** Font used for width checks; null means "cannot measure" (everything fits). */
	FontTypeFace font;

	/** Simple fixed-width font: every character is {@code pixels} wide. */
	static FontTypeFace fixedWidthFont(int pixels)
	{
		FontTypeFace f = mock(FontTypeFace.class);
		when(f.getTextWidth(anyString())).thenAnswer(i -> ((String) i.getArgument(0)).length() * pixels);
		return f;
	}

	private boolean flag(String key, boolean fallback)
	{
		String value = config.get(G + "." + key);
		return value == null ? fallback : Boolean.parseBoolean(value);
	}

	/** Time the clock starts from; the real clock unless a test needs exact, repeatable times. */
	Clock baseClock()
	{
		return Clock.systemUTC();
	}

	@Before
	public void setUpHarness()
	{
		clock = new AdjustableClock(baseClock(), 0);
		client = mock(Client.class);
		when(client.getGameState()).thenAnswer(i -> gameState);
		when(client.getVarpValue(VarPlayerID.ACCOUNT_CREDIT)).thenAnswer(i -> gameDays);
		Widget widget = mock(Widget.class);
		when(widget.getText()).thenAnswer(i -> widgetText);
		when(widget.setText(anyString())).thenAnswer(i ->
		{
			widgetText = i.getArgument(0);
			widgetHistory.add(widgetText);
			return widget;
		});
		when(widget.getId()).thenReturn(InterfaceID.Account.BILLING_TEXT);
		when(widget.getParentId()).thenReturn(InterfaceID.Account.BILLING);
		when(widget.getFont()).thenAnswer(i -> font);
		when(widget.getWidth()).thenAnswer(i -> widgetWidth);
		when(widget.getOriginalY()).thenAnswer(i -> widgetY);
		when(widget.getOriginalHeight()).thenAnswer(i -> widgetHeight);
		when(widget.getLineHeight()).thenAnswer(i -> widgetLineHeight);
		when(widget.setOriginalY(anyInt())).thenAnswer(i ->
		{
			widgetY = i.getArgument(0);
			return widget;
		});
		when(widget.setOriginalHeight(anyInt())).thenAnswer(i ->
		{
			widgetHeight = i.getArgument(0);
			return widget;
		});
		when(widget.setLineHeight(anyInt())).thenAnswer(i ->
		{
			widgetLineHeight = i.getArgument(0);
			return widget;
		});
		when(client.getWidget(InterfaceID.Account.BILLING_TEXT)).thenReturn(widget);
		Widget storeButton = mock(Widget.class);
		when(storeButton.getParentId()).thenReturn(InterfaceID.Account.BILLING);
		when(storeButton.getRelativeY()).thenAnswer(i -> storeButtonY);
		when(client.getWidget(InterfaceID.Account.STORE_BUTTON)).thenReturn(storeButton);

		configManager = mock(ConfigManager.class);
		when(configManager.getRSProfileKey()).thenAnswer(i -> rsProfile);
		when(configManager.getConfiguration(anyString(), anyString()))
			.thenAnswer(i -> config.get(i.getArgument(0) + "." + i.getArgument(1)));
		when(configManager.getConfiguration(anyString(), anyString(), anyString()))
			.thenAnswer(i -> config.get(i.getArgument(1) + "." + i.getArgument(0) + "." + i.getArgument(2)));
		doAnswer(i -> write(null, i.getArgument(0), i.getArgument(1), i.getArgument(2)))
			.when(configManager).setConfiguration(anyString(), anyString(), anyString());
		doAnswer(i -> write(null, i.getArgument(0), i.getArgument(1), null))
			.when(configManager).unsetConfiguration(anyString(), anyString());
		doAnswer(i -> write(i.getArgument(1), i.getArgument(0), i.getArgument(2), i.getArgument(3)))
			.when(configManager).setConfiguration(anyString(), anyString(), anyString(), anyString());
		doAnswer(i -> write(i.getArgument(1), i.getArgument(0), i.getArgument(2), null))
			.when(configManager).unsetConfiguration(anyString(), anyString(), anyString());

		ClientThread clientThread = mock(ClientThread.class);
		doAnswer(i -> run(i.getArgument(0))).when(clientThread).invoke(any(Runnable.class));
		doAnswer(i -> run(i.getArgument(0))).when(clientThread).invokeLater(any(Runnable.class));

		notifier = mock(Notifier.class);
		// Defaults, except display settings a test changed through the (fake) settings panel.
		MembershipCountdownConfig pluginConfig = new MembershipCountdownConfig()
		{
			@Override
			public boolean showSeconds()
			{
				return flag("showSeconds", true);
			}

			@Override
			public boolean showSmartSeconds()
			{
				return flag("showSmartSeconds", false);
			}

			@Override
			public boolean warningsEnabled()
			{
				return flag("warningsEnabled", true);
			}

			@Override
			public boolean notifyExtension()
			{
				return flag("notifyExtension", true);
			}

			@Override
			public boolean notifyLikelyExpired()
			{
				return flag("notifyLikelyExpired", true);
			}

			@Override
			public boolean notifyPluginUpdate()
			{
				return flag("notifyPluginUpdate", true);
			}

			@Override
			public boolean validateMembership()
			{
				return flag("validateMembership", true);
			}

			@Override
			public boolean showEstimate()
			{
				return flag("showEstimate", true);
			}

			@Override
			public boolean notifyOutdated()
			{
				return flag("notifyOutdated", true);
			}

			@Override
			public boolean notifyThreeDays()
			{
				return flag("notifyThreeDays", true);
			}

			@Override
			public boolean notifyTwentyFourHours()
			{
				return flag("notifyTwentyFourHours", true);
			}

			@Override
			public boolean notifyOneHour()
			{
				return flag("notifyOneHour", true);
			}

			@Override
			public boolean dynamicColors()
			{
				return flag("dynamicColors", true);
			}

			@Override
			public MembershipLayout membershipLayout()
			{
				String value = config.get(G + ".membershipLayout");
				return value == null ? MembershipLayout.SINGLE_LINE : MembershipLayout.valueOf(value);
			}
		};
		injector = Guice.createInjector(binder ->
		{
			binder.bind(Client.class).toInstance(client);
			binder.bind(ConfigManager.class).toInstance(configManager);
			binder.bind(ClientThread.class).toInstance(clientThread);
			binder.bind(MembershipCountdownConfig.class).toInstance(pluginConfig);
			binder.bind(Notifier.class).toInstance(notifier);
			binder.bind(TooltipManager.class).toInstance(mock(TooltipManager.class));
		});
		startPlugin();
	}

	private void startPlugin()
	{
		plugin = newPluginObject();
		plugin.startUp();
	}

	/** True while a settings change comes from the user (RuneLite: the Swing thread of the config panel). */
	boolean userEditing;
	/** The Swing event being dispatched: a new one for each user action. */
	Object swingEvent;
	/** Pages the plugin asked RuneLite's LinkBrowser to open (no browser is started in tests). */
	final java.util.List<String> openedLinks = new java.util.ArrayList<>();
	/** Tasks posted with SwingUtilities.invokeLater; they run after the user action's Swing event ends. */
	final java.util.ArrayDeque<Runnable> swingQueue = new java.util.ArrayDeque<>();

	/** The Swing thread finishes the current event and runs what was posted for later. */
	void runSwingQueue()
	{
		while (!swingQueue.isEmpty())
		{
			swingQueue.poll().run();
		}
	}

	/** A new plugin object as RuneLite creates it at client start, not yet started. */
	MembershipCountdownPlugin newPluginObject()
	{
		MembershipCountdownPlugin p = injector.getInstance(MembershipCountdownPlugin.class);
		p.clock = clock;
		p.wallMillis = () -> executionWallMillis;
		p.monoNanos = () -> executionMonoNanos;
		p.userEditThread = () -> userEditing;
		p.swingDispatch = () -> userEditing ? swingEvent : null;
		p.swingLater = swingQueue::add;
		p.linkBrowser = openedLinks::add;
		p.localZone = () -> java.time.ZoneOffset.UTC; // tooltip times independent of the machine's time zone
		return p;
	}

	/**
	 * Real execution time as the plugin's observation-gap check reads it (V1.3.1). {@link #advance} leaves it
	 * alone: there the plugin keeps running and watching while game time passes. Only the helpers below that
	 * model the computer sleeping or the system clock jumping move it.
	 */
	long executionWallMillis = 1_000_000_000L;
	long executionMonoNanos;

	/**
	 * The computer sleeps (or the process is paused) for {@code duration}: no refreshes or events, the wall
	 * clock jumps. {@code monotonicIncludesSleep}: whether System.nanoTime counted the sleep (platform-dependent).
	 */
	void suspendComputer(Duration duration, boolean monotonicIncludesSleep)
	{
		clock.advance(duration);
		executionWallMillis += duration.toMillis();
		if (monotonicIncludesSleep)
		{
			executionMonoNanos += duration.toNanos();
		}
	}

	void suspendComputer(Duration duration)
	{
		suspendComputer(duration, false);
	}

	/** The system clock is set forward or back by {@code duration} while the plugin keeps running. */
	void adjustSystemClock(Duration duration)
	{
		clock.advance(duration);
		executionWallMillis += duration.toMillis();
	}

	/** Server ticks reaching a connected client, each followed by a refresh tick (the harness clock counts whole seconds). */
	void serverTicks(int ticks)
	{
		for (int i = 0; i < ticks; i++)
		{
			if (pluginEnabled)
			{
				plugin.onGameTick(new net.runelite.api.events.GameTick());
			}
			advance(Duration.ofSeconds(1));
		}
	}

	/** RuneLite killed or crashed: no shutDown, then a fresh plugin instance on the same stored settings. */
	void killAndRestart()
	{
		startPlugin();
		plugin.scheduleRefresh();
	}

	/** RuneLite restart: a fresh plugin instance on the same stored settings. */
	void restartPlugin()
	{
		plugin.shutDown();
		startPlugin();
		plugin.scheduleRefresh();
	}

	/** False while the plugin is turned off: RuneLite then delivers no events or scheduled ticks to it. */
	boolean pluginEnabled = true;

	/** Turns the plugin off in the settings (RuneLite keeps the same plugin object). */
	void disablePlugin()
	{
		plugin.shutDown();
		pluginEnabled = false;
	}

	/** Turns the same plugin object back on, as RuneLite does. */
	void enablePlugin()
	{
		pluginEnabled = true;
		plugin.startUp();
		plugin.scheduleRefresh();
	}

	/**
	 * Simulated client restart with the plugin turned off: a new plugin object that is not started, and
	 * the login screen. Only in-memory config is modelled (saved immediately), not RuneLite's disk saves.
	 */
	void restartClientWithPluginDisabled()
	{
		if (pluginEnabled)
		{
			plugin.shutDown();
		}
		plugin = newPluginObject();
		pluginEnabled = false;
		gameState = GameState.LOGIN_SCREEN;
		widgetText = NATIVE;
	}

	/** RuneLite learns the character's profile key late and announces it. */
	void profileKeyArrives(String profile)
	{
		String previous = rsProfile;
		rsProfile = profile;
		if (pluginEnabled)
		{
			plugin.onRuneScapeProfileChanged(new RuneScapeProfileChanged(previous, profile));
		}
	}

	/**
	 * When true, client-thread tasks wait in {@link #clientThreadQueue} until {@link #runClientThread()},
	 * as they do in RuneLite when queued from another thread (e.g. RuneLite's executor during a profile
	 * switch). By default they run at once, which matches calls made on the client thread itself.
	 */
	boolean deferClientThread;
	final java.util.ArrayDeque<Runnable> clientThreadQueue = new java.util.ArrayDeque<>();

	private Object run(Runnable task)
	{
		if (deferClientThread)
		{
			clientThreadQueue.add(task);
		}
		else
		{
			onClientThread(task);
		}
		return null;
	}

	/** Client-thread work is never a user edit, even when it runs in the middle of a simulated Swing action. */
	private void onClientThread(Runnable task)
	{
		boolean wasEditing = userEditing;
		userEditing = false;
		try
		{
			task.run();
		}
		finally
		{
			userEditing = wasEditing;
		}
	}

	/** Runs the queued client-thread tasks in order (including any they queue). */
	void runClientThread()
	{
		while (!clientThreadQueue.isEmpty())
		{
			onClientThread(clientThreadQueue.poll());
		}
	}

	/** In-memory ConfigManager write that posts ConfigChanged synchronously, as RuneLite does. */
	private Object write(String profile, String group, String key, String value)
	{
		String fullKey = (profile == null ? "" : profile + ".") + group + "." + key;
		String old = value == null ? config.remove(fullKey) : config.put(fullKey, value);
		ConfigChanged event = new ConfigChanged();
		event.setGroup(group);
		event.setProfile(profile);
		event.setKey(key);
		event.setOldValue(old);
		event.setNewValue(value);
		if (pluginEnabled)
		{
			plugin.onConfigChanged(event);
		}
		return null;
	}

	void saveFor(String profile, String key, String value)
	{
		config.put(profile + "." + G + "." + key, value);
	}

	String savedFor(String profile, String key)
	{
		return config.get(profile + "." + G + "." + key);
	}

	void saveManualExpiration(String profile)
	{
		saveFor(profile, MembershipCountdownConfig.EXPIRY_DATE_KEY, MANUAL_DATE);
		saveFor(profile, MembershipCountdownConfig.EXPIRY_TIME_KEY, "18:00:00");
		saveFor(profile, MembershipCountdownConfig.TIME_ZONE_KEY, "Europe/London");
	}

	void login(String profile)
	{
		rsProfile = profile;
		setGameState(GameState.LOGGED_IN);
		if (pluginEnabled)
		{
			plugin.scheduleRefresh();
		}
	}

	void logout()
	{
		setGameState(GameState.LOGIN_SCREEN);
	}

	/** World hop: HOPPING, then LOGGED_IN on the same character. */
	void hop()
	{
		setGameState(GameState.HOPPING);
		setGameState(GameState.LOGGED_IN);
	}

	void setGameState(GameState state)
	{
		gameState = state;
		if (!pluginEnabled)
		{
			return;
		}
		GameStateChanged event = new GameStateChanged();
		event.setGameState(state);
		plugin.onGameStateChanged(event);
	}

	/** One-second refresh ticks, as RuneLite's scheduler runs them in any game state. */
	void refreshTicks(int seconds)
	{
		for (int i = 0; i < seconds; i++)
		{
			advance(Duration.ofSeconds(1));
		}
	}

	/**
	 * World hop as the real client does it (seen in a client log): HOPPING while the old world's value is
	 * still readable, LOADING after the client cleared its variables to 0, LOGGED_IN, and the new world's
	 * value a little later. Refresh ticks keep running throughout.
	 */
	void realisticHop(int hoppingSeconds, int loadingSeconds, int delaySeconds, int newDays)
	{
		setGameState(GameState.HOPPING);
		refreshTicks(hoppingSeconds);
		setGameState(GameState.LOADING);
		serverSetsDays(0);
		refreshTicks(loadingSeconds);
		setGameState(GameState.LOGGED_IN);
		refreshTicks(delaySeconds);
		serverSetsDays(newDays);
	}

	/** Connection lost and back: the value may read 0 meanwhile; refresh ticks keep running. */
	void connectionLostAndBack(int lostSeconds, int newDays)
	{
		setGameState(GameState.CONNECTION_LOST);
		serverSetsDays(0);
		refreshTicks(lostSeconds);
		setGameState(GameState.LOGGED_IN);
		refreshTicks(2);
		serverSetsDays(newDays);
	}

	/**
	 * RuneLite config profile switch ({@code ConfigManager.switchProfile}): from RuneLite's executor (not
	 * the Swing thread), a ConfigChanged for every panel value that differs, then ProfileChanged.
	 */
	void switchRuneLiteProfile(Map<String, String> newPanelValues)
	{
		java.util.Set<String> keys = new java.util.HashSet<>(newPanelValues.keySet());
		for (String k : config.keySet())
		{
			if (k.startsWith(G + "."))
			{
				keys.add(k.substring(G.length() + 1));
			}
		}
		for (String key : keys)
		{
			String old = config.get(G + "." + key);
			String value = newPanelValues.get(key);
			if (!java.util.Objects.equals(old, value))
			{
				write(null, G, key, value);
			}
		}
		if (pluginEnabled)
		{
			plugin.onProfileChanged(new net.runelite.client.events.ProfileChanged());
		}
	}

	/** Another character's saved value changes (an rsprofile-scoped ConfigChanged). */
	void otherCharacterValueChanges(String profile, String key, String value)
	{
		write(profile, G, key, value);
	}

	/** The server changes varp 1780 and the client posts VarbitChanged; then one refresh tick. */
	void serverSetsDays(int days)
	{
		gameDays = days;
		if (!pluginEnabled)
		{
			return;
		}
		VarbitChanged event = new VarbitChanged();
		event.setVarpId(VarPlayerID.ACCOUNT_CREDIT);
		plugin.onVarbitChanged(event);
		plugin.scheduleRefresh();
	}

	/** Time passes, then one refresh tick. */
	void advance(Duration duration)
	{
		clock.advance(duration);
		if (pluginEnabled)
		{
			plugin.scheduleRefresh();
		}
	}

	/** What the settings panel does when the user picks another value. */
	void userSelects(String key, String value)
	{
		swingEvent = new Object();
		userEditing = true;
		try
		{
			write(null, G, key, value);
		}
		finally
		{
			userEditing = false;
		}
		runSwingQueue();
	}

	/**
	 * RuneLite's general Reset button after "Yes" ({@code ConfigPanel}, client 1.13.x): on the Swing thread
	 * and in one event dispatch, {@code ConfigManager.setDefaultConfiguration(config, true)} writes every
	 * setting whose panel value differs from its default (an empty default removes the value), each posting
	 * ConfigChanged at once, then calls {@code Plugin.resetConfiguration()}.
	 *
	 * @param clientThreadBetweenWrites run queued client-thread tasks after every write, as the client thread
	 *                                  may do while the Swing thread is still posting the reset's changes
	 */
	void generalReset(boolean clientThreadBetweenWrites)
	{
		generalReset(clientThreadBetweenWrites, false);
	}

	/**
	 * @param swingTasksBetweenWrites also run tasks posted for later on the Swing thread after every write, as if
	 *                                another handler pumped Swing events during the Reset (exercises the fallback)
	 */
	void generalReset(boolean clientThreadBetweenWrites, boolean swingTasksBetweenWrites)
	{
		swingEvent = new Object();
		userEditing = true;
		try
		{
			for (java.lang.reflect.Method m : MembershipCountdownConfig.class.getDeclaredMethods())
			{
				net.runelite.client.config.ConfigItem item = m.getAnnotation(net.runelite.client.config.ConfigItem.class);
				if (item == null)
				{
					continue;
				}
				Object def = configDefault(m);
				String defaultValue = def instanceof Enum ? ((Enum<?>) def).name() : String.valueOf(def);
				String current = config.get(G + "." + item.keyName());
				if (java.util.Objects.equals(current, defaultValue)
					|| (com.google.common.base.Strings.isNullOrEmpty(current) && defaultValue.isEmpty()))
				{
					continue;
				}
				write(null, G, item.keyName(), defaultValue.isEmpty() ? null : defaultValue);
				if (swingTasksBetweenWrites)
				{
					runSwingQueue();
				}
				if (clientThreadBetweenWrites)
				{
					runClientThread();
				}
			}
			if (pluginEnabled)
			{
				plugin.resetConfiguration();
			}
		}
		finally
		{
			userEditing = false;
		}
		runSwingQueue();
	}

	static Object configDefault(java.lang.reflect.Method m)
	{
		try
		{
			Class<MembershipCountdownConfig> c = MembershipCountdownConfig.class;
			return java.lang.invoke.MethodHandles.privateLookupIn(c, java.lang.invoke.MethodHandles.lookup())
				.unreflectSpecial(m, c).invoke(new MembershipCountdownConfig() { });
		}
		catch (Throwable e)
		{
			throw new AssertionError(e);
		}
	}

	String panel(String key)
	{
		return config.get(G + "." + key);
	}

	/** Every saved real per-character value (RuneScape-profile keys, not TEST MODE data) of {@code profile}. */
	Map<String, String> characterData(String profile)
	{
		Map<String, String> data = new java.util.TreeMap<>();
		config.forEach((k, v) ->
		{
			if (k.startsWith(profile + "." + G + "."))
			{
				data.put(k, v);
			}
		});
		return data;
	}

	boolean showsManualCountdown()
	{
		return widgetText.matches("Membership: (<col=[0-9a-f]+>)?\\d+d \\d+h \\d+m \\d+s.*");
	}
}
