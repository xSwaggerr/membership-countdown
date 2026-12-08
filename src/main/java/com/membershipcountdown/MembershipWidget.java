package com.membershipcountdown;

import java.util.function.Consumer;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.FontTypeFace;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.util.Text;

/**
 * Owns the native membership text widget in the Account tab. Edits that widget's text, so font,
 * alignment, shadow and base (orange) color stay as the game set them; warning colors are applied
 * with &lt;col&gt; tags around the time only. The two-line layout additionally moves and resizes this
 * one widget within the space above the Open Store button, and puts its native geometry back
 * whenever the plugin stops changing it.
 * All methods must be called on the client thread.
 */
@Slf4j
class MembershipWidget
{
	private final Client client;

	/** The text widget showing the membership line, or null if not found yet. */
	private Widget widget;
	/** Latest text the game itself put in the widget; what restore() writes back. */
	private String nativeText;
	/** Text this plugin last wrote, or null when the widget shows native text. */
	private String writtenText;
	private String desiredLine;
	private String fallbackLine;
	private boolean desiredTwoLines;
	/** Native y / height / line spacing of the widget while the two-line geometry is applied, else null. */
	private int[] nativeGeometry;
	private boolean twoLineFallbackLogged;
	/** Plugin-provided debug logger (only logs when debug logging is enabled). */
	private Consumer<String> debugLog = message -> log.debug(message);

	@Inject
	MembershipWidget(Client client)
	{
		this.client = client;
	}

	void setDebugLog(Consumer<String> debugLog)
	{
		this.debugLog = debugLog;
	}

	/** Drops all cached widget state, e.g. after the Account interface reloads or the character changes. */
	void reset()
	{
		widget = null;
		nativeText = null;
		writtenText = null;
		desiredLine = null;
		fallbackLine = null;
		desiredTwoLines = false;
		nativeGeometry = null; // a rebuilt interface comes with its own native geometry
	}

	/** Single-line layout; see {@link #show(String, String, boolean)}. */
	void show(String line, String fallback)
	{
		show(line, fallback, false);
	}

	/**
	 * Shows {@code line} in place of the native membership line, or {@code fallback} if
	 * {@code line} is too wide for the widget. With {@code twoLines}, the label and the time go on
	 * separate lines when there is room; otherwise the single-line versions are used. Restores the
	 * native text if nothing fits.
	 */
	void show(String line, String fallback, boolean twoLines)
	{
		desiredLine = line;
		fallbackLine = fallback;
		desiredTwoLines = twoLines;
		Widget w = locate();
		if (w == null)
		{
			return;
		}

		int twoLineHeight = twoLines ? twoLineHeight(w) : -1;
		String chosen = null;
		for (String candidate : twoLineHeight > 0
			? new String[]{MembershipLayout.split(line), MembershipLayout.split(fallback), line, fallback}
			: new String[]{line, fallback})
		{
			if (fits(w, candidate))
			{
				chosen = candidate;
				break;
			}
		}
		if (chosen == null)
		{
			restore();
			return;
		}
		if (chosen.contains(MembershipLayout.LINE_BREAK))
		{
			applyTwoLineGeometry(w, twoLineHeight);
		}
		else
		{
			if (twoLines && !twoLineFallbackLogged)
			{
				debugLog.accept("Two-line layout does not fit here; showing a single line");
			}
			restoreGeometry();
		}
		twoLineFallbackLogged = twoLines && !chosen.contains(MembershipLayout.LINE_BREAK);

		String text = MembershipText.replace(nativeText, chosen);
		if (!text.equals(w.getText()))
		{
			w.setText(text);
		}
		writtenText = text;
	}

	/** Puts the game's own text and layout back if this plugin changed them. */
	void restore()
	{
		desiredLine = null;
		fallbackLine = null;
		desiredTwoLines = false;
		restoreGeometry();
		if (widget != null && writtenText != null && nativeText != null && writtenText.equals(widget.getText()))
		{
			widget.setText(nativeText);
		}
		writtenText = null;
	}

	/**
	 * Line spacing for two lines, from the live layout: the text may use the space from the top of
	 * its parent layer down to the Open Store button, so it never overlaps the button or reaches above
	 * the layer (where the Account heading is). -1 when that cannot be determined or is too cramped.
	 */
	private int twoLineHeight(Widget w)
	{
		Widget store = client.getWidget(InterfaceID.Account.STORE_BUTTON);
		if (store == null || store.getParentId() != w.getParentId())
		{
			return -1;
		}
		int nativeLineHeight = nativeGeometry != null ? nativeGeometry[2] : w.getLineHeight();
		return MembershipLayout.twoLineHeight(store.getRelativeY(), nativeLineHeight);
	}

	/** Moves the text box to the top of its layer, as tall as the space above the store button. */
	private void applyTwoLineGeometry(Widget w, int lineHeight)
	{
		if (nativeGeometry == null)
		{
			nativeGeometry = new int[]{w.getOriginalY(), w.getOriginalHeight(), w.getLineHeight()};
		}
		int height = 2 * lineHeight; // never taller than the space above the store button
		if (w.getOriginalY() != 0 || w.getOriginalHeight() != height || w.getLineHeight() != lineHeight)
		{
			w.setOriginalY(0);
			w.setOriginalHeight(height);
			w.setLineHeight(lineHeight);
			w.revalidate();
			debugLog.accept("Two-line layout applied (line spacing " + lineHeight + " px, height " + height + " px)");
		}
	}

	private void restoreGeometry()
	{
		if (nativeGeometry == null || widget == null)
		{
			nativeGeometry = null;
			return;
		}
		widget.setOriginalY(nativeGeometry[0]);
		widget.setOriginalHeight(nativeGeometry[1]);
		widget.setLineHeight(nativeGeometry[2]);
		widget.revalidate();
		nativeGeometry = null;
	}

	/** Cheap check after any client script: re-applies the countdown if a game script rewrote the text. */
	void onScriptFinished()
	{
		if (widget == null || desiredLine == null)
		{
			return;
		}
		String text = widget.getText();
		if (text != null && !text.equals(writtenText) && MembershipText.isNative(text))
		{
			nativeText = text;
			writtenText = null;
			show(desiredLine, fallbackLine, desiredTwoLines);
		}
	}

	private Widget locate()
	{
		if (widget != null)
		{
			String text = widget.getText();
			if (text != null && writtenText != null && text.equals(writtenText))
			{
				return widget;
			}
			if (MembershipText.isNative(text))
			{
				nativeText = text;
				writtenText = null;
				return widget;
			}
			// The widget no longer shows membership text (interface rebuilt); search again.
			widget = null;
			nativeText = null;
			writtenText = null;
		}

		// Verified: the game writes the membership line into Account.BILLING_TEXT (component 109:31).
		Widget found = client.getWidget(InterfaceID.Account.BILLING_TEXT);
		if (found == null)
		{
			// Fallback in case a game update moves the line within the Account interface.
			Widget content = client.getWidget(InterfaceID.Account.CONTENT);
			found = content == null ? null : search(content, 0);
		}
		else if (!MembershipText.isNative(found.getText()))
		{
			found = null; // "Membership: None" or not filled in yet: nothing to replace
		}
		if (found != null)
		{
			widget = found;
			nativeText = found.getText();
			debugLog.accept("Membership text widget found (component " + (found.getId() >>> 16) + ":" + (found.getId() & 0xFFFF) + ")");
		}
		return found;
	}

	/** The membership text widget if it is currently on screen, for the status tooltip. */
	Widget visibleWidget()
	{
		Widget w = client.getWidget(InterfaceID.Account.BILLING_TEXT);
		return w == null || w.isHidden() ? null : w;
	}

	private static Widget search(Widget parent, int depth)
	{
		if (parent == null || depth > 8)
		{
			return null;
		}
		if (MembershipText.isNative(parent.getText()))
		{
			return parent;
		}
		for (Widget[] children : new Widget[][]{parent.getStaticChildren(), parent.getDynamicChildren(), parent.getNestedChildren()})
		{
			if (children == null)
			{
				continue;
			}
			for (Widget child : children)
			{
				Widget found = search(child, depth + 1);
				if (found != null)
				{
					return found;
				}
			}
		}
		return null;
	}

	private static boolean fits(Widget w, String line)
	{
		if (line == null)
		{
			return false;
		}
		FontTypeFace font = w.getFont();
		int width = w.getWidth();
		if (font == null || width <= 0)
		{
			return true; // cannot measure, so assume it fits
		}
		for (String part : line.split(MembershipLayout.LINE_BREAK))
		{
			if (font.getTextWidth(Text.removeTags(part)) > width)
			{
				return false;
			}
		}
		return true;
	}
}
