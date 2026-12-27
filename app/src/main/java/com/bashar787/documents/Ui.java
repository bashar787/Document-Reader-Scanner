package com.bashar787.documents;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** أدوات واجهة برمجية مشتركة: أخضر مزرقّ #0F766E + كهرماني، بطاقات مستديرة، وضع داكن للنظام. */
public final class Ui {
    private Ui() {}

    public static final int TEAL = 0xFF0F766E;
    public static final int TEAL_DARK = 0xFF0B5A54;
    public static final int AMBER = 0xFFF59E0B;

    public static boolean dark(Activity a) {
        int mode = a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    public static int bg(Activity a)      { return dark(a) ? 0xFF0B1514 : 0xFFF3F7F6; }
    public static int cardBg(Activity a)  { return dark(a) ? 0xFF16211F : 0xFFFFFFFF; }
    public static int text(Activity a)    { return dark(a) ? 0xFFE8F1EF : 0xFF12312E; }
    public static int muted(Activity a)   { return dark(a) ? 0xFF9DB8B3 : 0xFF5C7470; }
    public static int border(Activity a)  { return dark(a) ? 0xFF27403C : 0xFFD7E4E1; }

    public static int dp(Activity a, float v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable rounded(int fill, int stroke, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radiusPx);
        if (stroke != 0) d.setStroke(1, stroke);
        return d;
    }

    /** جذر شاشة: تمرير عمودي بخلفية التطبيق، يعيد الحاوية الداخلية. */
    public static LinearLayout screen(Activity a, String title) {
        ScrollView scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(bg(a));
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(a, 16);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        a.setContentView(scroll);
        if (title != null) root.addView(title(a, title));
        return root;
    }

    public static TextView title(Activity a, String s) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(24);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(text(a));
        t.setPadding(0, 0, 0, dp(a, 12));
        return t;
    }

    public static TextView heading(Activity a, String s) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(17);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(TEAL);
        t.setPadding(0, dp(a, 14), 0, dp(a, 6));
        return t;
    }

    public static TextView body(Activity a, String s) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(15);
        t.setTextColor(text(a));
        t.setLineSpacing(0, 1.25f);
        return t;
    }

    public static TextView mutedText(Activity a, String s) {
        TextView t = body(a, s);
        t.setTextColor(muted(a));
        t.setTextSize(13);
        return t;
    }

    /** بطاقة مستديرة بحواف، تُضاف إلى الأب وتُعاد لتعبئتها. */
    public static LinearLayout card(Activity a, ViewGroup parent) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(rounded(cardBg(a), border(a), dp(a, 14)));
        int pad = dp(a, 14);
        c.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(a, 10);
        parent.addView(c, lp);
        return c;
    }

    public static Button primaryButton(Activity a, String s, View.OnClickListener click) {
        Button b = new Button(a);
        b.setText(s);
        b.setTextSize(16);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        b.setBackground(rounded(TEAL, 0, dp(a, 12)));
        b.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
        if (click != null) b.setOnClickListener(click);
        return b;
    }

    public static Button amberButton(Activity a, String s, View.OnClickListener click) {
        Button b = primaryButton(a, s, click);
        b.setBackground(rounded(AMBER, 0, dp(a, 12)));
        b.setTextColor(0xFF2A1D00);
        return b;
    }

    public static Button ghostButton(Activity a, String s, View.OnClickListener click) {
        Button b = primaryButton(a, s, click);
        b.setBackground(rounded(cardBg(a), border(a), dp(a, 12)));
        b.setTextColor(text(a));
        return b;
    }

    /** صف أفقي من الأزرار بأوزان متساوية مع فراغات. */
    public static LinearLayout buttonRow(Activity a, Button... buttons) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < buttons.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.setMarginStart(dp(a, 8));
            row.addView(buttons[i], lp);
        }
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(a, 8);
        rowLp.bottomMargin = dp(a, 8);
        row.setLayoutParams(rowLp);
        return row;
    }

    public static void toast(Activity a, String s) {
        android.widget.Toast.makeText(a, s, android.widget.Toast.LENGTH_LONG).show();
    }
}
