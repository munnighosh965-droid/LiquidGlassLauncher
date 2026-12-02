package de.markusfisch.android.pielauncher.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.widget.TextView;

import de.markusfisch.android.pielauncher.app.PieLauncherApp;
import de.markusfisch.android.pielauncher.graphics.LiquidGlassOptions;
import de.markusfisch.android.pielauncher.graphics.Ripple;
import de.markusfisch.android.pielauncher.preference.Preferences;

public class PreferenceView extends TextView {
	private final Ripple ripple = Ripple.newPressRipple();
	private final Path clipPath = new Path();
	private final RectF clipRect = new RectF();

	private Preferences prefs;

	public PreferenceView(Context context) {
		super(context);
		init(context);
	}

	public PreferenceView(Context context, AttributeSet attrs) {
		super(context, attrs);
		init(context);
	}

	public PreferenceView(Context context, AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		init(context);
	}

	@Override
	protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		boolean glass = prefs != null &&
				prefs.getLiquidGlassMode() != LiquidGlassOptions.MODE_OFF;
		if (glass) {
			float dp = getResources().getDisplayMetrics().density;
			float ix = 10f * dp;
			float iy = 3f * dp;
			float r = 16f * dp;
			clipRect.set(ix, iy, getWidth() - ix, getHeight() - iy);
			clipPath.reset();
			clipPath.addRoundRect(clipRect, r, r, Path.Direction.CW);
			canvas.save();
			canvas.clipPath(clipPath);
		}
		if (ripple.draw(canvas, prefs)) {
			invalidate();
		}
		if (glass) {
			canvas.restore();
		}
	}

	private void init(Context context) {
		prefs = PieLauncherApp.getPrefs(context);
		setOnTouchListener(ripple.getOnTouchListener());
	}
}
