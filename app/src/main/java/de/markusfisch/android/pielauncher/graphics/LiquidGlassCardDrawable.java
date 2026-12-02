package de.markusfisch.android.pielauncher.graphics;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Fallback frosted glass surface matching:
 * rgba(255, 255, 255, 8%) fill + 1px inner highlight + soft drop shadow.
 */
public class LiquidGlassCardDrawable extends Drawable {
	private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final RectF boundsF = new RectF();
	private final RectF strokeRect = new RectF();
	private final RectF shadowRect = new RectF();

	private float cornerRadiusPx;
	private float shadowOffsetY;
	private float insetX;
	private float insetY;
	private boolean circle;
	private int alpha = 255;

	public LiquidGlassCardDrawable(float cornerRadiusPx, float density) {
		this(cornerRadiusPx, density, false, 0f, 0f, false);
	}

	public LiquidGlassCardDrawable(
			float cornerRadiusPx,
			float density,
			boolean circle,
			float insetX,
			float insetY,
			boolean darkScrim) {
		this.cornerRadiusPx = cornerRadiusPx;
		this.circle = circle;
		this.insetX = insetX;
		this.insetY = insetY;
		this.shadowOffsetY = 4f * density;

		fillPaint.setStyle(Paint.Style.FILL);
		// rgba(255, 255, 255, 0.08) = 0x14ffffff (with optional subtle dark scrim for readability).
		fillPaint.setColor(darkScrim ? 0x38080c14 : 0x14ffffff);

		borderPaint.setStyle(Paint.Style.STROKE);
		borderPaint.setStrokeWidth(Math.max(1f, density * 0.5f));

		shadowPaint.setStyle(Paint.Style.FILL);
		shadowPaint.setColor(0x28000000);
	}

	public void setCornerRadiusPx(float cornerRadiusPx) {
		if (this.cornerRadiusPx != cornerRadiusPx) {
			this.cornerRadiusPx = cornerRadiusPx;
			invalidateSelf();
		}
	}

	public void setCircle(boolean circle) {
		if (this.circle != circle) {
			this.circle = circle;
			invalidateSelf();
		}
	}

	@Override
	protected void onBoundsChange(Rect bounds) {
		super.onBoundsChange(bounds);
		boundsF.set(
				bounds.left + insetX,
				bounds.top + insetY,
				bounds.right - insetX,
				bounds.bottom - insetY);
		float halfStroke = borderPaint.getStrokeWidth() * 0.5f;
		strokeRect.set(
				boundsF.left + halfStroke,
				boundsF.top + halfStroke,
				boundsF.right - halfStroke,
				boundsF.bottom - halfStroke);
		shadowRect.set(boundsF);
		shadowRect.offset(0f, shadowOffsetY);

		if (boundsF.height() > 0f) {
			borderPaint.setShader(new LinearGradient(
					boundsF.left, boundsF.top,
					boundsF.left, boundsF.bottom,
					new int[]{0x58ffffff, 0x1effffff, 0x32ffffff},
					new float[]{0f, 0.55f, 1f},
					Shader.TileMode.CLAMP));
		}
	}

	@Override
	public void draw(Canvas canvas) {
		if (boundsF.width() <= 0f || boundsF.height() <= 0f) {
			return;
		}
		float r = circle
				? Math.min(boundsF.width(), boundsF.height()) * 0.5f
				: Math.min(cornerRadiusPx, Math.min(boundsF.width(), boundsF.height()) * 0.5f);

		shadowPaint.setAlpha(Math.round(0x28 * (alpha / 255f)));
		canvas.drawRoundRect(shadowRect, r, r, shadowPaint);

		fillPaint.setAlpha(Math.round(((fillPaint.getColor() >>> 24) & 0xff) * (alpha / 255f)));
		canvas.drawRoundRect(boundsF, r, r, fillPaint);

		borderPaint.setAlpha(alpha);
		canvas.drawRoundRect(strokeRect, r, r, borderPaint);
	}

	@Override
	public void setAlpha(int alpha) {
		this.alpha = alpha;
		invalidateSelf();
	}

	@Override
	public void setColorFilter(ColorFilter colorFilter) {
		fillPaint.setColorFilter(colorFilter);
		borderPaint.setColorFilter(colorFilter);
		invalidateSelf();
	}

	@Override
	@SuppressWarnings("deprecation")
	public int getOpacity() {
		return PixelFormat.TRANSLUCENT;
	}
}
