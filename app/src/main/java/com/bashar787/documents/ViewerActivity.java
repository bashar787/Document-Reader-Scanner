package com.bashar787.documents;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.text.Html;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * قارئ الملفات: PDF بصفحات وتكبير ووضع ليلي، PPTX/DOCX/XLSX عبر Ooxml،
 * نصوص وصور، ورسائل عربية واضحة للتنسيقات القديمة/غير المعروفة.
 * يفتح من extra "uri"/"name" أو ACTION_VIEW أو ACTION_SEND.
 */
public class ViewerActivity extends Activity {

    private static final int TEXT_LIMIT_BYTES = 2 * 1024 * 1024;
    private static final int PDF_RENDER_WIDTH = 1600;
    private static final int PDF_RENDER_MAX_HEIGHT = 2600;
    private static final int MAX_XLSX_ROWS_PER_SHEET = 1000;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private Uri uri;
    private String name = "ملف";
    private String ext = "";
    private String mime = "application/octet-stream";

    private LinearLayout root;
    private LinearLayout actionsBar;
    private FrameLayout content;

    // حالة PDF
    private final Object pdfLock = new Object();
    private ParcelFileDescriptor pdfFd;
    private PdfRenderer pdfRenderer;
    private int pdfPageCount;
    private int pdfPage;
    private boolean pdfNight;
    private boolean pdfClosed;
    private int pdfRenderGen;
    private ZoomImageView pdfView;
    private TextView pdfIndicator;
    private Button pdfPrev;
    private Button pdfNext;
    private Button pdfNightButton;
    private Bitmap pdfBitmap;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        resolveIntent();
        buildShell();

        if (uri == null) {
            showMessage("لا يوجد ملف",
                    "لم يصل إلى القارئ أي ملف لفتحه. ارجع واختر ملفاً من المكتبة أو من ملفات الجهاز.",
                    false);
            return;
        }

        boolean persistable = false;
        try {
            int flags = getIntent().getFlags()
                    & (Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            if (flags != 0) {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
                persistable = true;
            }
        } catch (Exception ignored) {
            // ليست كل الـ Uri قابلة للحفظ الدائم؛ الفتح الحالي يكفي
        }
        // لا نضيف للمكتبة ملفاً بصلاحية مؤقتة فقط (كملف واتساب): صلاحيته
        // تنتهي بإغلاق هذه الشاشة فيصير مدخل المكتبة ميتاً لا يُفتح.
        // ملفاتنا الداخلية وملفات المنتقي (صلاحية دائمة) تدخل كالمعتاد.
        if (persistable || hasDurableAccess(uri)) {
            Library.touch(this, uri.toString(), name, ext.isEmpty() ? mime : ext);
        }

        dispatch();
    }

    /** هل يبقى الوصول لهذا الـ Uri صالحاً بعد إغلاق الشاشة؟ */
    private boolean hasDurableAccess(Uri candidate) {
        if (FileUtil.AUTHORITY.equals(candidate.getAuthority())
                || "file".equals(candidate.getScheme())) {
            return true;
        }
        try {
            for (android.content.UriPermission permission
                    : getContentResolver().getPersistedUriPermissions()) {
                if (permission.isReadPermission()
                        && candidate.equals(permission.getUri())) {
                    return true;
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    // ------------------------------------------------------------------ Intent

    private void resolveIntent() {
        Intent intent = getIntent();
        String uriExtra = intent.getStringExtra("uri");
        String nameExtra = intent.getStringExtra("name");
        String intentType = intent.getType();

        if (uriExtra != null && !uriExtra.isEmpty()) {
            uri = Uri.parse(uriExtra);
        } else if (Intent.ACTION_SEND.equals(intent.getAction())) {
            try {
                @SuppressWarnings("deprecation")
                Uri stream = (Uri) intent.getParcelableExtra(Intent.EXTRA_STREAM);
                uri = stream;
            } catch (Exception ignored) {
                uri = null;
            }
        } else if (intent.getData() != null) {
            uri = intent.getData();
        }

        if (nameExtra != null && !nameExtra.isEmpty()) {
            name = nameExtra;
        } else if (uri != null) {
            String dn = FileUtil.displayName(this, uri);
            if (dn != null && !dn.isEmpty()) name = dn;
        }

        ext = FileUtil.extension(name);

        String resolverType = null;
        if (uri != null) {
            try {
                resolverType = getContentResolver().getType(uri);
            } catch (Exception ignored) {
            }
        }
        if (ext.isEmpty()) ext = extFromMime(firstNonEmpty(intentType, resolverType));

        if (!ext.isEmpty()) {
            mime = FileUtil.mimeFor(ext);
            // mimeFor يعيد text/plain للنصوص؛ حافظ على نوع html إن عُرف
            if (("html".equals(ext) || "htm".equals(ext))) mime = "text/html";
        } else {
            mime = firstNonEmpty(intentType, resolverType);
            if (mime == null) mime = "application/octet-stream";
        }
    }

    private static String firstNonEmpty(String a, String b) {
        if (a != null && !a.isEmpty() && !"application/octet-stream".equals(a)) return a;
        if (b != null && !b.isEmpty()) return b;
        return a;
    }

    private static String extFromMime(String type) {
        if (type == null) return "";
        switch (type) {
            case "application/pdf": return "pdf";
            case "application/vnd.openxmlformats-officedocument.presentationml.presentation":
                return "pptx";
            case "application/vnd.openxmlformats-officedocument.wordprocessingml.document":
                return "docx";
            case "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet":
                return "xlsx";
            case "application/vnd.ms-powerpoint": return "ppt";
            case "application/msword": return "doc";
            case "application/vnd.ms-excel": return "xls";
            case "text/html": return "html";
            case "text/csv": return "csv";
            case "application/json": return "json";
            case "text/xml": case "application/xml": return "xml";
            case "text/plain": return "txt";
            case "image/jpeg": return "jpg";
            case "image/png": return "png";
            case "image/webp": return "webp";
            case "image/gif": return "gif";
            case "image/bmp": return "bmp";
            default:
                if (type.startsWith("image/")) return "jpg";
                if (type.startsWith("text/")) return "txt";
                return "";
        }
    }

    // ------------------------------------------------------------------ هيكل الشاشة

    private void buildShell() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(Ui.bg(this));
        int pad = Ui.dp(this, 14);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText(name);
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.text(this));
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        HorizontalScrollView actionsScroll = new HorizontalScrollView(this);
        actionsScroll.setHorizontalScrollBarEnabled(false);
        actionsBar = new LinearLayout(this);
        actionsBar.setOrientation(LinearLayout.HORIZONTAL);
        actionsBar.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
        actionsScroll.addView(actionsBar, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(actionsScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        setDefaultActions(false);
    }

    private Button smallGhost(String label, View.OnClickListener click) {
        Button b = Ui.ghostButton(this, label, click);
        b.setTextSize(14);
        b.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        return b;
    }

    private void setActions(Button... buttons) {
        actionsBar.removeAllViews();
        for (int i = 0; i < buttons.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.setMarginStart(Ui.dp(this, 8));
            actionsBar.addView(buttons[i], lp);
        }
    }

    private void setDefaultActions(boolean withPrint) {
        Button share = smallGhost("مشاركة", v -> {
            if (uri != null) FileUtil.shareUri(this, uri, mime);
        });
        Button external = smallGhost("فتح خارجي", v -> {
            if (uri != null) FileUtil.openExternal(this, uri, mime);
        });
        if (withPrint) {
            Button print = smallGhost("طباعة", v -> {
                if (uri != null) FileUtil.printPdf(this, uri, name);
            });
            setActions(share, print, external);
        } else {
            setActions(share, external);
        }
    }

    private void showLoading() {
        content.removeAllViews();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.addView(new ProgressBar(this));
        TextView t = Ui.body(this, "جارٍ التحميل…");
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 12), 0, 0);
        box.addView(t);
        content.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private LinearLayout showScroll() {
        content.removeAllViews();
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(inner, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return inner;
    }

    private void showMessage(String heading, String message, boolean withButtons) {
        LinearLayout inner = showScroll();
        LinearLayout card = Ui.card(this, inner);
        card.addView(Ui.heading(this, heading));
        card.addView(Ui.body(this, message));
        if (withButtons && uri != null) {
            Button external = Ui.primaryButton(this, "فتح بتطبيق خارجي",
                    v -> FileUtil.openExternal(this, uri, mime));
            Button share = Ui.ghostButton(this, "مشاركة",
                    v -> FileUtil.shareUri(this, uri, mime));
            card.addView(Ui.buttonRow(this, external, share));
        }
    }

    private void showError(String message) {
        showMessage("تعذر فتح الملف", message, true);
    }

    // ------------------------------------------------------------------ التوجيه حسب النوع

    private void dispatch() {
        switch (ext) {
            case "pdf":
                setDefaultActions(true);
                openPdf();
                break;
            case "pptx":
                loadPptx();
                break;
            case "docx":
                loadDocx();
                break;
            case "xlsx":
                loadXlsx();
                break;
            case "doc":
            case "ppt":
            case "xls":
                showMessage("تنسيق قديم غير مدعوم داخلياً",
                        "هذا الملف بصيغة قديمة (." + ext + ")، وهي غير مدعومة للعرض داخل "
                                + "«مستنداتي» في هذه النسخة. يمكنك فتحه بتطبيق خارجي أو مشاركته، "
                                + "أو تحويله إلى الصيغة الحديثة (." + ext + "x) ثم فتحه هنا.",
                        true);
                break;
            case "txt":
            case "md":
            case "csv":
            case "json":
            case "xml":
                loadText(false);
                break;
            case "html":
            case "htm":
                loadText(true);
                break;
            default:
                if (FileUtil.isImageExt(ext) || mime.startsWith("image/")) {
                    loadImage();
                } else if (mime.startsWith("text/")) {
                    loadText(false);
                } else {
                    showMessage("نوع ملف غير معروف",
                            "لا يعرف «مستنداتي» عرض هذا النوع من الملفات داخلياً"
                                    + (ext.isEmpty() ? "" : " (." + ext + ")")
                                    + ". جرّب فتحه بتطبيق خارجي أو مشاركته.",
                            true);
                }
                break;
        }
    }

    private InputStream openInput() throws IOException {
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) throw new IOException("تعذر فتح الملف");
        return in;
    }

    private boolean alive() {
        return !isFinishing() && !isDestroyed();
    }

    // ------------------------------------------------------------------ PDF

    private void openPdf() {
        showLoading();
        executor.execute(() -> {
            ParcelFileDescriptor fd = null;
            PdfRenderer renderer = null;
            try {
                fd = getContentResolver().openFileDescriptor(uri, "r");
                if (fd == null) throw new IOException("تعذر فتح الملف");
                renderer = new PdfRenderer(fd);
                int count = renderer.getPageCount();
                if (count <= 0) throw new IOException("الملف لا يحتوي صفحات");
                int start = Math.max(0, Math.min(Library.lastPage(this, uri.toString()), count - 1));
                ParcelFileDescriptor finalFd = fd;
                PdfRenderer finalRenderer = renderer;
                fd = null;
                renderer = null;
                main.post(() -> {
                    if (!alive()) {
                        closeQuietly(finalRenderer, finalFd);
                        return;
                    }
                    synchronized (pdfLock) {
                        pdfFd = finalFd;
                        pdfRenderer = finalRenderer;
                        pdfPageCount = count;
                        pdfPage = start;
                        pdfClosed = false;
                    }
                    buildPdfUi();
                    renderPdfPage();
                });
            } catch (Exception e) {
                closeQuietly(renderer, fd);
                main.post(() -> {
                    if (!alive()) return;
                    showMessage("تعذر فتح ملف PDF",
                            "قد يكون الملف محمياً بكلمة مرور أو تالفاً أو غير مكتمل التحميل. "
                                    + "جرّب فتحه بتطبيق خارجي؛ إن طلب كلمة مرور فأدخلها هناك.",
                            true);
                });
            }
        });
    }

    private void buildPdfUi() {
        content.removeAllViews();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        pdfView = new ZoomImageView(this);
        pdfView.setBackgroundColor(Ui.dark(this) ? 0xFF101A19 : 0xFFE3ECEA);
        box.addView(pdfView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        pdfIndicator = Ui.body(this, "");
        pdfIndicator.setGravity(Gravity.CENTER);
        pdfIndicator.setTypeface(Typeface.DEFAULT_BOLD);
        pdfPrev = Ui.ghostButton(this, "السابق", v -> goToPdfPage(pdfPage - 1));
        pdfNext = Ui.ghostButton(this, "التالي", v -> goToPdfPage(pdfPage + 1));
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        nav.setPadding(0, Ui.dp(this, 8), 0, 0);
        nav.addView(pdfPrev, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams indLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f);
        nav.addView(pdfIndicator, indLp);
        nav.addView(pdfNext, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(nav);

        Button goTo = smallGhost("انتقال لصفحة", v -> showGoToPageDialog());
        pdfNightButton = smallGhost("الوضع الليلي", v -> {
            pdfNight = !pdfNight;
            pdfNightButton.setText(pdfNight ? "الوضع النهاري" : "الوضع الليلي");
            renderPdfPage();
        });
        box.addView(Ui.buttonRow(this, goTo, pdfNightButton));

        content.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        updatePdfNav();
    }

    private void updatePdfNav() {
        if (pdfIndicator != null) {
            pdfIndicator.setText("صفحة " + (pdfPage + 1) + " من " + pdfPageCount);
        }
        if (pdfPrev != null) pdfPrev.setEnabled(pdfPage > 0);
        if (pdfNext != null) pdfNext.setEnabled(pdfPage < pdfPageCount - 1);
    }

    private void goToPdfPage(int page) {
        int target = Math.max(0, Math.min(page, pdfPageCount - 1));
        if (target == pdfPage && pdfBitmap != null) return;
        pdfPage = target;
        Library.saveLastPage(this, uri.toString(), pdfPage);
        updatePdfNav();
        renderPdfPage();
    }

    private void showGoToPageDialog() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setHint("رقم الصفحة (1 – " + pdfPageCount + ")");
        input.setText(String.valueOf(pdfPage + 1));
        input.setSelectAllOnFocus(true);
        int pad = Ui.dp(this, 20);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(pad, Ui.dp(this, 8), pad, 0);
        wrap.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("انتقال لصفحة")
                .setView(wrap)
                .setPositiveButton("انتقال", (d, w) -> {
                    try {
                        int page = Integer.parseInt(input.getText().toString().trim());
                        if (page < 1 || page > pdfPageCount) {
                            Ui.toast(this, "أدخل رقماً بين 1 و" + pdfPageCount);
                        } else {
                            goToPdfPage(page - 1);
                        }
                    } catch (NumberFormatException e) {
                        Ui.toast(this, "أدخل رقم صفحة صحيحاً");
                    }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void renderPdfPage() {
        final int pageIndex = pdfPage;
        final boolean night = pdfNight;
        final int gen = ++pdfRenderGen;
        executor.execute(() -> {
            Bitmap bmp = null;
            String error = null;
            synchronized (pdfLock) {
                if (pdfClosed || pdfRenderer == null) return;
                PdfRenderer.Page page = null;
                try {
                    page = pdfRenderer.openPage(pageIndex);
                    int pw = Math.max(1, page.getWidth());
                    int ph = Math.max(1, page.getHeight());
                    int w = PDF_RENDER_WIDTH;
                    int h = Math.round((float) w * ph / pw);
                    if (h > PDF_RENDER_MAX_HEIGHT) {
                        h = PDF_RENDER_MAX_HEIGHT;
                        w = Math.max(1, Math.round((float) h * pw / ph));
                    }
                    bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    bmp.eraseColor(Color.WHITE);
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    if (night) bmp = invertBitmap(bmp);
                } catch (Exception e) {
                    error = "تعذر رسم هذه الصفحة؛ قد يكون الملف تالفاً جزئياً.";
                    if (bmp != null) {
                        bmp.recycle();
                        bmp = null;
                    }
                } finally {
                    if (page != null) page.close();
                }
            }
            final Bitmap result = bmp;
            final String err = error;
            main.post(() -> {
                if (!alive() || gen != pdfRenderGen) {
                    if (result != null) result.recycle();
                    return;
                }
                if (err != null) {
                    Ui.toast(this, err);
                    return;
                }
                if (result != null && pdfView != null) {
                    Bitmap old = pdfBitmap;
                    pdfBitmap = result;
                    pdfView.setBitmap(result);
                    if (old != null && old != result) old.recycle();
                }
                updatePdfNav();
            });
        });
    }

    private static Bitmap invertBitmap(Bitmap src) {
        Bitmap out = Bitmap.createBitmap(src.getWidth(), src.getHeight(),
                Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint();
        ColorMatrix matrix = new ColorMatrix(new float[]{
                -1, 0, 0, 0, 255,
                0, -1, 0, 0, 255,
                0, 0, -1, 0, 255,
                0, 0, 0, 1, 0});
        paint.setColorFilter(new ColorMatrixColorFilter(matrix));
        canvas.drawBitmap(src, 0, 0, paint);
        src.recycle();
        return out;
    }

    private static void closeQuietly(PdfRenderer renderer, ParcelFileDescriptor fd) {
        try {
            if (renderer != null) renderer.close();
        } catch (Exception ignored) {
        }
        try {
            if (fd != null) fd.close();
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------ Office

    private void loadPptx() {
        showLoading();
        executor.execute(() -> {
            try (InputStream in = openInput()) {
                List<Ooxml.Slide> slides = Ooxml.parsePptx(in);
                main.post(() -> {
                    if (!alive()) return;
                    LinearLayout inner = showScroll();
                    inner.addView(Ui.mutedText(this,
                            "عرض لمحتوى الشرائح (نصوص وصور) وليس تنسيقاً مطابقاً للأصل. "
                                    + "قرّب بإصبعيك على الصور، وللعرض الكامل افتح الملف خارجياً."));
                    if (slides == null || slides.isEmpty()) {
                        LinearLayout card = Ui.card(this, inner);
                        card.addView(Ui.body(this, "لا توجد شرائح قابلة للعرض في هذا الملف."));
                        return;
                    }
                    for (Ooxml.Slide slide : slides) {
                        LinearLayout card = Ui.card(this, inner);
                        card.addView(Ui.heading(this, "شريحة " + slide.number));
                        boolean hasText = false;
                        if (slide.lines != null) {
                            for (String line : slide.lines) {
                                if (line == null || line.trim().isEmpty()) continue;
                                hasText = true;
                                TextView t = Ui.body(this, line.trim());
                                t.setTextIsSelectable(true);
                                t.setPadding(0, 0, 0, Ui.dp(this, 6));
                                card.addView(t);
                            }
                        }
                        if (!hasText) {
                            card.addView(Ui.mutedText(this, "(لا نص في هذه الشريحة)"));
                        }
                        addImages(card, slide.images);
                    }
                });
            } catch (Exception e) {
                main.post(() -> {
                    if (alive()) showError("تعذر قراءة ملف العرض التقديمي؛ قد يكون تالفاً "
                            + "أو محمياً أو بصيغة غير مدعومة. جرّب فتحه بتطبيق خارجي.");
                });
            }
        });
    }

    private void loadDocx() {
        showLoading();
        executor.execute(() -> {
            try (InputStream in = openInput()) {
                Ooxml.Doc doc = Ooxml.parseDocx(in);
                main.post(() -> {
                    if (!alive()) return;
                    LinearLayout inner = showScroll();
                    inner.addView(Ui.mutedText(this,
                            "عرض لنص المستند وصوره بترتيبها، دون التنسيق المطابق للأصل."));
                    LinearLayout card = Ui.card(this, inner);
                    boolean hasText = false;
                    if (doc != null && doc.blocks != null) {
                        for (String block : doc.blocks) {
                            if (block == null || block.trim().isEmpty()) continue;
                            hasText = true;
                            TextView t = Ui.body(this, block.trim());
                            t.setTextIsSelectable(true);
                            t.setPadding(0, 0, 0, Ui.dp(this, 8));
                            card.addView(t);
                        }
                    }
                    if (!hasText) {
                        card.addView(Ui.mutedText(this, "(لا نص قابل للعرض في هذا المستند)"));
                    }
                    if (doc != null && doc.images != null && !doc.images.isEmpty()) {
                        LinearLayout imgCard = Ui.card(this, inner);
                        imgCard.addView(Ui.heading(this, "صور المستند"));
                        addImages(imgCard, doc.images);
                    }
                });
            } catch (Exception e) {
                main.post(() -> {
                    if (alive()) showError("تعذر قراءة ملف المستند؛ قد يكون تالفاً "
                            + "أو محمياً أو بصيغة غير مدعومة. جرّب فتحه بتطبيق خارجي.");
                });
            }
        });
    }

    private void loadXlsx() {
        showLoading();
        executor.execute(() -> {
            try (InputStream in = openInput()) {
                List<Ooxml.Sheet> sheets = Ooxml.parseXlsx(in);
                main.post(() -> {
                    if (!alive()) return;
                    LinearLayout inner = showScroll();
                    inner.addView(Ui.mutedText(this,
                            "عرض لقيم الخلايا كما هي محفوظة في الملف، دون تنسيق أو صيغ محسوبة. "
                                    + "مرّر أفقياً داخل كل ورقة عند الحاجة."));
                    if (sheets == null || sheets.isEmpty()) {
                        LinearLayout card = Ui.card(this, inner);
                        card.addView(Ui.body(this, "لا توجد أوراق قابلة للعرض في هذا الملف."));
                        return;
                    }
                    for (Ooxml.Sheet sheet : sheets) {
                        inner.addView(Ui.heading(this,
                                sheet.name == null || sheet.name.isEmpty() ? "ورقة" : sheet.name));
                        LinearLayout card = Ui.card(this, inner);
                        if (sheet.rows == null || sheet.rows.isEmpty()) {
                            card.addView(Ui.mutedText(this, "(ورقة فارغة)"));
                            continue;
                        }
                        StringBuilder sb = new StringBuilder();
                        int shown = Math.min(sheet.rows.size(), MAX_XLSX_ROWS_PER_SHEET);
                        for (int i = 0; i < shown; i++) {
                            List<String> row = sheet.rows.get(i);
                            if (row != null) {
                                for (int j = 0; j < row.size(); j++) {
                                    if (j > 0) sb.append(" | ");
                                    String cell = row.get(j);
                                    sb.append(cell == null ? "" : cell.replace('\n', ' '));
                                }
                            }
                            if (i < shown - 1) sb.append('\n');
                        }
                        TextView t = Ui.body(this, sb.toString());
                        t.setTypeface(Typeface.MONOSPACE);
                        t.setTextSize(13);
                        t.setTextIsSelectable(true);
                        t.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
                        HorizontalScrollView hscroll = new HorizontalScrollView(this);
                        hscroll.addView(t, new HorizontalScrollView.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT));
                        card.addView(hscroll);
                        if (sheet.rows.size() > shown) {
                            card.addView(Ui.mutedText(this,
                                    "عُرضت أول " + shown + " صفاً من " + sheet.rows.size()
                                            + " صفاً؛ افتح الملف خارجياً لرؤية الباقي."));
                        }
                    }
                });
            } catch (Exception e) {
                main.post(() -> {
                    if (alive()) showError("تعذر قراءة ملف الجدول؛ قد يكون تالفاً "
                            + "أو محمياً أو بصيغة غير مدعومة. جرّب فتحه بتطبيق خارجي.");
                });
            }
        });
    }

    /** يضيف صوراً مضمّنة (byte[]) مصغّرة بأمان إلى بطاقة. */
    private void addImages(LinearLayout card, List<byte[]> images) {
        if (images == null) return;
        for (byte[] data : images) {
            if (data == null || data.length == 0) continue;
            Bitmap bmp = decodeBytesScaled(data, 1200);
            if (bmp == null) continue;
            ZoomImageView iv = new ZoomImageView(this);
            iv.setBitmap(bmp);
            iv.setAdjustViewBounds(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 260));
            lp.topMargin = Ui.dp(this, 8);
            card.addView(iv, lp);
        }
    }

    private static Bitmap decodeBytesScaled(byte[] data, int maxDim) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sample = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ نص وصورة

    private void loadText(boolean html) {
        showLoading();
        executor.execute(() -> {
            try (InputStream in = openInput()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[64 * 1024];
                int total = 0;
                boolean truncated = false;
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (total + n > TEXT_LIMIT_BYTES) {
                        out.write(buf, 0, TEXT_LIMIT_BYTES - total);
                        truncated = true;
                        break;
                    }
                    out.write(buf, 0, n);
                    total += n;
                }
                String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
                if (html) {
                    text = Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY).toString();
                    text = text.replaceAll("\n{3,}", "\n\n").trim();
                }
                final String shown = text;
                final boolean wasTruncated = truncated;
                main.post(() -> {
                    if (!alive()) return;
                    LinearLayout inner = showScroll();
                    if (wasTruncated) {
                        inner.addView(Ui.mutedText(this,
                                "الملف كبير؛ يُعرض أول ٢ ميغابايت فقط منه."));
                    }
                    LinearLayout card = Ui.card(this, inner);
                    TextView t = Ui.body(this,
                            shown.isEmpty() ? "(ملف فارغ)" : shown);
                    t.setTextIsSelectable(true);
                    if ("csv".equals(ext) || "json".equals(ext) || "xml".equals(ext)) {
                        t.setTypeface(Typeface.MONOSPACE);
                        t.setTextSize(13);
                    }
                    card.addView(t);
                });
            } catch (Exception e) {
                main.post(() -> {
                    if (alive()) showError("تعذر قراءة هذا الملف النصي؛ قد يكون تالفاً "
                            + "أو لم تعد صلاحية الوصول إليه متاحة.");
                });
            }
        });
    }

    private void loadImage() {
        showLoading();
        executor.execute(() -> {
            try {
                Bitmap bmp = FileUtil.decodeBitmap(this, uri, 2400);
                main.post(() -> {
                    if (!alive()) {
                        bmp.recycle();
                        return;
                    }
                    content.removeAllViews();
                    ZoomImageView iv = new ZoomImageView(this);
                    iv.setBitmap(bmp);
                    content.addView(iv, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
                    content.addView(Ui.mutedText(this,
                            "قرّب بإصبعيك للتكبير، وانقر مرتين للتبديل بين الملاءمة والتكبير."),
                            new FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
                });
            } catch (Exception e) {
                main.post(() -> {
                    if (alive()) showError("تعذر عرض هذه الصورة؛ قد تكون تالفة "
                            + "أو بصيغة غير مدعومة. جرّب فتحها بتطبيق خارجي.");
                });
            }
        });
    }

    @Override
    protected void onDestroy() {
        pdfRenderGen++;
        synchronized (pdfLock) {
            pdfClosed = true;
            closeQuietly(pdfRenderer, pdfFd);
            pdfRenderer = null;
            pdfFd = null;
        }
        if (pdfView != null) pdfView.setImageBitmap(null);
        if (pdfBitmap != null) {
            pdfBitmap.recycle();
            pdfBitmap = null;
        }
        executor.shutdownNow();
        super.onDestroy();
    }
}
