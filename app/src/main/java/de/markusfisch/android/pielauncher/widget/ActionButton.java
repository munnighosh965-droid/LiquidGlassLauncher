package de.markusfisch.android.pielauncher.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.util.AttributeSet;
import android.widget.ImageView;

import de.markusfisch.android.pielauncher.app.PieLauncherApp;
import de.markusfisch.android.pielauncher.graphics.LiquidGlassOptions;
import de.markusfisch.android.pielauncher.graphics.Ripple;
import de.markusfisch.android.pielauncher.preference.Preferences;

public class ActionButton extends ImageView {
	private final Ripple ripple = Ripple.newPressRipple();
	private final Path clipPath = new Path();

	private Preferences prefs;

	public ActionButton(Context context) {
		super(context);
		init(context);
	}

	public ActionButton(Context context, AttributeSet attrs) {
		super(context, attrs);
		init(context);
	}

	public ActionButton(Context context, AttributeSet attrs, int defStyleAttr) {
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
			float cx = getWidth() * 0.5f;
			float cy = getHeight() * 0.5f;
			float r = Math.max(1f, Math.min(cx, cy) - 4f * dp);
			clipPath.reset();
			clipPath.addCircle(cx, cy, r, Path.Direction.CW);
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
