package de.markusfisch.android.pielauncher.graphics;

public class LiquidGlassOptions {
	public static final int MODE_REFRACT = 0;
	public static final int MODE_FROSTED = 1;
	public static final int MODE_OFF = 2;

	public static final int BACKDROP_GLOW = 0;
	public static final int BACKDROP_IMAGE = 1;
	public static final int BACKDROP_WALLPAPER = 2;

	public float rimWidth = 38f;
	public float bend = 1.4f;
	public float dispersion = 0.22f;
	public float zoom = 1.06f;
	public float highlight = 0.9f;
	public float maxDpr = 1.5f;
	public int mode = MODE_REFRACT;
	public int backdropMode = BACKDROP_WALLPAPER;
	public float dimAmount = 0f;
	public boolean reducedMotion = false;

	public LiquidGlassOptions() {
	}

	public LiquidGlassOptions(LiquidGlassOptions other) {
		set(other);
	}

	public void set(LiquidGlassOptions other) {
		if (other == null) {
			return;
		}
		rimWidth = other.rimWidth;
		bend = other.bend;
		dispersion = other.dispersion;
		zoom = other.zoom;
		highlight = other.highlight;
		maxDpr = other.maxDpr;
		mode = other.mode;
		backdropMode = other.backdropMode;
		dimAmount = other.dimAmount;
		reducedMotion = other.reducedMotion;
	}
}
