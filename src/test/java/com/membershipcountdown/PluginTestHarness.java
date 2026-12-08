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
		plugin = injector.getInstance(MembershipCountdownPlugin.class);
		plugin.clock = clock;
		plugin.startUp();
	}

	/** RuneLite restart: a fresh plugin instance on the same stored settings. */
	void restartPlugin()
	{
		plugin.shutDown();
		startPlugin();
		plugin.scheduleRefresh();
	}

	private Object run(Runnable task)
	{
		task.run();
		return null;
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
		plugin.onConfigChanged(event);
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
		plugin.scheduleRefresh();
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

	private void setGameState(GameState state)
	{
		gameState = state;
		GameStateChanged event = new GameStateChanged();
		event.setGameState(state);
		plugin.onGameStateChanged(event);
	}

	/** The server changes varp 1780 and the client posts VarbitChanged; then one refresh tick. */
	void serverSetsDays(int days)
	{
		gameDays = days;
		VarbitChanged event = new VarbitChanged();
		event.setVarpId(VarPlayerID.ACCOUNT_CREDIT);
		plugin.onVarbitChanged(event);
		plugin.scheduleRefresh();
	}

	/** Time passes, then one refresh tick. */
	void advance(Duration duration)
	{
		clock.advance(duration);
		plugin.scheduleRefresh();
	}

	/** What the settings panel does when the user picks another value. */
	void userSelects(String key, String value)
	{
		write(null, G, key, value);
	}

	boolean showsManualCountdown()
	{
		return widgetText.matches("Membership: (<col=[0-9a-f]+>)?\\d+d \\d+h \\d+m \\d+s.*");
	}
}
