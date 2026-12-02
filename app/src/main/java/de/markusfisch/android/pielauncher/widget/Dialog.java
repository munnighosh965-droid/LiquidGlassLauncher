package de.markusfisch.android.pielauncher.widget;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.Window;

import de.markusfisch.android.pielauncher.R;
import de.markusfisch.android.pielauncher.app.PieLauncherApp;
import de.markusfisch.android.pielauncher.graphics.BackgroundBlur;
import de.markusfisch.android.pielauncher.graphics.LiquidGlassCardDrawable;
import de.markusfisch.android.pielauncher.preference.Preferences;

public class Dialog {
	public static AlertDialog.Builder newDialog(Context context) {
		Preferences prefs = PieLauncherApp.getPrefs(context);
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.HONEYCOMB) {
			return new AlertDialog.Builder(context);
		}
		if (prefs.useLightDialogs()) {
			return new AlertDialog.Builder(context, R.style.LightDialog);
		}
		if (LiquidGlassLayout.findIn(context) != null &&
				prefs.getLiquidGlassMode() !=
						de.markusfisch.android.pielauncher.graphics.LiquidGlassOptions.MODE_OFF) {
			return new GlassAlertDialogBuilder(context);
		}
		return new AlertDialog.Builder(context);
	}

	@SuppressLint("UseRequiresApi")
	@TargetApi(Build.VERSION_CODES.HONEYCOMB)
	private static final class GlassAlertDialogBuilder extends AlertDialog.Builder {
		private final Context hostContext;

		private GlassAlertDialogBuilder(Context context) {
			super(context);
			this.hostContext = context;
		}

		@Override
		public AlertDialog show() {
			AlertDialog dialog = super.show();
			applyGlassStyling(hostContext, dialog);
			return dialog;
		}
	}

	private static void applyGlassStyling(Context context, AlertDialog dialog) {
		if (dialog == null) {
			return;
		}
		Window window = dialog.getWindow();
		if (window == null) {
			return;
		}

		final LiquidGlassLayout host = LiquidGlassLayout.findIn(context);
		final float density = context.getResources().getDisplayMetrics().density;
		final float radiusPx = 22f * density;
		final boolean hostAgslRefracting = host != null && host.isAgslRefractingActive();
		final boolean hostAnyRefracting = host != null && host.isRefractingActive();

		window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.ICE_CREAM_SANDWICH) {
			window.setDimAmount(hostAgslRefracting ? 0.24f : 0.45f);
		}
		if (!hostAgslRefracting) {
			BackgroundBlur.setBlurRadius(window, 48);
		}

		View panel = resolveDialogPanel(context, dialog);
		if (panel == null) {
			return;
		}

		if (hostAnyRefracting) {
			// Light readability glaze only; real SDF refraction + rim + shadow come from host.
			panel.setBackgroundColor(0x14080c14);
		} else {
			LiquidGlassCardDrawable fallback = new LiquidGlassCardDrawable(
					radiusPx, density, false, 0f, 0f, true);
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
				panel.setBackground(fallback);
			} else {
				//noinspection deprecation
				panel.setBackgroundDrawable(fallback);
			}
		}

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			clipPanelRounded(panel, radiusPx);
		}

		if (host == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.HONEYCOMB_MR1) {
			return;
		}

		final View decor = window.getDecorView();
		final int[] loc = new int[2];
		final RectF screenRect = new RectF();
		final ViewTreeObserver.OnPreDrawListener preDrawListener = () -> {
			int w = panel.getWidth();
			int h = panel.getHeight();
			if (w > 0 && h > 0) {
				panel.getLocationOnScreen(loc);
				screenRect.set(loc[0], loc[1], loc[0] + w, loc[1] + h);
				host.setModalDialogGlass(screenRect, radiusPx);
			}
			return true;
		};

		panel.getViewTreeObserver().addOnPreDrawListener(preDrawListener);
		decor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
			@Override
			public void onViewAttachedToWindow(View v) {
			}

			@Override
			public void onViewDetachedFromWindow(View v) {
				if (panel.getViewTreeObserver().isAlive()) {
					panel.getViewTreeObserver().removeOnPreDrawListener(preDrawListener);
				}
				host.clearModalDialogGlass();
				v.removeOnAttachStateChangeListener(this);
			}
		});
	}

	private static View resolveDialogPanel(Context context, AlertDialog dialog) {
		int parentPanelId = context.getResources().getIdentifier(
				"parentPanel", "id", "android");
		if (parentPanelId != 0) {
			View v = dialog.findViewById(parentPanelId);
			if (v != null) {
				return v;
			}
		}
		return dialog.findViewById(android.R.id.content);
	}

	@SuppressLint("UseRequiresApi")
	@TargetApi(Build.VERSION_CODES.LOLLIPOP)
	private static void clipPanelRounded(View panel, final float radiusPx) {
		panel.setOutlineProvider(new ViewOutlineProvider() {
			@Override
			public void getOutline(View view, Outline outline) {
				outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
			}
		});
		panel.setClipToOutline(true);
	}
}
