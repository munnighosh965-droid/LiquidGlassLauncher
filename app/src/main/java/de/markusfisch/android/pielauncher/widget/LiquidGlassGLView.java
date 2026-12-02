package de.markusfisch.android.pielauncher.widget;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.os.Build;
import android.os.SystemClock;
import android.view.TextureView;
import android.view.View;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.egl.EGLSurface;

import de.markusfisch.android.pielauncher.graphics.LiquidGlassBackdropStore;
import de.markusfisch.android.pielauncher.graphics.LiquidGlassOptions;
import de.markusfisch.android.pielauncher.graphics.LiquidGlassShaders;

@SuppressLint("UseRequiresApi")
@TargetApi(Build.VERSION_CODES.ICE_CREAM_SANDWICH)
public class LiquidGlassGLView extends TextureView
		implements TextureView.SurfaceTextureListener {
	public static final int MAX_SHAPES = 12;

	public interface ErrorListener {
		void onGLFailure();
	}

	private final Object lock = new Object();
	private final LiquidGlassOptions options = new LiquidGlassOptions();
	private final float[] rx = new float[MAX_SHAPES];
	private final float[] ry = new float[MAX_SHAPES];
	private final float[] rw = new float[MAX_SHAPES];
	private final float[] rh = new float[MAX_SHAPES];
	private final float[] rr = new float[MAX_SHAPES];
	private final float[] alpha = new float[MAX_SHAPES];
	private final float density;

	private ErrorListener errorListener;
	private SurfaceTexture surfaceTexture;
	private GLThread glThread;
	private int viewWidth;
	private int viewHeight;
	private float pointerX = -1f;
	private float pointerY = -1f;
	private int shapeCount = 0;
	private boolean attached = false;
	private boolean visible = true;
	private boolean dirty = true;
	private boolean destroyed = false;
	private boolean failed = false;

	public LiquidGlassGLView(Context context) {
		super(context);
		density = context.getResources().getDisplayMetrics().density;
		setOpaque(true);
		setSurfaceTextureListener(this);
	}

	public void setErrorListener(ErrorListener listener) {
		errorListener = listener;
	}

	public boolean hasFailed() {
		return failed;
	}

	public void setOptions(LiquidGlassOptions opts) {
		synchronized (lock) {
			options.set(opts);
			dirty = true;
			lock.notifyAll();
		}
		updateBufferSizeLocked();
	}

	public void setPointer(float x, float y) {
		synchronized (lock) {
			if (pointerX != x || pointerY != y) {
				pointerX = x;
				pointerY = y;
				dirty = true;
				lock.notifyAll();
			}
		}
	}

	public void setShapes(
			int count,
			float[] sRx,
			float[] sRy,
			float[] sRw,
			float[] sRh,
			float[] sRr,
			float[] sAlpha) {
		synchronized (lock) {
			int clamped = Math.max(0, Math.min(MAX_SHAPES, count));
			boolean changed = shapeCount != clamped;
			shapeCount = clamped;
			for (int i = 0; i < clamped; ++i) {
				if (rx[i] != sRx[i] || ry[i] != sRy[i] ||
						rw[i] != sRw[i] || rh[i] != sRh[i] ||
						rr[i] != sRr[i] || alpha[i] != sAlpha[i]) {
					changed = true;
				}
				rx[i] = sRx[i];
				ry[i] = sRy[i];
				rw[i] = sRw[i];
				rh[i] = sRh[i];
				rr[i] = sRr[i];
				alpha[i] = sAlpha[i];
			}
			if (changed) {
				dirty = true;
				lock.notifyAll();
			}
		}
	}

	public void requestRender() {
		synchronized (lock) {
			dirty = true;
			lock.notifyAll();
		}
	}

	public void setHostVisible(boolean isVisible) {
		synchronized (lock) {
			if (visible != isVisible) {
				visible = isVisible;
				if (visible) {
					dirty = true;
				}
				lock.notifyAll();
			}
		}
	}

	public void destroy() {
		GLThread threadToStop;
		synchronized (lock) {
			destroyed = true;
			surfaceTexture = null;
			threadToStop = glThread;
			glThread = null;
			lock.notifyAll();
		}
		if (threadToStop != null) {
			try {
				threadToStop.join(500L);
			} catch (InterruptedException ignored) {
				Thread.currentThread().interrupt();
			}
		}
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		synchronized (lock) {
			attached = true;
			visible = getVisibility() == View.VISIBLE &&
					getWindowVisibility() == View.VISIBLE;
			dirty = true;
			startThreadIfReadyLocked();
			lock.notifyAll();
		}
	}

	@Override
	protected void onDetachedFromWindow() {
		GLThread threadToStop;
		synchronized (lock) {
			attached = false;
			threadToStop = glThread;
			glThread = null;
			lock.notifyAll();
		}
		if (threadToStop != null) {
			try {
				threadToStop.join(500L);
			} catch (InterruptedException ignored) {
				Thread.currentThread().interrupt();
			}
		}
		super.onDetachedFromWindow();
	}

	@Override
	public void onSurfaceTextureAvailable(
			SurfaceTexture surface,
			int width,
			int height) {
		synchronized (lock) {
			surfaceTexture = surface;
			viewWidth = width;
			viewHeight = height;
			dirty = true;
			applyBufferSize(surface, width, height);
			startThreadIfReadyLocked();
			lock.notifyAll();
		}
	}

	@Override
	public void onSurfaceTextureSizeChanged(
			SurfaceTexture surface,
			int width,
			int height) {
		synchronized (lock) {
			viewWidth = width;
			viewHeight = height;
			dirty = true;
			applyBufferSize(surface, width, height);
			lock.notifyAll();
		}
	}

	@Override
	public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
		GLThread threadToStop;
		synchronized (lock) {
			surfaceTexture = null;
			threadToStop = glThread;
			glThread = null;
			lock.notifyAll();
		}
		if (threadToStop != null) {
			try {
				threadToStop.join(500L);
			} catch (InterruptedException ignored) {
				Thread.currentThread().interrupt();
			}
		}
		return true;
	}

	@Override
	public void onSurfaceTextureUpdated(SurfaceTexture surface) {
	}

	private void updateBufferSizeLocked() {
		synchronized (lock) {
			if (surfaceTexture != null && viewWidth > 0 && viewHeight > 0) {
				applyBufferSize(surfaceTexture, viewWidth, viewHeight);
			}
		}
	}

	private void applyBufferSize(SurfaceTexture surface, int w, int h) {
		if (surface == null || w <= 0 || h <= 0 ||
				Build.VERSION.SDK_INT < Build.VERSION_CODES.ICE_CREAM_SANDWICH_MR1) {
			return;
		}
		float scale = getBufferScale();
		int bw = Math.max(1, Math.round(w * scale));
		int bh = Math.max(1, Math.round(h * scale));
		surface.setDefaultBufferSize(bw, bh);
	}

	private float getBufferScale() {
		float maxDpr = Math.max(0.5f, options.maxDpr);
		return density > maxDpr ? maxDpr / density : 1f;
	}

	private void startThreadIfReadyLocked() {
		if (!destroyed && !failed && attached &&
				surfaceTexture != null && glThread == null) {
			glThread = new GLThread();
			glThread.start();
		}
	}

	private final class GLThread extends Thread {
		private static final int EGL_OPENGL_ES2_BIT = 4;
		private static final int EGL_CONTEXT_CLIENT_VERSION = 0x3098;
		private static final int EGL_CONTEXT_LOST = 0x300E;

		private final FloatBuffer quadBuffer;
		private final float[] localRx = new float[MAX_SHAPES];
		private final float[] localRy = new float[MAX_SHAPES];
		private final float[] localRw = new float[MAX_SHAPES];
		private final float[] localRh = new float[MAX_SHAPES];
		private final float[] localRr = new float[MAX_SHAPES];
		private final float[] localAlpha = new float[MAX_SHAPES];
		private final LiquidGlassOptions localOpts = new LiquidGlassOptions();

		private EGL10 egl;
		private EGLDisplay eglDisplay = EGL10.EGL_NO_DISPLAY;
		private EGLContext eglContext = EGL10.EGL_NO_CONTEXT;
		private EGLSurface eglSurface = EGL10.EGL_NO_SURFACE;

		private int program = 0;
		private int aPosLoc = -1;
		private int uImageTexLoc = -1;
		private int uResolutionLoc = -1;
		private int uPointerLoc = -1;
		private int uCoverRectLoc = -1;
		private int uTimeLoc = -1;
		private int uDimLoc = -1;
		private int uRimWidthLoc = -1;
		private int uBendLoc = -1;
		private int uDispersionLoc = -1;
		private int uZoomLoc = -1;
		private int uHighlightLoc = -1;
		private int uDensityLoc = -1;
		private int uUseImageLoc = -1;
		private int uCountLoc = -1;
		private int uRxLoc = -1;
		private int uRyLoc = -1;
		private int uRwLoc = -1;
		private int uRhLoc = -1;
		private int uRrLoc = -1;
		private int uAlphaLoc = -1;

		private int imageTexId = 0;
		private int uploadedGeneration = -1;
		private int imageWidth = 0;
		private int imageHeight = 0;
		private long startTimeMs = SystemClock.uptimeMillis();

		GLThread() {
			super("LiquidGlassGL");
			float[] quad = new float[]{
					-1f, -1f,
					1f, -1f,
					-1f, 1f,
					1f, 1f
			};
			ByteBuffer bb = ByteBuffer.allocateDirect(quad.length * 4);
			bb.order(ByteOrder.nativeOrder());
			quadBuffer = bb.asFloatBuffer();
			quadBuffer.put(quad);
			quadBuffer.position(0);
		}

		@Override
		public void run() {
			if (!initGL()) {
				cleanupGL();
				notifyFailure();
				return;
			}
			try {
				loop();
			} finally {
				cleanupGL();
			}
		}

		private void loop() {
			final Context appContext = getContext().getApplicationContext();
			while (true) {
				int w;
				int h;
				int count;
				float px;
				float py;
				boolean continuous;
				synchronized (lock) {
					while (true) {
						if (destroyed || !attached || surfaceTexture == null ||
								glThread != this) {
							return;
						}
						continuous = visible &&
								options.backdropMode == LiquidGlassOptions.BACKDROP_GLOW &&
								!options.reducedMotion;
						if (visible && (dirty || continuous)) {
							break;
						}
						try {
							lock.wait();
						} catch (InterruptedException ignored) {
							return;
						}
					}
					dirty = false;
					w = viewWidth;
					h = viewHeight;
					localOpts.set(options);
					count = localOpts.mode == LiquidGlassOptions.MODE_REFRACT
							? shapeCount : 0;
					System.arraycopy(rx, 0, localRx, 0, count);
					System.arraycopy(ry, 0, localRy, 0, count);
					System.arraycopy(rw, 0, localRw, 0, count);
					System.arraycopy(rh, 0, localRh, 0, count);
					System.arraycopy(rr, 0, localRr, 0, count);
					System.arraycopy(alpha, 0, localAlpha, 0, count);
					px = pointerX >= 0f ? pointerX : w * 0.28f;
					py = pointerY >= 0f ? pointerY : h * 0.18f;
				}

				if (w <= 0 || h <= 0) {
					continue;
				}

				float maxDpr = Math.max(0.5f, localOpts.maxDpr);
				float scale = density > maxDpr ? maxDpr / density : 1f;
				int bw = Math.max(1, Math.round(w * scale));
				int bh = Math.max(1, Math.round(h * scale));

				boolean useImage = localOpts.backdropMode ==
						LiquidGlassOptions.BACKDROP_IMAGE;
				if (useImage) {
					ensureImageTexture(appContext);
					useImage = imageTexId != 0 && imageWidth > 0 && imageHeight > 0;
				}

				drawFrame(bw, bh, scale, localOpts, count, px, py, useImage);
				if (!egl.eglSwapBuffers(eglDisplay, eglSurface)) {
					int err = egl.eglGetError();
					if (err == EGL10.EGL_BAD_SURFACE ||
							err == EGL_CONTEXT_LOST) {
						return;
					}
				}

				if (continuous) {
					try {
						Thread.sleep(16L);
					} catch (InterruptedException ignored) {
						return;
					}
				}
			}
		}

		private void ensureImageTexture(Context context) {
			Bitmap bmp = LiquidGlassBackdropStore.getBitmap(context);
			int gen = LiquidGlassBackdropStore.getGeneration();
			if (bmp == null || bmp.isRecycled()) {
				return;
			}
			if (imageTexId != 0 && uploadedGeneration == gen) {
				return;
			}
			if (imageTexId == 0) {
				int[] ids = new int[1];
				GLES20.glGenTextures(1, ids, 0);
				imageTexId = ids[0];
			}
			if (imageTexId == 0) {
				return;
			}
			GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, imageTexId);
			GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
					GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
			GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
					GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
			GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
					GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
			GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
					GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
			GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
			imageWidth = bmp.getWidth();
			imageHeight = bmp.getHeight();
			uploadedGeneration = gen;
		}

		private void drawFrame(
				int bw,
				int bh,
				float scale,
				LiquidGlassOptions opts,
				int count,
				float px,
				float py,
				boolean useImage) {
			GLES20.glViewport(0, 0, bw, bh);
			GLES20.glUseProgram(program);

			GLES20.glUniform2f(uResolutionLoc, bw, bh);
			GLES20.glUniform2f(uPointerLoc, px * scale, py * scale);

			if (useImage) {
				GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
				GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, imageTexId);
				GLES20.glUniform1i(uImageTexLoc, 0);
				float viewAspect = (float) bw / Math.max(1f, (float) bh);
				float bmpAspect = (float) imageWidth / Math.max(1f, (float) imageHeight);
				float u0 = 0f;
				float v0 = 0f;
				float du = 1f;
				float dv = 1f;
				if (bmpAspect > viewAspect) {
					du = viewAspect / bmpAspect;
					u0 = (1f - du) * 0.5f;
				} else {
					dv = bmpAspect / viewAspect;
					v0 = (1f - dv) * 0.5f;
				}
				GLES20.glUniform4f(uCoverRectLoc, u0, v0, du, dv);
			} else {
				GLES20.glUniform4f(uCoverRectLoc, 0f, 0f, 1f, 1f);
			}

			float timeSec = opts.reducedMotion ? 0f
					: (SystemClock.uptimeMillis() - startTimeMs) * 0.001f;
			float effDensity = density * scale;
			GLES20.glUniform1f(uTimeLoc, timeSec);
			GLES20.glUniform1f(uDimLoc, opts.dimAmount);
			GLES20.glUniform1f(uRimWidthLoc, opts.rimWidth * effDensity);
			GLES20.glUniform1f(uBendLoc, opts.bend);
			GLES20.glUniform1f(uDispersionLoc, opts.dispersion);
			GLES20.glUniform1f(uZoomLoc, opts.zoom);
			GLES20.glUniform1f(uHighlightLoc, opts.highlight);
			GLES20.glUniform1f(uDensityLoc, effDensity);
			GLES20.glUniform1i(uUseImageLoc, useImage ? 1 : 0);
			GLES20.glUniform1i(uCountLoc, count);

			if (count > 0) {
				for (int i = 0; i < count; ++i) {
					localRx[i] *= scale;
					localRy[i] *= scale;
					localRw[i] *= scale;
					localRh[i] *= scale;
					localRr[i] *= scale;
				}
				GLES20.glUniform1fv(uRxLoc, MAX_SHAPES, localRx, 0);
				GLES20.glUniform1fv(uRyLoc, MAX_SHAPES, localRy, 0);
				GLES20.glUniform1fv(uRwLoc, MAX_SHAPES, localRw, 0);
				GLES20.glUniform1fv(uRhLoc, MAX_SHAPES, localRh, 0);
				GLES20.glUniform1fv(uRrLoc, MAX_SHAPES, localRr, 0);
				GLES20.glUniform1fv(uAlphaLoc, MAX_SHAPES, localAlpha, 0);
			}

			GLES20.glEnableVertexAttribArray(aPosLoc);
			GLES20.glVertexAttribPointer(
					aPosLoc, 2, GLES20.GL_FLOAT, false, 0, quadBuffer);
			GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
			GLES20.glDisableVertexAttribArray(aPosLoc);
		}

		private boolean initGL() {
			SurfaceTexture st;
			synchronized (lock) {
				st = surfaceTexture;
			}
			if (st == null) {
				return false;
			}
			egl = (EGL10) EGLContext.getEGL();
			eglDisplay = egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY);
			if (eglDisplay == EGL10.EGL_NO_DISPLAY) {
				return false;
			}
			int[] version = new int[2];
			if (!egl.eglInitialize(eglDisplay, version)) {
				return false;
			}
			int[] configSpec = new int[]{
					EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
					EGL10.EGL_RED_SIZE, 8,
					EGL10.EGL_GREEN_SIZE, 8,
					EGL10.EGL_BLUE_SIZE, 8,
					EGL10.EGL_ALPHA_SIZE, 8,
					EGL10.EGL_NONE
			};
			EGLConfig[] configs = new EGLConfig[1];
			int[] numConfigs = new int[1];
			if (!egl.eglChooseConfig(eglDisplay, configSpec, configs, 1, numConfigs) ||
					numConfigs[0] <= 0) {
				return false;
			}
			int[] ctxAttribs = new int[]{
					EGL_CONTEXT_CLIENT_VERSION, 2,
					EGL10.EGL_NONE
			};
			eglContext = egl.eglCreateContext(
					eglDisplay, configs[0], EGL10.EGL_NO_CONTEXT, ctxAttribs);
			if (eglContext == null || eglContext == EGL10.EGL_NO_CONTEXT) {
				return false;
			}
			eglSurface = egl.eglCreateWindowSurface(
					eglDisplay, configs[0], st, null);
			if (eglSurface == null || eglSurface == EGL10.EGL_NO_SURFACE) {
				return false;
			}
			if (!egl.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
				return false;
			}

			program = buildProgram(
					LiquidGlassShaders.GLES2_VERTEX,
					LiquidGlassShaders.GLES2_FRAGMENT);
			if (program == 0) {
				return false;
			}
			aPosLoc = GLES20.glGetAttribLocation(program, "aPos");
			uImageTexLoc = GLES20.glGetUniformLocation(program, "uImageTex");
			uResolutionLoc = GLES20.glGetUniformLocation(program, "uResolution");
			uPointerLoc = GLES20.glGetUniformLocation(program, "uPointer");
			uCoverRectLoc = GLES20.glGetUniformLocation(program, "uCoverRect");
			uTimeLoc = GLES20.glGetUniformLocation(program, "uTime");
			uDimLoc = GLES20.glGetUniformLocation(program, "uDim");
			uRimWidthLoc = GLES20.glGetUniformLocation(program, "uRimWidth");
			uBendLoc = GLES20.glGetUniformLocation(program, "uBend");
			uDispersionLoc = GLES20.glGetUniformLocation(program, "uDispersion");
			uZoomLoc = GLES20.glGetUniformLocation(program, "uZoom");
			uHighlightLoc = GLES20.glGetUniformLocation(program, "uHighlight");
			uDensityLoc = GLES20.glGetUniformLocation(program, "uDensity");
			uUseImageLoc = GLES20.glGetUniformLocation(program, "uUseImage");
			uCountLoc = GLES20.glGetUniformLocation(program, "uCount");
			uRxLoc = GLES20.glGetUniformLocation(program, "uRx");
			uRyLoc = GLES20.glGetUniformLocation(program, "uRy");
			uRwLoc = GLES20.glGetUniformLocation(program, "uRw");
			uRhLoc = GLES20.glGetUniformLocation(program, "uRh");
			uRrLoc = GLES20.glGetUniformLocation(program, "uRr");
			uAlphaLoc = GLES20.glGetUniformLocation(program, "uAlpha");
			return aPosLoc >= 0;
		}

		private int buildProgram(String vsSrc, String fsSrc) {
			int vs = compileShader(GLES20.GL_VERTEX_SHADER, vsSrc);
			if (vs == 0) {
				return 0;
			}
			int fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsSrc);
			if (fs == 0) {
				GLES20.glDeleteShader(vs);
				return 0;
			}
			int prog = GLES20.glCreateProgram();
			if (prog == 0) {
				GLES20.glDeleteShader(vs);
				GLES20.glDeleteShader(fs);
				return 0;
			}
			GLES20.glAttachShader(prog, vs);
			GLES20.glAttachShader(prog, fs);
			GLES20.glLinkProgram(prog);
			GLES20.glDeleteShader(vs);
			GLES20.glDeleteShader(fs);
			int[] linkStatus = new int[1];
			GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0);
			if (linkStatus[0] == 0) {
				GLES20.glDeleteProgram(prog);
				return 0;
			}
			return prog;
		}

		private int compileShader(int type, String src) {
			int shader = GLES20.glCreateShader(type);
			if (shader == 0) {
				return 0;
			}
			GLES20.glShaderSource(shader, src);
			GLES20.glCompileShader(shader);
			int[] compiled = new int[1];
			GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
			if (compiled[0] == 0) {
				GLES20.glDeleteShader(shader);
				return 0;
			}
			return shader;
		}

		private void cleanupGL() {
			if (imageTexId != 0) {
				int[] ids = new int[]{imageTexId};
				GLES20.glDeleteTextures(1, ids, 0);
				imageTexId = 0;
			}
			if (program != 0) {
				GLES20.glDeleteProgram(program);
				program = 0;
			}
			if (egl != null && eglDisplay != EGL10.EGL_NO_DISPLAY) {
				egl.eglMakeCurrent(
						eglDisplay,
						EGL10.EGL_NO_SURFACE,
						EGL10.EGL_NO_SURFACE,
						EGL10.EGL_NO_CONTEXT);
				if (eglSurface != EGL10.EGL_NO_SURFACE) {
					egl.eglDestroySurface(eglDisplay, eglSurface);
					eglSurface = EGL10.EGL_NO_SURFACE;
				}
				if (eglContext != EGL10.EGL_NO_CONTEXT) {
					egl.eglDestroyContext(eglDisplay, eglContext);
					eglContext = EGL10.EGL_NO_CONTEXT;
				}
				egl.eglTerminate(eglDisplay);
				eglDisplay = EGL10.EGL_NO_DISPLAY;
			}
		}

		private void notifyFailure() {
			failed = true;
			final ErrorListener listener = errorListener;
			if (listener != null) {
				post(listener::onGLFailure);
			}
		}
	}
}
