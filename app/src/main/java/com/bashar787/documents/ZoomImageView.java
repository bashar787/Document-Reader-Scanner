package com.bashar787.documents;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;

/**
 * عارض صورة بتكبير بالقرص (1x..5x نسبة إلى الملاءمة)، سحب عند التكبير،
 * ونقر مزدوج للتبديل بين الملاءمة والتكبير. عند التكبير يطلب من الأب
 * (مثل ScrollView) عدم اعتراض اللمس حتى لا يتصارع السحب مع التمرير.
 */
public class ZoomImageView extends ImageView {

    private static final float MIN_ZOOM = 1f;
    private static final float MAX_ZOOM = 5f;
    private static final float DOUBLE_TAP_ZOOM = 2.5f;

    private final Matrix matrix = new Matrix();
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;

    private Bitmap bitmap;
    private float zoom = MIN_ZOOM;
    private float transX;
    private float transY;
    private boolean fitted;

    public ZoomImageView(Context context) {
        this(context, null);
    }

    public ZoomImageView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setScaleType(ScaleType.MATRIX);

        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        float oldZoom = zoom;
                        zoom = clamp(zoom * detector.getScaleFactor(), MIN_ZOOM, MAX_ZOOM);
                        if (zoom != oldZoom) {
                            // إبقاء نقطة القرص ثابتة قدر الإمكان
                            float ratio = zoom / oldZoom;
                            float focusX = detector.getFocusX();
                            float focusY = detector.getFocusY();
                            transX = focusX - (focusX - transX) * ratio;
                            transY = focusY - (focusY - transY) * ratio;
                            applyMatrix();
                        }
                        return true;
                    }
                });

        gestureDetector = new GestureDetector(context,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDown(MotionEvent e) {
                        return true;
                    }

                    @Override
                    public boolean onScroll(MotionEvent e1, MotionEvent e2,
                                            float distanceX, float distanceY) {
                        if (zoom > MIN_ZOOM && !scaleDetector.isInProgress()) {
                            transX -= distanceX;
                            transY -= distanceY;
                            applyMatrix();
                            return true;
                        }
                        return false;
                    }

                    @Override
                    public boolean onDoubleTap(MotionEvent e) {
                        if (bitmap == null) return false;
                        if (zoom > MIN_ZOOM + 0.01f) {
                            zoom = MIN_ZOOM;
                        } else {
                            float oldZoom = zoom;
                            zoom = DOUBLE_TAP_ZOOM;
                            float ratio = zoom / oldZoom;
                            transX = e.getX() - (e.getX() - transX) * ratio;
                            transY = e.getY() - (e.getY() - transY) * ratio;
                        }
                        applyMatrix();
                        return true;
                    }
                });
    }

    /** يعيّن الصورة ويعيد التكبير إلى وضع الملاءمة. */
    public void setBitmap(Bitmap bmp) {
        bitmap = bmp;
        zoom = MIN_ZOOM;
        fitted = false;
        setImageBitmap(bmp);
        if (getWidth() > 0 && getHeight() > 0) {
            fitCenter();
            applyMatrix();
        } else {
            requestLayout();
            invalidate();
        }
    }

    public Bitmap getBitmap() {
        return bitmap;
    }

    public float getZoom() {
        return zoom;
    }

    public void resetZoom() {
        zoom = MIN_ZOOM;
        fitCenter();
        applyMatrix();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        // إن لم يُفرض ارتفاع صريح، نأخذ نسبة أبعاد الصورة (مفيد داخل ScrollView).
        if (bitmap != null
                && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY
                && getMeasuredWidth() > 0 && bitmap.getWidth() > 0) {
            int w = getMeasuredWidth();
            int h = Math.round((float) w * bitmap.getHeight() / bitmap.getWidth());
            int maxH = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.AT_MOST
                    ? MeasureSpec.getSize(heightMeasureSpec) : h;
            setMeasuredDimension(w, Math.min(h, Math.max(maxH, 1)));
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (bitmap != null && w > 0 && h > 0) {
            if (!fitted || zoom <= MIN_ZOOM) fitCenter();
            applyMatrix();
        }
    }

    private void fitCenter() {
        if (bitmap == null || getWidth() == 0 || getHeight() == 0) return;
        float scale = fitScale();
        transX = (getWidth() - bitmap.getWidth() * scale) / 2f;
        transY = (getHeight() - bitmap.getHeight() * scale) / 2f;
        fitted = true;
    }

    private float fitScale() {
        if (bitmap == null || bitmap.getWidth() == 0 || bitmap.getHeight() == 0) return 1f;
        return Math.min((float) getWidth() / bitmap.getWidth(),
                (float) getHeight() / bitmap.getHeight());
    }

    private void applyMatrix() {
        if (bitmap == null || getWidth() == 0 || getHeight() == 0) return;
        if (!fitted) fitCenter();
        float scale = fitScale() * zoom;
        float scaledW = bitmap.getWidth() * scale;
        float scaledH = bitmap.getHeight() * scale;
        transX = clampTranslation(transX, scaledW, getWidth());
        transY = clampTranslation(transY, scaledH, getHeight());
        matrix.reset();
        matrix.setScale(scale, scale);
        matrix.postTranslate(transX, transY);
        setImageMatrix(matrix);
        invalidate();
    }

    private static float clampTranslation(float trans, float scaled, float viewSize) {
        if (scaled <= viewSize) return (viewSize - scaled) / 2f;
        return clamp(trans, viewSize - scaled, 0f);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (bitmap == null) return super.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                // عند التكبير أو القرص بإصبعين: لا تدع ScrollView يسرق اللمس
                if ((zoom > MIN_ZOOM + 0.01f || event.getPointerCount() > 1)
                        && getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if ((zoom > MIN_ZOOM + 0.01f || event.getPointerCount() > 1)
                        && getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                break;
            default:
                break;
        }
        boolean handled = scaleDetector.onTouchEvent(event);
        handled = gestureDetector.onTouchEvent(event) || handled;
        return handled || super.onTouchEvent(event);
    }
}
