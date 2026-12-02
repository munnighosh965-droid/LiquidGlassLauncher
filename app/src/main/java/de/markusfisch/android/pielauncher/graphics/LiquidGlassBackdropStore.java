package de.markusfisch.android.pielauncher.graphics;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class LiquidGlassBackdropStore {
	public interface Listener {
		void onBackdropImageChanged();
	}

	private static final String FILE_NAME = "liquid_glass_bg.jpg";
	private static final int MAX_DIM_CAP = 1600;
	private static final ExecutorService EXECUTOR =
			Executors.newSingleThreadExecutor();
	private static final Handler MAIN_HANDLER =
			new Handler(Looper.getMainLooper());
	private static final CopyOnWriteArraySet<Listener> LISTENERS =
			new CopyOnWriteArraySet<>();

	private static Bitmap cachedBitmap;
	private static int cachedGeneration = 0;
	private static boolean loadAttempted = false;
	private static boolean loading = false;

	private LiquidGlassBackdropStore() {
	}

	public static void addListener(Listener listener) {
		if (listener != null) {
			LISTENERS.add(listener);
		}
	}

	public static void removeListener(Listener listener) {
		if (listener != null) {
			LISTENERS.remove(listener);
		}
	}

	public static int getGeneration() {
		return cachedGeneration;
	}

	public static Bitmap getBitmap(Context context) {
		if (!loadAttempted && !loading && context != null) {
			loadAsync(context.getApplicationContext());
		}
		return cachedBitmap;
	}

	public static void loadAsync(Context context) {
		if (context == null) {
			return;
		}
		final Context appContext = context.getApplicationContext();
		synchronized (LiquidGlassBackdropStore.class) {
			if (loading) {
				return;
			}
			loading = true;
		}
		EXECUTOR.execute(() -> {
			Bitmap decoded = null;
			try {
				File file = getStorageFile(appContext);
				if (file.exists() && file.length() > 0) {
					int maxDim = getTargetMaxDimension(appContext);
					BitmapFactory.Options bounds = new BitmapFactory.Options();
					bounds.inJustDecodeBounds = true;
					BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
					if (bounds.outWidth > 0 && bounds.outHeight > 0) {
						BitmapFactory.Options opts = new BitmapFactory.Options();
						opts.inSampleSize = calculateInSampleSize(
								bounds.outWidth, bounds.outHeight, maxDim);
						opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
						decoded = BitmapFactory.decodeFile(
								file.getAbsolutePath(), opts);
					}
				}
			} catch (Throwable ignored) {
				decoded = null;
			}
			final Bitmap result = decoded;
			MAIN_HANDLER.post(() -> {
				synchronized (LiquidGlassBackdropStore.class) {
					cachedBitmap = result;
					loadAttempted = true;
					loading = false;
					++cachedGeneration;
				}
				notifyListeners();
			});
		});
	}

	public static void saveFromUriAsync(
			Context context,
			Uri uri,
			Runnable onComplete,
			Runnable onError) {
		if (context == null || uri == null) {
			if (onError != null) {
				MAIN_HANDLER.post(onError);
			}
			return;
		}
		final Context appContext = context.getApplicationContext();
		EXECUTOR.execute(() -> {
			Bitmap result = null;
			try {
				int maxDim = getTargetMaxDimension(appContext);
				BitmapFactory.Options bounds = new BitmapFactory.Options();
				bounds.inJustDecodeBounds = true;
				try (InputStream in = appContext.getContentResolver()
						.openInputStream(uri)) {
					if (in != null) {
						BitmapFactory.decodeStream(in, null, bounds);
					}
				}
				if (bounds.outWidth > 0 && bounds.outHeight > 0) {
					BitmapFactory.Options opts = new BitmapFactory.Options();
					opts.inSampleSize = calculateInSampleSize(
							bounds.outWidth, bounds.outHeight, maxDim);
					opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
					Bitmap raw;
					try (InputStream in = appContext.getContentResolver()
							.openInputStream(uri)) {
						raw = in == null ? null
								: BitmapFactory.decodeStream(in, null, opts);
					}
					if (raw != null) {
						int orientation = readExifOrientation(appContext, uri);
						Bitmap oriented = applyExifOrientation(raw, orientation);
						result = downscaleToFit(oriented, maxDim);
						File outFile = getStorageFile(appContext);
						try (FileOutputStream fos = new FileOutputStream(outFile)) {
							result.compress(Bitmap.CompressFormat.JPEG, 90, fos);
						}
					}
				}
			} catch (Throwable ignored) {
				result = null;
			}
			final Bitmap saved = result;
			MAIN_HANDLER.post(() -> {
				if (saved != null) {
					synchronized (LiquidGlassBackdropStore.class) {
						cachedBitmap = saved;
						loadAttempted = true;
						++cachedGeneration;
					}
					notifyListeners();
					if (onComplete != null) {
						onComplete.run();
					}
				} else if (onError != null) {
					onError.run();
				}
			});
		});
	}

	private static void notifyListeners() {
		for (Listener listener : LISTENERS) {
			listener.onBackdropImageChanged();
		}
	}

	private static File getStorageFile(Context context) {
		return new File(context.getFilesDir(), FILE_NAME);
	}

	private static int getTargetMaxDimension(Context context) {
		DisplayMetrics dm = context.getResources().getDisplayMetrics();
		float capScale = Math.min(dm.density, 1.5f) / Math.max(dm.density, 1f);
		int maxScreen = Math.round(
				Math.max(dm.widthPixels, dm.heightPixels) * capScale);
		return Math.max(640, Math.min(MAX_DIM_CAP, maxScreen));
	}

	private static int calculateInSampleSize(int width, int height, int maxDim) {
		int inSampleSize = 1;
		int maxSide = Math.max(width, height);
		while ((maxSide / inSampleSize) > maxDim * 2) {
			inSampleSize <<= 1;
		}
		return inSampleSize;
	}

	private static int readExifOrientation(Context context, Uri uri) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
			return ExifInterface.ORIENTATION_NORMAL;
		}
		try (InputStream in = context.getContentResolver().openInputStream(uri)) {
			if (in != null) {
				ExifInterface exif = new ExifInterface(in);
				return exif.getAttributeInt(
						ExifInterface.TAG_ORIENTATION,
						ExifInterface.ORIENTATION_NORMAL);
			}
		} catch (Throwable ignored) {
		}
		return ExifInterface.ORIENTATION_NORMAL;
	}

	private static Bitmap applyExifOrientation(Bitmap src, int orientation) {
		Matrix matrix = new Matrix();
		switch (orientation) {
			case ExifInterface.ORIENTATION_ROTATE_90:
				matrix.postRotate(90f);
				break;
			case ExifInterface.ORIENTATION_ROTATE_180:
				matrix.postRotate(180f);
				break;
			case ExifInterface.ORIENTATION_ROTATE_270:
				matrix.postRotate(270f);
				break;
			case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
				matrix.postScale(-1f, 1f);
				break;
			case ExifInterface.ORIENTATION_FLIP_VERTICAL:
				matrix.postScale(1f, -1f);
				break;
			default:
				return src;
		}
		try {
			Bitmap rotated = Bitmap.createBitmap(
					src, 0, 0, src.getWidth(), src.getHeight(), matrix, true);
			if (rotated != src) {
				src.recycle();
			}
			return rotated;
		} catch (OutOfMemoryError e) {
			return src;
		}
	}

	private static Bitmap downscaleToFit(Bitmap src, int maxDim) {
		int w = src.getWidth();
		int h = src.getHeight();
		int maxSide = Math.max(w, h);
		if (maxSide <= maxDim || maxSide <= 0) {
			return src;
		}
		float scale = (float) maxDim / maxSide;
		int tw = Math.max(1, Math.round(w * scale));
		int th = Math.max(1, Math.round(h * scale));
		try {
			Bitmap scaled = Bitmap.createScaledBitmap(src, tw, th, true);
			if (scaled != src) {
				src.recycle();
			}
			return scaled;
		} catch (OutOfMemoryError e) {
			return src;
		}
	}
}
