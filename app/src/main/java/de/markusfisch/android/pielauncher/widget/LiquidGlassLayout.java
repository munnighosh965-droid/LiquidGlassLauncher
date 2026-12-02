package de.markusfisch.android.pielauncher.widget;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.pielauncher.R;
import de.markusfisch.android.pielauncher.app.PieLauncherApp;
import de.markusfisch.android.pielauncher.graphics.LiquidGlassBackdropStore;
import de.markusfisch.android.pielauncher.graphics.LiquidGlassCardDrawable;
import de.markusfisch.android.pielauncher.graphics.LiquidGlassController;
import de.markusfisch.android.pielauncher.graphics.LiquidGlassOptions;
import de.markusfisch.android.pielauncher.graphics.LiquidGlassShaders;
import de.markusfisch.android.pielauncher.preference.Preferences;

public class LiquidGlassLayout extends FrameLayout
		implements LiquidGlassController, LiquidGlassBackdropStore.Listener {
	public static final int MAX_SHAPES = 12;
	public static final int LAYER_BASE = 0;
	public static final int LAYER_OVERLAY = 1;

	public interface BoundsResolver {
		boolean resolveBounds(View target, View root, RectF outRect, float[] outRadiusPx);
	}

	public interface ShapeProvider {
		void collectShapes(List<GlassShape> out);
	}

	public interface ForegroundDrawer {
		void drawGlassForeground(Canvas canvas);
	}

	public static final class GlassShape {
		public final RectF rect = new RectF();
		public float cornerRadiusPx;
		public float alpha = 1f;
		public boolean circle = false;

		public void set(float left, float top, float right, float bottom,
				float cornerRadiusPx, float alpha, boolean circle) {
			rect.set(left, top, right, bottom);
			this.cornerRadiusPx = cornerRadiusPx;
			this.alpha = alpha;
			this.circle = circle;
		}
	}

	private static final class RegisteredTarget {
		final View view;
		final float cornerRadiusDp;
		final boolean circle;
		final int layer;
		final BoundsResolver boundsResolver;

		RegisteredTarget(
				View view,
				float cornerRadiusDp,
				boolean circle,
				int layer,
				BoundsResolver boundsResolver) {
			this.view = view;
			this.cornerRadiusDp = cornerRadiusDp;
			this.circle = circle;
			this.layer = layer;
			this.boundsResolver = boundsResolver;
		}
	}

	private final LiquidGlassOptions options = new LiquidGlassOptions();
	private final ArrayList<RegisteredTarget> targets = new ArrayList<>();
	private final ArrayList<ShapeProvider> baseProviders = new ArrayList<>();
	private final ArrayList<ShapeProvider> overlayProviders = new ArrayList<>();
	private final ArrayList<ForegroundDrawer> foregroundDrawers = new ArrayList<>();
	private final ArrayList<GlassShape> baseShapes = new ArrayList<>();
	private final ArrayList<GlassShape> overlayShapes = new ArrayList<>();
	private final ArrayList<GlassShape> modalShapes = new ArrayList<>();
	private final ArrayList<GlassShape> combinedShapes = new ArrayList<>();
	private final ArrayList<GlassShape> shapePool = new ArrayList<>();
	private int poolIndex = 0;

	private final float[] uRx = new float[MAX_SHAPES];
	private final float[] uRy = new float[MAX_SHAPES];
	private final float[] uRw = new float[MAX_SHAPES];
	private final float[] uRh = new float[MAX_SHAPES];
	private final float[] uRr = new float[MAX_SHAPES];
	private final float[] uAlpha = new float[MAX_SHAPES];
	private final float[] tmpRadius = new float[1];
	private final int[] tmpLocA = new int[2];
	private final int[] tmpLocB = new int[2];
	private final RectF tmpRectF = new RectF();
	private final Matrix imageMatrix = new Matrix();
	private final Paint imagePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
	private final Paint glowPaint = new Paint();
	private final Paint dimPaint = new Paint();
	private final Path frostedClipPath = new Path();
	private final LiquidGlassCardDrawable fallbackDrawable;
	private final float density;

	private final RectF modalScreenRect = new RectF();
	private float modalCornerRadiusPx = 0f;
	private boolean hasModalDialog = false;

	private boolean refractBackdropOnlyForBase = false;
	private boolean attached = false;
	private boolean windowVisible = true;
	private boolean aggregatedVisible = true;
	private boolean destroyed = false;
	private boolean frameScheduled = false;
	private boolean agslFailed = false;

	private float pointerX = -1f;
	private float pointerY = -1f;
	private long startTimeMs = SystemClock.uptimeMillis();
	private float lastGlowTimeSec = -1f;
	private int lastGlowW = -1;
	private int lastGlowH = -1;
	private float lastGlowDim = -1f;

	private LiquidGlassGLView glView;
	private RenderNode glowNode;
	private RenderNode backdropNode;
	private RenderNode baseSceneNode;
	private RenderNode pass1GlassNode;
	private RenderNode overlayGlassNode;
	private RenderNode stageNode;
	private RenderNode modalGlassNode;
	private RenderNode frostedBlurNode;
	private RuntimeShader glowShader;
	private RuntimeShader glassShader;
	private RenderEffect frostedEffect;
	private Choreographer.FrameCallback frameCallback;
	private Runnable legacyFrameRunnable;

	public static LiquidGlassLayout findIn(Context context) {
		while (context instanceof ContextWrapper) {
			if (context instanceof Activity) {
				View v = ((Activity) context).findViewById(R.id.liquid_glass_root);
				return v instanceof LiquidGlassLayout ? (LiquidGlassLayout) v : null;
			}
			context = ((ContextWrapper) context).getBaseContext();
		}
		return null;
	}

	public LiquidGlassLayout(Context context) {
		this(context, null);
	}

	public LiquidGlassLayout(Context context, AttributeSet attrs) {
		this(context, attrs, 0);
	}

	public LiquidGlassLayout(Context context, AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		density = context.getResources().getDisplayMetrics().density;
		fallbackDrawable = new LiquidGlassCardDrawable(
				20f * density, density, false, 0f, 0f, false);
		setWillNotDraw(false);
		initBackends();
		syncFromPreferences();
	}

	public LiquidGlassController getController() {
		return this;
	}

	public LiquidGlassOptions getOptions() {
		return new LiquidGlassOptions(options);
	}

	public void setRefractBackdropOnlyForBase(boolean backdropOnly) {
		if (refractBackdropOnlyForBase != backdropOnly) {
			refractBackdropOnlyForBase = backdropOnly;
			invalidate();
		}
	}

	public boolean isGlassActive() {
		return !destroyed && options.mode != LiquidGlassOptions.MODE_OFF;
	}

	public boolean hasOpaqueBackdrop() {
		return isGlassActive() &&
				options.backdropMode != LiquidGlassOptions.BACKDROP_WALLPAPER;
	}

	public boolean isRefractingActive() {
		return isGlassActive() &&
				options.mode == LiquidGlassOptions.MODE_REFRACT &&
				(canUseAgsl() || (canUseGles() &&
						options.backdropMode != LiquidGlassOptions.BACKDROP_WALLPAPER));
	}

	public boolean isAgslRefractingActive() {
		return isGlassActive() &&
				options.mode == LiquidGlassOptions.MODE_REFRACT &&
				canUseAgsl();
	}

	public void registerGlassView(View view, float cornerRadiusDp, boolean circle) {
		registerGlassView(view, cornerRadiusDp, circle, LAYER_BASE, null);
	}

	public void registerGlassView(
			View view,
			float cornerRadiusDp,
			boolean circle,
			int layer,
			BoundsResolver resolver) {
		if (view == null) {
			return;
		}
		for (int i = 0; i < targets.size(); ++i) {
			if (targets.get(i).view == view) {
				targets.remove(i);
				break;
			}
		}
		targets.add(new RegisteredTarget(view, cornerRadiusDp, circle, layer, resolver));
		applyTargetBackgroundState(view);
		invalidate();
	}

	public void unregisterGlassView(View view) {
		if (view == null) {
			return;
		}
		for (int i = targets.size() - 1; i >= 0; --i) {
			if (targets.get(i).view == view) {
				restoreTargetBackground(view);
				targets.remove(i);
			}
		}
		invalidate();
	}

	public void addShapeProvider(ShapeProvider provider, int layer) {
		if (provider == null) {
			return;
		}
		List<ShapeProvider> list = layer == LAYER_OVERLAY ? overlayProviders : baseProviders;
		if (!list.contains(provider)) {
			list.add(provider);
		}
	}

	public void addForegroundDrawer(ForegroundDrawer drawer) {
		if (drawer != null && !foregroundDrawers.contains(drawer)) {
			foregroundDrawers.add(drawer);
		}
	}

	public void setModalDialogGlass(RectF screenRect, float cornerRadiusPx) {
		if (screenRect == null || screenRect.isEmpty()) {
			clearModalDialogGlass();
			return;
		}
		if (!hasModalDialog ||
				!modalScreenRect.equals(screenRect) ||
				modalCornerRadiusPx != cornerRadiusPx) {
			modalScreenRect.set(screenRect);
			modalCornerRadiusPx = cornerRadiusPx;
			hasModalDialog = true;
			invalidate();
		}
	}

	public void clearModalDialogGlass() {
		if (hasModalDialog) {
			hasModalDialog = false;
			modalScreenRect.setEmpty();
			invalidate();
		}
	}

	public void syncFromPreferences() {
		Preferences prefs = PieLauncherApp.getPrefs(getContext());
		LiquidGlassOptions next = new LiquidGlassOptions(options);
		next.mode = prefs.getLiquidGlassMode();
		next.backdropMode = prefs.getLiquidGlassBackdrop();
		next.reducedMotion = prefs.isReducedMotion();
		set(next);
	}

	@Override
	public void set(LiquidGlassOptions newOptions) {
		if (newOptions != null) {
			options.set(newOptions);
		}
		updateBackendStates();
		applyAllTargetBackgroundStates();
		refresh();
	}

	@Override
	public void refresh() {
		if (destroyed) {
			return;
		}
		lastGlowTimeSec = -1f;
		if (glView != null && glView.getVisibility() == View.VISIBLE) {
			glView.requestRender();
		}
		invalidate();
		updateAnimationSchedule();
	}

	@Override
	public void destroy() {
		destroyed = true;
		stopAnimationSchedule();
		LiquidGlassBackdropStore.removeListener(this);
		for (int i = 0; i < targets.size(); ++i) {
			restoreTargetBackground(targets.get(i).view);
		}
		targets.clear();
		baseProviders.clear();
		overlayProviders.clear();
		foregroundDrawers.clear();
		if (glView != null) {
			glView.destroy();
			removeView(glView);
			glView = null;
		}
		discardRenderNodes();
	}

	@Override
	public void onBackdropImageChanged() {
		refresh();
	}

	@Override
	public boolean dispatchTouchEvent(MotionEvent ev) {
		if (ev != null && isGlassActive()) {
			int action = ev.getActionMasked();
			if (action == MotionEvent.ACTION_DOWN ||
					action == MotionEvent.ACTION_MOVE ||
					action == MotionEvent.ACTION_HOVER_MOVE) {
				float nx = ev.getX();
				float ny = ev.getY();
				if (Math.abs(nx - pointerX) > 1f || Math.abs(ny - pointerY) > 1f) {
					pointerX = nx;
					pointerY = ny;
					if (glView != null && glView.getVisibility() == View.VISIBLE) {
						glView.setPointer(pointerX, pointerY);
					}
					invalidate();
				}
			}
		}
		return super.dispatchTouchEvent(ev);
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		attached = true;
		windowVisible = getWindowVisibility() == View.VISIBLE;
		LiquidGlassBackdropStore.addListener(this);
		syncFromPreferences();
		if (options.backdropMode == LiquidGlassOptions.BACKDROP_IMAGE) {
			LiquidGlassBackdropStore.getBitmap(getContext());
		}
		updateAnimationSchedule();
	}

	@Override
	protected void onDetachedFromWindow() {
		attached = false;
		stopAnimationSchedule();
		LiquidGlassBackdropStore.removeListener(this);
		if (glView != null) {
			glView.setHostVisible(false);
		}
		super.onDetachedFromWindow();
	}

	@Override
	protected void onWindowVisibilityChanged(int visibility) {
		super.onWindowVisibilityChanged(visibility);
		windowVisible = visibility == View.VISIBLE;
		updateVisibilityState();
	}

	@Override
	protected void onVisibilityChanged(View changedView, int visibility) {
		super.onVisibilityChanged(changedView, visibility);
		updateVisibilityState();
	}

	@Override
	@SuppressLint("UseRequiresApi")
	@TargetApi(Build.VERSION_CODES.N)
	public void onVisibilityAggregated(boolean isVisible) {
		super.onVisibilityAggregated(isVisible);
		aggregatedVisible = isVisible;
		updateVisibilityState();
	}

	@Override
	@SuppressLint("UseRequiresApi")
	@TargetApi(Build.VERSION_CODES.O)
	public void onDescendantInvalidated(View child, View target) {
		super.onDescendantInvalidated(child, target);
		if (isGlassActive() && child != glView) {
			invalidate();
		}
	}

	@Override
	@SuppressWarnings("deprecation")
	public android.view.ViewParent invalidateChildInParent(
			int[] location,
			Rect dirty) {
		if (isGlassActive()) {
			invalidate();
		}
		return super.invalidateChildInParent(location, dirty);
	}

	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh) {
		super.onSizeChanged(w, h, oldw, oldh);
		lastGlowW = -1;
		lastGlowH = -1;
	}

	@Override
	protected void dispatchDraw(Canvas canvas) {
		if (!isGlassActive() || destroyed) {
			super.dispatchDraw(canvas);
			return;
		}

		int w = getWidth();
		int h = getHeight();
		if (w <= 0 || h <= 0) {
			super.dispatchDraw(canvas);
			return;
		}

		if (pointerX < 0f || pointerY < 0f) {
			pointerX = w * 0.28f;
			pointerY = h * 0.18f;
		}

		collectAllShapes();

		if (canUseAgsl() && canvas.isHardwareAccelerated()) {
			dispatchDrawAgslApi33(canvas, w, h);
			return;
		}

		dispatchDrawLegacyOrFallback(canvas, w, h);
	}

	@SuppressLint("UseRequiresApi")
	@TargetApi(Build.VERSION_CODES.TIRAMISU)
	private void dispatchDrawAgslApi33(Canvas canvas, int w, int h) {
		boolean useRefraction = options.mode == LiquidGlassOptions.MODE_REFRACT;
		boolean opaqueBackdrop = hasOpaqueBackdrop();
		boolean needModalStage = hasModalDialog && !modalShapes.isEmpty();

		try {
			if (!refractBackdropOnlyForBase) {
				baseSceneNode.setPosition(0, 0, w, h);
				Canvas sceneCanvas = baseSceneNode.beginRecording();
				drawBackdropToCanvas(sceneCanvas, w, h);
				drawChildGroup(sceneCanvas, false);
				baseSceneNode.endRecording();

				RenderNode pass1Out = baseSceneNode;
				if (!baseShapes.isEmpty()) {
					if (useRefraction) {
						applyLiquidGlassShader(
								pass1GlassNode, baseSceneNode,
								0, 0, w, h,
								baseShapes, opaqueBackdrop);
					} else {
						pass1GlassNode.setRenderEffect(null);
						pass1GlassNode.setPosition(0, 0, w, h);
						Canvas fc = pass1GlassNode.beginRecording();
						fc.drawRenderNode(baseSceneNode);
						drawFrostedCards(fc, baseSceneNode, baseShapes, w, h);
						pass1GlassNode.endRecording();
					}
					pass1Out = pass1GlassNode;
				}

				Canvas stageCanvas = canvas;
				if (needModalStage) {
					stageNode.setPosition(0, 0, w, h);
					stageCanvas = stageNode.beginRecording();
				}

				stageCanvas.drawRenderNode(pass1Out);
				if (!overlayShapes.isEmpty()) {
					if (useRefraction) {
						drawLocalizedGlassOverlay(
								stageCanvas, pass1Out, overlayGlassNode,
								overlayShapes, w, h, opaqueBackdrop);
					} else {
						drawFrostedCards(stageCanvas, pass1Out, overlayShapes, w, h);
					}
				}

				drawForegroundDrawers(stageCanvas);
				drawChildGroup(stageCanvas, true);

				if (needModalStage) {
					stageNode.endRecording();
					drawModalStage(canvas, stageNode, w, h, useRefraction, opaqueBackdrop);
				}
				return;
			}

			// Dual-pass for screens where list/scroll cards refract Backdrop AND floating
			// overlays (Toolbar / Progress / Modal) refract the scrolling cards + Backdrop.
			backdropNode.setPosition(0, 0, w, h);
			Canvas bdCanvas = backdropNode.beginRecording();
			drawBackdropToCanvas(bdCanvas, w, h);
			backdropNode.endRecording();

			baseSceneNode.setPosition(0, 0, w, h);
			Canvas sceneCanvas = baseSceneNode.beginRecording();
			if (!baseShapes.isEmpty() && useRefraction && opaqueBackdrop) {
				applyLiquidGlassShader(
						pass1GlassNode, backdropNode,
						0, 0, w, h,
						baseShapes, true);
				sceneCanvas.drawRenderNode(pass1GlassNode);
			} else {
				sceneCanvas.drawRenderNode(backdropNode);
				if (!baseShapes.isEmpty()) {
					drawFrostedCards(sceneCanvas, null, baseShapes, w, h);
				}
			}
			drawChildGroup(sceneCanvas, false);
			baseSceneNode.endRecording();

			Canvas stageCanvas = canvas;
			if (needModalStage) {
				stageNode.setPosition(0, 0, w, h);
				stageCanvas = stageNode.beginRecording();
			}

			stageCanvas.drawRenderNode(baseSceneNode);
			if (!overlayShapes.isEmpty()) {
				if (useRefraction) {
					drawLocalizedGlassOverlay(
							stageCanvas, baseSceneNode, overlayGlassNode,
							overlayShapes, w, h, opaqueBackdrop);
				} else {
					drawFrostedCards(stageCanvas, baseSceneNode, overlayShapes, w, h);
				}
			}
			drawForegroundDrawers(stageCanvas);
			drawChildGroup(stageCanvas, true);

			if (needModalStage) {
				stageNode.endRecording();
				drawModalStage(canvas, stageNode, w, h, useRefraction, opaqueBackdrop);
			}
		} catch (Throwable t) {
			agslFailed = true;
			updateBackendStates();
			dispatchDrawLegacyOrFallback(canvas, w, h);
		}
	}

	@SuppressLint("UseRequiresApi")
	@TargetApi(Build.VERSION_CODES.TIRAMISU)
	private void drawModalStage(
			Canvas canvas,
			RenderNode stage,
			int w,
			int h,
			boolean useRefraction,
			boolean opaqueBackdrop) {
		canvas.drawRenderNode(stage);
		if (useRefraction) {
			drawLocalizedGlassOverlay(
					canvas, stage, modalGlassNode,
					modalShapes, w, h, opaqueBackdrop);
		} else {
			drawFrostedCards(canvas, stage, modalShapes, w, h);
		}
	}

	@SuppressLint("UseRequiresApi")
	@TargetApi(Build.VERSION_CODES.TIRAMISU)
	private void drawLocalizedGlassOverlay(
			Canvas canvas,
			RenderNode sourceNode,
			RenderNode targetNode,
			List<GlassShape> shapes,
			int fullW,
			int fullH,
			boolean opaqueBackdrop) {
		if (shapes.isEmpty()) {
			return;
		}
		float minL = Float.MAX_VALUE;
		float minT = Float.MAX_VALUE;
		float maxR = -Float.MAX_VALUE;
		float maxB = -Float.MAX_VALUE;
		for (int i = 0, n = Math.min(MAX_SHAPES, shapes.size()); i < n; ++i) {
			GlassShape s = shapes.get(i);
			minL = Math.min(minL, s.rect.left);
			minT = Math.min(minT, s.rect.top);
			maxR = Math.max(maxR, s.rect.right);
			maxB = Math.max(maxB, s.rect.bottom);
		}
		int margin = Math.round(
				options.rimWidth * density * options.bend * (1f + options.dispersion) +
						24f * density);
		int left = Math.max(0, (int) Math.floor(minL) - margin);
		int top = Math.max(0, (int) Math.floor(minT) - margin);
		int right = Math.min(fullW, (int) Math.ceil(maxR) + margin);
		int bottom = Math.min(fullH, (int) Math.ceil(maxB) + margin);
		if (right <= left || bottom <= top) {
			return;
		}

		applyLiquidGlassShader(
				targetNode, sourceNode,
				left, top, right, bottom,
				shapes, opaqueBackdrop);
		canvas.drawRenderNode(targetNode);
	}

	@SuppressLint("UseRequiresApi")
	@TargetApi(Build.VERSION_CODES.TIRAMISU)
	private void applyLiquidGlassShader(
			RenderNode targetNode,
			RenderNode sourceNode,
			int left,
			int top,
			int right,
			int bottom,
			List<GlassShape> shapes,
			boolean opaqueBackdrop) {
		int subW = right - left;
		int subH = bottom - top;
		targetNode.setPosition(left, top, right, bottom);
		Canvas c = targetNode.beginRecording();
		if (left != 0 || top != 0) {
			c.translate(-left, -top);
		}
		c.drawRenderNode(sourceNode);
		targetNode.endRecording();

		int count = Math.min(MAX_SHAPES, shapes.size());
		for (int i = 0; i < count; ++i) {
			GlassShape s = shapes.get(i);
			uRx[i] = s.rect.left - left;
			uRy[i] = s.rect.top - top;
			uRw[i] = s.rect.width();
			uRh[i] = s.rect.height();
			uRr[i] = s.circle
					? Math.min(uRw[i], uRh[i]) * 0.5f
					: s.cornerRadiusPx;
			uAlpha[i] = s.alpha;
		}
		for (int i = count; i < MAX_SHAPES; ++i) {
			uRx[i] = 0f;
			uRy[i] = 0f;
			uRw[i] = 0f;
			uRh[i] = 0f;
			uRr[i] = 0f;
			uAlpha[i] = 0f;
		}

		glassShader.setFloatUniform("uResolution", subW, subH);
		glassShader.setFloatUniform("uPointer", pointerX - left, pointerY - top);
		glassShader.setFloatUniform("uRimWidth", options.rimWidth * density);
		glassShader.setFloatUniform("uBend", options.bend);
		glassShader.setFloatUniform("uDispersion", options.dispersion);
		glassShader.setFloatUniform("uZoom", options.zoom);
		glassShader.setFloatUniform("uHighlight", options.highlight);
		glassShader.setFloatUniform("uDensity", density);
		glassShader.setIntUniform("uCount", count);
		glassShader.setIntUniform("uOpaqueBackdrop", opaqueBackdrop ? 1 : 0);
		glassShader.setFloatUniform("uRx", uRx);
		glassShader.setFloatUniform("uRy", uRy);
		glassShader.setFloatUniform("uRw", uRw);
		glassShader.setFloatUniform("uRh", uRh);
		glassShader.setFloatUniform("uRr", uRr);
		glassShader.setFloatUniform("uAlpha", uAlpha);
		targetNode.setRenderEffect(
				RenderEffect.createRuntimeShaderEffect(glassShader, "uContent"));
	}

	@SuppressLint("UseRequiresApi")
	@TargetApi(Build.VERSION_CODES.TIRAMISU)
	private void drawBackdropToCanvas(Canvas canvas, int w, int h) {
		if (options.backdropMode == LiquidGlassOptions.BACKDROP_WALLPAPER) {
			return;
		}
		if (options.backdropMode == LiquidGlassOptions.BACKDROP_IMAGE) {
			Bitmap bmp = LiquidGlassBackdropStore.getBitmap(getContext());
			if (bmp != null && !bmp.isRecycled()) {
				drawCoverBitmap(canvas, bmp, w, h, options.dimAmount);
				return;
			}
		}

		float maxDpr = Math.max(0.5f, options.maxDpr);
		float scale = density > maxDpr ? maxDpr / density : 1f;
		int gw = Math.max(1, Math.round(w * scale));
		int gh = Math.max(1, Math.round(h * scale));
		float timeSec = options.reducedMotion
				? 0f
				: (SystemClock.uptimeMillis() - startTimeMs) * 0.001f;

		if (gw != lastGlowW || gh != lastGlowH ||
				timeSec != lastGlowTimeSec || options.dimAmount != lastGlowDim) {
			lastGlowW = gw;
			lastGlowH = gh;
			lastGlowTimeSec = timeSec;
			lastGlowDim = options.dimAmount;
			glowShader.setFloatUniform("uResolution", gw, gh);
			glowShader.setFloatUniform("uTime", timeSec);
			glowShader.setFloatUniform("uDim", options.dimAmount);
			glowPaint.setShader(glowShader);
			glowNode.setPosition(0, 0, gw, gh);
			Canvas gc = glowNode.beginRecording();
			gc.drawRect(0f, 0f, gw, gh, glowPaint);
			glowNode.endRecording();
		}

		canvas.save();
		if (scale != 1f) {
			canvas.scale(w / (float) gw, h / (float) gh);
		}
		canvas.drawRenderNode(glowNode);
		canvas.restore();
	}

	private void dispatchDrawLegacyOrFallback(Canvas canvas, int w, int h) {
		boolean glesActive = glView != null &&
				glView.getVisibility() == View.VISIBLE &&
				!glView.hasFailed() &&
				options.mode == LiquidGlassOptions.MODE_REFRACT &&
				options.backdropMode != LiquidGlassOptions.BACKDROP_WALLPAPER;

		if (glesActive) {
			combinedShapes.clear();
			addUpToMax(combinedShapes, baseShapes);
			addUpToMax(combinedShapes, overlayShapes);
			addUpToMax(combinedShapes, modalShapes);
			int count = combinedShapes.size();
			for (int i = 0; i < count; ++i) {
				GlassShape s = combinedShapes.get(i);
				uRx[i] = s.rect.left;
				uRy[i] = s.rect.top;
				uRw[i] = s.rect.width();
				uRh[i] = s.rect.height();
				uRr[i] = s.circle ? Math.min(uRw[i], uRh[i]) * 0.5f : s.cornerRadiusPx;
				uAlpha[i] = s.alpha;
			}
			glView.setPointer(pointerX, pointerY);
			glView.setShapes(count, uRx, uRy, uRw, uRh, uRr, uAlpha);
		} else if (options.backdropMode == LiquidGlassOptions.BACKDROP_IMAGE) {
			Bitmap bmp = LiquidGlassBackdropStore.getBitmap(getContext());
			if (bmp != null && !bmp.isRecycled()) {
				drawCoverBitmap(canvas, bmp, w, h, options.dimAmount);
			} else {
				canvas.drawColor(0xff0b1020);
			}
		} else if (options.backdropMode == LiquidGlassOptions.BACKDROP_GLOW) {
			canvas.drawColor(0xff0d162c);
		}

		if (glesActive) {
			drawChild(canvas, glView, getDrawingTime());
		}

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
				canvas.isHardwareAccelerated() &&
				(!glesActive || !overlayShapes.isEmpty())) {
			// API 31-32 frosted blur+saturate fallback over non-GL backdrop or
			// scrolling list content beneath floating overlays (Toolbar / Modal).
			baseSceneNode.setPosition(0, 0, w, h);
			Canvas sc = baseSceneNode.beginRecording();
			drawChildGroup(sc, false);
			baseSceneNode.endRecording();
			canvas.drawRenderNode(baseSceneNode);
			if (!glesActive && !baseShapes.isEmpty() && !refractBackdropOnlyForBase) {
				drawFrostedCards(canvas, baseSceneNode, baseShapes, w, h);
			}
			if (refractBackdropOnlyForBase && !glesActive && !baseShapes.isEmpty()) {
				drawFrostedCards(canvas, null, baseShapes, w, h);
			}
			if (!overlayShapes.isEmpty()) {
				drawFrostedCards(canvas, baseSceneNode, overlayShapes, w, h);
			}
		} else {
			drawChildGroup(canvas, false);
			if (!glesActive && !baseShapes.isEmpty() && !refractBackdropOnlyForBase) {
				drawFrostedCards(canvas, null, baseShapes, w, h);
			}
			if (refractBackdropOnlyForBase && !glesActive && !baseShapes.isEmpty()) {
				drawFrostedCards(canvas, null, baseShapes, w, h);
			}
			if (!overlayShapes.isEmpty()) {
				drawFrostedCards(canvas, null, overlayShapes, w, h);
			}
		}

		drawForegroundDrawers(canvas);
		drawChildGroup(canvas, true);

		if (!modalShapes.isEmpty() && !glesActive) {
			drawFrostedCards(canvas, null, modalShapes, w, h);
		}
	}

	private void drawFrostedCards(
			Canvas canvas,
			RenderNode sourceNode,
			List<GlassShape> shapes,
			int fullW,
			int fullH) {
		for (int i = 0; i < shapes.size(); ++i) {
			GlassShape s = shapes.get(i);
			if (s.alpha <= 0.01f || s.rect.width() <= 0f || s.rect.height() <= 0f) {
				continue;
			}
			boolean isRing = !s.circle && s.cornerRadiusPx < 0f;
			float r = isRing
					? s.cornerRadiusPx
					: (s.circle
							? Math.min(s.rect.width(), s.rect.height()) * 0.5f
							: Math.min(s.cornerRadiusPx,
									Math.min(s.rect.width(), s.rect.height()) * 0.5f));

			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
					sourceNode != null &&
					frostedBlurNode != null &&
					canvas.isHardwareAccelerated()) {
				ensureFrostedBlurEffect();
				int margin = Math.round(24f * density);
				int l = Math.max(0, (int) Math.floor(s.rect.left) - margin);
				int t = Math.max(0, (int) Math.floor(s.rect.top) - margin);
				int ri = Math.min(fullW, (int) Math.ceil(s.rect.right) + margin);
				int b = Math.min(fullH, (int) Math.ceil(s.rect.bottom) + margin);
				if (ri > l && b > t) {
					frostedBlurNode.setPosition(l, t, ri, b);
					Canvas bc = frostedBlurNode.beginRecording();
					bc.translate(-l, -t);
					bc.drawRenderNode(sourceNode);
					frostedBlurNode.endRecording();
					frostedBlurNode.setRenderEffect(frostedEffect);

					frostedClipPath.reset();
					if (isRing) {
						float halfThick = -r;
						float outerR = Math.min(s.rect.width(), s.rect.height()) * 0.5f;
						float innerR = Math.max(0f, outerR - halfThick * 2f);
						float cx = s.rect.centerX();
						float cy = s.rect.centerY();
						frostedClipPath.setFillType(Path.FillType.EVEN_ODD);
						frostedClipPath.addCircle(cx, cy, outerR, Path.Direction.CW);
						if (innerR > 1f) {
							frostedClipPath.addCircle(cx, cy, innerR, Path.Direction.CCW);
						}
					} else {
						frostedClipPath.setFillType(Path.FillType.WINDING);
						frostedClipPath.addRoundRect(s.rect, r, r, Path.Direction.CW);
					}
					canvas.save();
					canvas.clipPath(frostedClipPath);
					canvas.drawRenderNode(frostedBlurNode);
					canvas.restore();
				}
			}

			fallbackDrawable.setCircle(s.circle);
			fallbackDrawable.setCornerRadiusPx(r);
			fallbackDrawable.setAlpha(Math.round(255f * s.alpha));
			fallbackDrawable.setBounds(
					Math.round(s.rect.left),
					Math.round(s.rect.top),
					Math.round(s.rect.right),
					Math.round(s.rect.bottom));
			fallbackDrawable.draw(canvas);
		}
	}

	private void drawCoverBitmap(
			Canvas canvas,
			Bitmap bmp,
			int w,
			int h,
			float dimAmount) {
		int bw = bmp.getWidth();
		int bh = bmp.getHeight();
		if (bw <= 0 || bh <= 0) {
			return;
		}
		float scale = Math.max((float) w / bw, (float) h / bh);
		float dx = (w - bw * scale) * 0.5f;
		float dy = (h - bh * scale) * 0.5f;
		imageMatrix.reset();
		imageMatrix.setScale(scale, scale);
		imageMatrix.postTranslate(dx, dy);
		canvas.drawBitmap(bmp, imageMatrix, imagePaint);
		if (dimAmount > 0.005f) {
			int a = Math.min(255, Math.max(0, Math.round(dimAmount * 255f)));
			dimPaint.setColor(a << 24);
			canvas.drawRect(0f, 0f, w, h, dimPaint);
		}
	}

	private void drawChildGroup(Canvas canvas, boolean overlayLayer) {
		long time = getDrawingTime();
		int count = getChildCount();
		for (int i = 0; i < count; ++i) {
			View child = getChildAt(i);
			if (child == glView || child.getVisibility() != View.VISIBLE) {
				continue;
			}
			boolean isOverlayChild = isRegisteredOverlayView(child);
			if (isOverlayChild == overlayLayer) {
				drawChild(canvas, child, time);
			}
		}
	}

	private void drawForegroundDrawers(Canvas canvas) {
		for (int i = 0; i < foregroundDrawers.size(); ++i) {
			foregroundDrawers.get(i).drawGlassForeground(canvas);
		}
	}

	private boolean isRegisteredOverlayView(View view) {
		for (int i = 0; i < targets.size(); ++i) {
			RegisteredTarget target = targets.get(i);
			if (target.view == view) {
				return target.layer == LAYER_OVERLAY || !refractBackdropOnlyForBase;
			}
		}
		return false;
	}

	private void collectAllShapes() {
		poolIndex = 0;
		baseShapes.clear();
		overlayShapes.clear();
		modalShapes.clear();

		for (int i = 0; i < targets.size(); ++i) {
			RegisteredTarget target = targets.get(i);
			if (!isViewVisibleInRoot(target.view)) {
				continue;
			}
			if (resolveTargetRect(target, tmpRectF, tmpRadius)) {
				List<GlassShape> dest = target.layer == LAYER_OVERLAY
						? overlayShapes : baseShapes;
				if (dest.size() < MAX_SHAPES) {
					GlassShape shape = obtainShape();
					float alpha = Build.VERSION.SDK_INT >= Build.VERSION_CODES.HONEYCOMB
							? target.view.getAlpha() : 1f;
					shape.set(
							tmpRectF.left, tmpRectF.top, tmpRectF.right, tmpRectF.bottom,
							tmpRadius[0], alpha, target.circle);
					dest.add(shape);
				}
			}
		}

		for (int i = 0; i < baseProviders.size(); ++i) {
			int before = baseShapes.size();
			baseProviders.get(i).collectShapes(baseShapes);
			while (baseShapes.size() > MAX_SHAPES && baseShapes.size() > before) {
				baseShapes.remove(baseShapes.size() - 1);
			}
		}

		for (int i = 0; i < overlayProviders.size(); ++i) {
			int before = overlayShapes.size();
			overlayProviders.get(i).collectShapes(overlayShapes);
			while (overlayShapes.size() > MAX_SHAPES && overlayShapes.size() > before) {
				overlayShapes.remove(overlayShapes.size() - 1);
			}
		}

		if (hasModalDialog && !modalScreenRect.isEmpty()) {
			getLocationOnScreen(tmpLocA);
			GlassShape shape = obtainShape();
			shape.set(
					modalScreenRect.left - tmpLocA[0],
					modalScreenRect.top - tmpLocA[1],
					modalScreenRect.right - tmpLocA[0],
					modalScreenRect.bottom - tmpLocA[1],
					modalCornerRadiusPx,
					1f,
					false);
			modalShapes.add(shape);
		}
	}

	public GlassShape obtainShape() {
		if (poolIndex >= shapePool.size()) {
			shapePool.add(new GlassShape());
		}
		return shapePool.get(poolIndex++);
	}

	private boolean isViewVisibleInRoot(View v) {
		if (v == null || v.getVisibility() != View.VISIBLE) {
			return false;
		}
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
			if (!v.isAttachedToWindow()) {
				return false;
			}
		} else if (v.getWindowToken() == null) {
			return false;
		}
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.HONEYCOMB && v.getAlpha() <= 0.01f) {
			return false;
		}
		View current = v;
		while (current != null && current != this) {
			if (current.getVisibility() != View.VISIBLE) {
				return false;
			}
			if (!(current.getParent() instanceof View)) {
				return false;
			}
			current = (View) current.getParent();
		}
		return current == this;
	}

	private boolean resolveTargetRect(
			RegisteredTarget target,
			RectF outRect,
			float[] outRadiusPx) {
		if (target.boundsResolver != null) {
			return target.boundsResolver.resolveBounds(
					target.view, this, outRect, outRadiusPx);
		}
		View v = target.view;
		int w = v.getWidth();
		int h = v.getHeight();
		if (w <= 0 || h <= 0) {
			return false;
		}
		getLocationInWindow(tmpLocA);
		v.getLocationInWindow(tmpLocB);
		float left = tmpLocB[0] - tmpLocA[0];
		float top = tmpLocB[1] - tmpLocA[1];
		outRect.set(left, top, left + w, top + h);
		outRadiusPx[0] = target.circle
				? Math.min(w, h) * 0.5f
				: target.cornerRadiusDp * density;
		return true;
	}

	private static void addUpToMax(List<GlassShape> dest, List<GlassShape> src) {
		for (int i = 0; i < src.size() && dest.size() < MAX_SHAPES; ++i) {
			dest.add(src.get(i));
		}
	}

	private void initBackends() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			initRenderNodesApi29();
		}
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			initAgslApi33();
		}
	}

	@SuppressLint("UseRequiresApi")
	@TargetApi(Build.VERSION_CODES.Q)
	private void initRenderNodesApi29() {
		glowNode = new RenderNode("LiquidGlassGlow");
		backdropNode = new RenderNode("LiquidGlassBackdrop");
		baseSceneNode = new RenderNode("LiquidGlassBaseScene");
		pass1GlassNode = new RenderNode("LiquidGlassPass1");
		overlayGlassNode = new RenderNode("LiquidGlassOverlay");
		stageNode = new RenderNode("LiquidGlassStage");
		modalGlassNode = new RenderNode("LiquidGlassModal");
		frostedBlurNode = new RenderNode("LiquidGlassFrosted");
	}

	@SuppressLint("UseRequiresApi")
	@TargetApi(Build.VERSION_CODES.TIRAMISU)
	private void initAgslApi33() {
		try {
			glowShader = new RuntimeShader(LiquidGlassShaders.GLOW_AGSL);
			glassShader = new RuntimeShader(LiquidGlassShaders.LIQUID_GLASS_AGSL);
		} catch (Throwable t) {
			agslFailed = true;
			glowShader = null;
			glassShader = null;
		}
	}

	@SuppressLint("UseRequiresApi")
	@TargetApi(Build.VERSION_CODES.S)
	private void ensureFrostedBlurEffect() {
		if (frostedEffect != null) {
			return;
		}
		float blurPx = 18f * density;
		RenderEffect blur = RenderEffect.createBlurEffect(
				blurPx, blurPx, Shader.TileMode.CLAMP);
		ColorMatrix sat = new ColorMatrix();
		sat.setSaturation(1.6f);
		RenderEffect saturate = RenderEffect.createColorFilterEffect(
				new ColorMatrixColorFilter(sat));
		frostedEffect = RenderEffect.createChainEffect(blur, saturate);
	}

	private boolean canUseAgsl() {
		return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
				!agslFailed &&
				glowShader != null &&
				glassShader != null;
	}

	private boolean canUseGles() {
		return Build.VERSION.SDK_INT >= Build.VERSION_CODES.ICE_CREAM_SANDWICH &&
				Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
				(glView == null || !glView.hasFailed());
	}

	private void updateBackendStates() {
		boolean needGlesView = !destroyed &&
				options.mode == LiquidGlassOptions.MODE_REFRACT &&
				options.backdropMode != LiquidGlassOptions.BACKDROP_WALLPAPER &&
				(!canUseAgsl()) &&
				Build.VERSION.SDK_INT >= Build.VERSION_CODES.ICE_CREAM_SANDWICH;

		if (needGlesView) {
			if (glView == null) {
				glView = new LiquidGlassGLView(getContext());
				glView.setErrorListener(() -> {
					updateBackendStates();
					invalidate();
				});
				addView(glView, 0, new LayoutParams(
						ViewGroup.LayoutParams.MATCH_PARENT,
						ViewGroup.LayoutParams.MATCH_PARENT));
			}
			if (glView.hasFailed()) {
				glView.setVisibility(View.GONE);
			} else {
				glView.setVisibility(View.VISIBLE);
				glView.setOptions(options);
				glView.setHostVisible(isActuallyVisible());
			}
		} else if (glView != null) {
			glView.setHostVisible(false);
			glView.setVisibility(View.GONE);
		}
	}

	private void applyAllTargetBackgroundStates() {
		for (int i = 0; i < targets.size(); ++i) {
			applyTargetBackgroundState(targets.get(i).view);
		}
	}

	@SuppressWarnings("deprecation")
	private void applyTargetBackgroundState(View view) {
		if (view == null) {
			return;
		}
		if (view.getTag(R.id.liquid_glass_orig_bg) == null) {
			Drawable orig = view.getBackground();
			if (orig != null) {
				view.setTag(R.id.liquid_glass_orig_bg, orig);
			}
		}
		if (isGlassActive()) {
			view.setBackgroundColor(0);
		} else {
			restoreTargetBackground(view);
		}
	}

	@SuppressWarnings("deprecation")
	private void restoreTargetBackground(View view) {
		if (view == null) {
			return;
		}
		Object tag = view.getTag(R.id.liquid_glass_orig_bg);
		if (tag instanceof Drawable) {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
				view.setBackground((Drawable) tag);
			} else {
				view.setBackgroundDrawable((Drawable) tag);
			}
		}
	}

	private boolean isActuallyVisible() {
		return attached &&
				windowVisible &&
				aggregatedVisible &&
				getVisibility() == View.VISIBLE &&
				!destroyed;
	}

	private void updateVisibilityState() {
		boolean vis = isActuallyVisible();
		if (glView != null) {
			glView.setHostVisible(vis && glView.getVisibility() == View.VISIBLE);
		}
		if (vis) {
			invalidate();
		}
		updateAnimationSchedule();
	}

	private boolean shouldAnimateContinuously() {
		return isActuallyVisible() &&
				isGlassActive() &&
				options.backdropMode == LiquidGlassOptions.BACKDROP_GLOW &&
				!options.reducedMotion &&
				canUseAgsl();
	}

	private void updateAnimationSchedule() {
		if (shouldAnimateContinuously()) {
			scheduleNextFrame();
		} else {
			stopAnimationSchedule();
		}
	}

	private void scheduleNextFrame() {
		if (frameScheduled) {
			return;
		}
		frameScheduled = true;
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
			if (frameCallback == null) {
				frameCallback = frameTimeNanos -> {
					frameScheduled = false;
					if (shouldAnimateContinuously()) {
						invalidate();
						scheduleNextFrame();
					}
				};
			}
			Choreographer.getInstance().postFrameCallback(frameCallback);
		} else {
			if (legacyFrameRunnable == null) {
				legacyFrameRunnable = () -> {
					frameScheduled = false;
					if (shouldAnimateContinuously()) {
						invalidate();
						scheduleNextFrame();
					}
				};
			}
			postDelayed(legacyFrameRunnable, 16L);
		}
	}

	private void stopAnimationSchedule() {
		if (!frameScheduled) {
			return;
		}
		frameScheduled = false;
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
			if (frameCallback != null) {
				Choreographer.getInstance().removeFrameCallback(frameCallback);
			}
		} else if (legacyFrameRunnable != null) {
			removeCallbacks(legacyFrameRunnable);
		}
	}

	private void discardRenderNodes() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			discardNode(glowNode);
			discardNode(backdropNode);
			discardNode(baseSceneNode);
			discardNode(pass1GlassNode);
			discardNode(overlayGlassNode);
			discardNode(stageNode);
			discardNode(modalGlassNode);
			discardNode(frostedBlurNode);
		}
		glowNode = null;
		backdropNode = null;
		baseSceneNode = null;
		pass1GlassNode = null;
		overlayGlassNode = null;
		stageNode = null;
		modalGlassNode = null;
		frostedBlurNode = null;
	}

	@SuppressLint("UseRequiresApi")
	@TargetApi(Build.VERSION_CODES.Q)
	private static void discardNode(RenderNode node) {
		if (node != null) {
			node.discardDisplayList();
		}
	}
}
