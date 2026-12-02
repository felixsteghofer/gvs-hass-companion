package org.example.dahoam;
import android.content.*;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

final class Widgets {
    /** Tags of a card's name row and name; the detail view moves the name into the page title and hides the row. */
    static final String DETAIL_HEADER="detail-header", DETAIL_TITLE="detail-title";

    static int BG=0xfff8f9fb, PANEL=0xffffffff, TEXT=0xff22272e, MUTED=0xff717981, CYAN=0xff009fc7, LINE=0xffe4e8ec, BLUE=0xff4b7da5,
            AMBER=0xffed9c20, GREEN=0xff4c9573;
    static int NAV=0xffe5f4fa;
    static boolean dark;
    static void theme(boolean value) {
        dark=value;
        BG=value?0xff141a21:0xfff8f9fb;
        PANEL=value?0xff202934:0xffffffff;
        TEXT=value?0xfff0f4f8:0xff22272e;
        MUTED=value?0xffaab8c5:0xff717981;
        CYAN=value?0xff4bc5df:0xff009fc7;
        LINE=value?0xff354351:0xffe4e8ec;
        BLUE=value?0xff82b1dc:0xff4b7da5;
        AMBER=value?0xffffbf59:0xffed9c20;
        GREEN=value?0xff7bc9a4:0xff4c9573;
        NAV=value?0xff183b4a:0xffe5f4fa;
    }

    static int dp(Context c, float n) {
        return Math.round(n*c.getResources().getDisplayMetrics().density);
    }

    static android.app.AlertDialog.Builder settingsDialog(Context c) {
        int style=c.getResources().getIdentifier(dark?"DahoamDarkSettingsDialog":"DahoamLightSettingsDialog", "style", c.getPackageName());
        return new android.app.AlertDialog.Builder(c, style);
    }

    static GradientDrawable bg(int color, int radius) {
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    static GradientDrawable outline(int color, int radius) {
        GradientDrawable d=bg(color, radius);
        d.setStroke(1, LINE);
        return d;
    }

    static float readableSize(float size) {
        return size<=12?16:size<=15?size+4:size<=20?size+3:size+2;
    }

    static String physicalButtonLabel(int number) {
        switch (number) {
            case 1: return "Taste oben";
            case 2: return "Taste rechts";
            case 3: return "Taste unten";
            case 4: return "Taste links";
            default: throw new IllegalArgumentException("Button index");
        }
    }

    static TextView text(Context c, String s, float size, int color) {
        TextView t=new TextView(c);
        t.setText(s);
        t.setTextSize(readableSize(size));
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        t.setFontFeatureSettings("tnum");
        t.setIncludeFontPadding(false);
        return t;
    }

    /**
     * Shrink the text just enough that its longest word fits on one line, so names like "Hauswirtschaftsraum" are not
     * broken mid-word (the panel has no German hyphenation data). Never below 60 % of the original size.
     */
    static void fitLongestWord(TextView view) {
        float original=view.getTextSize();
        view.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob)->{
            View parent=(View) view.getParent();
            int available=(parent==null?r-l:parent.getWidth()-parent.getPaddingLeft()-parent.getPaddingRight())-view.getPaddingLeft()
                    -view.getPaddingRight();
            if (available<=0) return;
            android.text.TextPaint paint=new android.text.TextPaint(view.getPaint());
            paint.setTextSize(original);
            float widest=0;
            for (String word:view.getText().toString().split("\\s+")) widest=Math.max(widest, paint.measureText(word));
            float size=widest>available?Math.max(original*.6f, original*available*.94f/widest):original;
            if (Math.abs(view.getTextSize()-size)>.5f) view.post(()->view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size));
        });
    }

    static TextView button(Context c, String s, Runnable r) {
        TextView b=text(c, s, 14, TEXT);
        b.setGravity(Gravity.CENTER);
        b.setIncludeFontPadding(true);
        b.setMinHeight(dp(c, 56));
        b.setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 10));
        b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x18009fc7), outline(PANEL, dp(c, 12)), null));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2, -2);
        p.rightMargin=dp(c, 8);
        p.topMargin=dp(c, 2);
        p.bottomMargin=dp(c, 2);
        b.setLayoutParams(p);
        b.setOnClickListener(v->r.run());
        return b;
    }

    static FrameLayout iconButton(Context c, String icon, int tint, int size, String label, Runnable action) {
        FrameLayout target=new FrameLayout(c);
        target.addView(Icons.view(c, icon, tint, size, false), new FrameLayout.LayoutParams(dp(c, size), dp(c, size), Gravity.CENTER));
        target.setContentDescription(label);
        target.setTooltipText(label);
        target.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x22009fc7), null, bg(0xffffffff, dp(c, 12))));
        target.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(c, 56), dp(c, 56));
        lp.leftMargin=dp(c, 8);
        target.setLayoutParams(lp);
        return target;
    }

    /**
     * A 56 dp page-header button (menu, back) with its icon at 26 dp in the middle. Icons draw across their whole view, so
     * a full-size icon would get thick strokes with soft, visibly stepped diagonal edges.
     */
    static FrameLayout headerButton(Context c, String icon, String label, Runnable action) {
        FrameLayout target=new FrameLayout(c);
        target.addView(Icons.view(c, icon, MUTED, 26, false), new FrameLayout.LayoutParams(dp(c, 26), dp(c, 26), Gravity.CENTER));
        target.setContentDescription(label);
        target.setTooltipText(label);
        target.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x22009fc7), bg(PANEL, dp(c, 12)), null));
        target.setOnClickListener(v->action.run());
        return target;
    }

    static TextView primary(Context c, String label, Runnable action) {
        TextView b=button(c, label, action);
        b.setTextColor(0xffffffff);
        b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x22ffffff), bg(CYAN, dp(c, 12)), null));
        return b;
    }

    static LinearLayout column(Context c) {
        LinearLayout l=new LinearLayout(c);
        l.setOrientation(1);
        return l;
    }

    // Nested weighted rows must not perform the unconstrained baseline-measurement pass.
    static LinearLayout row(Context c) {
        LinearLayout l=new ContentRow(c);
        l.setBaselineAligned(false);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    // Android 8's weighted width pass can grow children after choosing the row height.
    // Include final heights and the clearance used by CENTER_VERTICAL (which applies
    // topMargin - bottomMargin), or asymmetric margins can still cut off the top.
    private static final class ContentRow extends LinearLayout {
        ContentRow(Context c) {
            super(c);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, heightSpec);
            if (getOrientation()!=HORIZONTAL||MeasureSpec.getMode(heightSpec)==MeasureSpec.EXACTLY) return;
            int tallest=0;
            for (int i=0;i<getChildCount();i++) {
                View child=getChildAt(i);
                if (child.getVisibility()==GONE) continue;
                LinearLayout.LayoutParams p=(LinearLayout.LayoutParams) child.getLayoutParams();
                int gravity=p.gravity<0?getGravity():p.gravity;
                int margins=(gravity&Gravity.VERTICAL_GRAVITY_MASK)==Gravity.CENTER_VERTICAL?2*Math.max(p.topMargin, p.bottomMargin)
                        :p.topMargin+p.bottomMargin;
                tallest=Math.max(tallest, child.getMeasuredHeight()+margins);
            }
            int needed=Math.max(getSuggestedMinimumHeight(), tallest+getPaddingTop()+getPaddingBottom());
            int height=resolveSize(needed, heightSpec);
            if (height>getMeasuredHeight()) super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        }
    }

    static LinearLayout card(Context c) {
        LinearLayout l=column(c);
        l.setPadding(dp(c, 18), dp(c, 18), dp(c, 18), dp(c, 18));
        l.setBackground(outline(PANEL, dp(c, 16)));
        return l;
    }

    static void appendSettingsCard(LinearLayout content, LinearLayout panel) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin=dp(content.getContext(), 16);
        content.addView(panel, lp);
    }

    static void settingsSection(LinearLayout parent, String title) {
        Context c=parent.getContext();
        gap(parent, 20);
        View divider=new View(c);
        divider.setBackgroundColor(LINE);
        parent.addView(divider, new LinearLayout.LayoutParams(-1, dp(c, 1)));
        gap(parent, 16);
        TextView label=text(c, title, 18, TEXT);
        label.setTypeface(null, Typeface.BOLD);
        parent.addView(label);
        gap(parent, 12);
    }

    static void settingsLabel(LinearLayout parent, String title) {
        gap(parent, 12);
        parent.addView(text(parent.getContext(), title, 14, MUTED));
        gap(parent, 6);
    }

    static void styleSettingsField(EditText field) {
        Context c=field.getContext();
        field.setTextColor(TEXT);
        field.setHintTextColor(MUTED);
        field.setBackground(outline(BG, dp(c, 10)));
        field.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        field.setMinHeight(dp(c, 56));
    }

    static void gap(LinearLayout l, int n) {
        View v=new View(l.getContext());
        l.addView(v, new LinearLayout.LayoutParams(1, dp(l.getContext(), n)));
    }
}
