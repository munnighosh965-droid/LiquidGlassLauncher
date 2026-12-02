package de.markusfisch.android.pielauncher.widget;

import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

import java.util.List;

import de.markusfisch.android.pielauncher.R;
import de.markusfisch.android.pielauncher.graphics.LiquidGlassOptions;

public final class LiquidGlassUI {
	private LiquidGlassUI() {
	}

	public static LiquidGlassLayout.BoundsResolver createToolbarResolver(
			final float extraTopPaddingDp,
			final float horizontalMarginDp,
			final float cornerRadiusDp) {
		return (target, root, outRect, outRadiusPx) -> {
			int w = target.getWidth();
			int h = target.getHeight();
			if (w <= 0 || h <= 0) {
				return false;
			}
			float dp = root.getResources().getDisplayMetrics().density;
			int[] rootLoc = new int[2];
			int[] targetLoc = new int[2];
			root.getLocationInWindow(rootLoc);
			target.getLocationInWindow(targetLoc);

			float relLeft = targetLoc[0] - rootLoc[0];
			float relTop = targetLoc[1] - rootLoc[1];
			float padTop = target.getPaddingTop();
			float topInset = Math.max(4f * dp, padTop - extraTopPaddingDp * dp);
			float left = relLeft + horizontalMarginDp * dp;
			float top = relTop + topInset;
			float right = relLeft + w - horizontalMarginDp * dp;
			float bottom = relTop + h - 4f * dp;
			if (right <= left || bottom <= top) {
				return false;
			}
			outRect.set(left, top, right, bottom);
			outRadiusPx[0] = Math.min(cornerRadiusDp * dp, outRect.height() * 0.5f);
			return true;
		};
	}

	public static LiquidGlassLayout.BoundsResolver createCenteredCardResolver(
			final float widthDp,
			final float heightDp,
			final float cornerRadiusDp) {
		return (target, root, outRect, outRadiusPx) -> {
			int w = target.getWidth();
			int h = target.getHeight();
			if (w <= 0 || h <= 0) {
				return false;
			}
			float dp = root.getResources().getDisplayMetrics().density;
			int[] rootLoc = new int[2];
			int[] targetLoc = new int[2];
			root.getLocationInWindow(rootLoc);
			target.getLocationInWindow(targetLoc);
			float cx = (targetLoc[0] - rootLoc[0]) + w * 0.5f;
			float cy = (targetLoc[1] - rootLoc[1]) + h * 0.5f;
			float hw = Math.min(w * 0.45f, widthDp * dp * 0.5f);
			float hh = Math.min(h * 0.45f, heightDp * dp * 0.5f);
			outRect.set(cx - hw, cy - hh, cx + hw, cy + hh);
			outRadiusPx[0] = Math.min(cornerRadiusDp * dp, Math.min(hw, hh));
			return true;
		};
	}

	public static void collectVisibleChildCards(
			LiquidGlassLayout root,
			ViewGroup container,
			List<LiquidGlassLayout.GlassShape> out,
			int maxToAdd,
			float insetXDp,
			float insetYDp,
			float cornerRadiusDp) {
		if (root == null || container == null || out.size() >= LiquidGlassLayout.MAX_SHAPES) {
			return;
		}
		int rootH = root.getHeight();
		int rootW = root.getWidth();
		if (rootH <= 0 || rootW <= 0) {
			return;
		}
		float dp = root.getResources().getDisplayMetrics().density;
		float insetX = insetXDp * dp;
		float insetY = insetYDp * dp;
		float radius = cornerRadiusDp * dp;
		int[] rootLoc = new int[2];
		int[] childLoc = new int[2];
		root.getLocationInWindow(rootLoc);

		int added = 0;
		int count = container.getChildCount();
		for (int i = 0; i < count &&
				added < maxToAdd &&
				out.size() < LiquidGlassLayout.MAX_SHAPES; ++i) {
			View child = container.getChildAt(i);
			if (child == null || child.getVisibility() != View.VISIBLE) {
				continue;
			}
			int cw = child.getWidth();
			int ch = child.getHeight();
			if (cw <= 0 || ch <= 0) {
				continue;
			}
			child.getLocationInWindow(childLoc);
			float left = (childLoc[0] - rootLoc[0]) + insetX;
			float top = (childLoc[1] - rootLoc[1]) + insetY;
			float right = left + cw - insetX * 2f;
			float bottom = top + ch - insetY * 2f;
			if (bottom <= 0f || top >= rootH || right <= left || bottom <= top) {
				continue;
			}
			float alpha = Build.VERSION.SDK_INT >= Build.VERSION_CODES.HONEYCOMB
					? child.getAlpha() : 1f;
			if (alpha <= 0.01f) {
				continue;
			}
			LiquidGlassLayout.GlassShape shape = root.obtainShape();
			shape.set(left, top, right, bottom, radius, alpha, false);
			out.add(shape);
			++added;
		}
	}

	@SuppressWarnings("deprecation")
	public static void setViewTransparentForGlass(View view, boolean transparent) {
		setViewBackgroundForGlass(view, transparent, Color.TRANSPARENT);
	}

	@SuppressWarnings("deprecation")
	public static void setViewBackgroundForGlass(
			View view,
			boolean glassActive,
			int glassColor) {
		if (view == null) {
			return;
		}
		if (view.getTag(R.id.liquid_glass_orig_bg) == null) {
			Drawable orig = view.getBackground();
			if (orig != null) {
				view.setTag(R.id.liquid_glass_orig_bg, orig);
			}
		}
		if (glassActive) {
			view.setBackgroundColor(glassColor);
		} else {
			Object tag = view.getTag(R.id.liquid_glass_orig_bg);
			if (tag instanceof Drawable) {
				if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
					view.setBackground((Drawable) tag);
				} else {
					view.setBackgroundDrawable((Drawable) tag);
				}
			}
		}
	}

	public static void applyBackdropDim(LiquidGlassLayout root, float dimAmount) {
		if (root == null) {
			return;
		}
		LiquidGlassOptions opts = root.getOptions();
		de.markusfisch.android.pielauncher.preference.Preferences prefs =
				de.markusfisch.android.pielauncher.app.PieLauncherApp.getPrefs(
						root.getContext());
		opts.mode = prefs.getLiquidGlassMode();
		opts.backdropMode = prefs.getLiquidGlassBackdrop();
		opts.reducedMotion = prefs.isReducedMotion();
		opts.dimAmount = dimAmount;
		root.getController().set(opts);
	}
}
