package org.example.dahoam;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.*;
import org.json.*;
import static org.example.dahoam.Widgets.*;

/**
 * HA media player detail: now playing and transport on the left, volume and playback options on
 * the right, so the whole player fits the panel without scrolling. HA commands only.
 */
final class MediaControls extends LinearLayout {
    interface Host {
        boolean can(String action, JSONObject data);
        void send(String action, JSONObject data);
        void favorites();
        void interacting(boolean active);
        void refresh();
        /** Fills ``target`` with the current cover, or leaves it hidden. */
        void artwork(ImageView target);
        /** Dialog button for a long choice list (sources, sound modes); adds nothing when unsupported. */
        void options(LinearLayout target, String label, String service, String key, JSONArray choices, String current);
    }

    static final int VOLUME_STEP=5;
    private final Host host;
    private final JSONObject attrs;
    private final boolean busy;
    MediaControls(Context context, JSONObject state, boolean busy, boolean sonos, Host host) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.TOP);
        this.host=host;
        this.busy=busy;
        attrs=HaCommands.attrs(state);
        String raw=state.optString("state");
        boolean active=raw.equals("playing")||raw.equals("paused");
        LinearLayout left=column(context);
        addView(left, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout now=row(context);
        now.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout art=new FrameLayout(context);
        art.setBackground(bg((CYAN&0x00ffffff)|(dark?0x33000000:0x1f000000), dp(context, 18)));
        art.addView(Icons.view(context, "music", active?CYAN:MUTED, 44, false),
                new FrameLayout.LayoutParams(dp(context, 44), dp(context, 44), Gravity.CENTER));
        if (active) {
            ImageView cover=new ImageView(context);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setClipToOutline(true);
            cover.setBackground(bg(PANEL, dp(context, 18)));
            cover.setContentDescription("Albumcover");
            art.addView(cover, new FrameLayout.LayoutParams(-1, -1));
            host.artwork(cover);
        }
        now.addView(art, new LinearLayout.LayoutParams(dp(context, 112), dp(context, 112)));
        LinearLayout info=column(context);
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(0, -2, 1);
        ip.leftMargin=dp(context, 18);
        now.addView(info, ip);
        TextView track=text(context, MediaPresentation.title(state), 24, TEXT);
        track.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        track.setMaxLines(2);
        track.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(track);
        String artist=attrs.optString("media_artist"), album=attrs.optString("media_album_name");
        if (active&&(!artist.isEmpty()||!album.isEmpty())) {
            gap(info, 4);
            TextView byline=text(context, artist+(artist.isEmpty()||album.isEmpty()?"":" · ")+album, 15, MUTED);
            byline.setMaxLines(2);
            byline.setEllipsize(android.text.TextUtils.TruncateAt.END);
            info.addView(byline);
        }
        LinearLayout badges=row(context);
        if (!MediaPresentation.title(state).equals(StateLabels.display(raw)))
            badges.addView(badge(context, StateLabels.display(raw), raw.equals("playing")?CYAN:MUTED));
        if (attrs.optBoolean("is_volume_muted")) badges.addView(badge(context, "Stumm", AMBER));
        if (!attrs.optString("source").isEmpty()) badges.addView(badge(context, attrs.optString("source"), MUTED));
        if (badges.getChildCount()>0) {
            gap(info, 10);
            info.addView(badges);
        }
        left.addView(now);
        gap(left, 22);
        LinearLayout playback=row(context);
        playback.setGravity(Gravity.CENTER_VERTICAL);
        boolean playing=raw.equals("playing");
        addIcon(playback, "previous", "Vorheriger Titel", "media_previous_track", new JSONObject(), false, false);
        addIcon(playback, playing?"pause":"play", playing?"Wiedergabe pausieren":"Wiedergabe starten", playing?"media_pause":"media_play",
                new JSONObject(), true, false);
        addIcon(playback, "next", "Nächster Titel", "media_next_track", new JSONObject(), false, false);
        addIcon(playback, "stop", "Wiedergabe stoppen", "media_stop", new JSONObject(), false, false);
        boolean shuffle=attrs.optBoolean("shuffle");
        if (attrs.has("shuffle")) addIcon(playback, "shuffle", shuffle?"Zufallswiedergabe ausschalten":"Zufallswiedergabe einschalten",
                "shuffle_set", json("shuffle", !shuffle), false, shuffle);
        if (attrs.has("repeat")) {
            String repeat=attrs.optString("repeat", "off"), next=MediaPresentation.nextRepeat(repeat);
            addIcon(playback, repeat.equals("one")?"repeat-one":"repeat", MediaPresentation.repeatLabel(repeat), "repeat_set", json("repeat", next),
                    false, !repeat.equals("off"));
        }
        left.addView(playback);
        if (sonos) {
            gap(left, 16);
            LinearLayout favorites=row(context);
            favorites.setGravity(Gravity.CENTER_VERTICAL);
            favorites.setMinimumHeight(dp(context, 56));
            favorites.setPadding(dp(context, 16), dp(context, 6), dp(context, 20), dp(context, 6));
            favorites.setBackground(new RippleDrawable(ColorStateList.valueOf(0x18009fc7), outline(PANEL, dp(context, 12)), null));
            favorites.addView(Icons.view(context, "heart", CYAN, 24, false));
            TextView label=text(context, "Sonos-Favoriten", 14, TEXT);
            label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin=dp(context, 8);
            favorites.addView(label, lp);
            favorites.setContentDescription("Sonos-Favoriten auswählen");
            favorites.setClickable(true);
            favorites.setOnClickListener(v->host.favorites());
            favorites.setEnabled(!busy);
            favorites.setAlpha(busy?.4f:1);
            left.addView(favorites, new LinearLayout.LayoutParams(-2, -2));
        }
        LinearLayout right=column(context);
        // Narrower volume column and buttons keep all six transport buttons visible at 125 % control size.
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(dp(context, 340), -2);
        rp.leftMargin=dp(context, 24);
        if (host.can("volume_set", json("volume_level", .05))) volume(right);
        else {
            LinearLayout steps=row(context);
            stepButton(steps, "−", "Leiser", "volume_down", new JSONObject(), 0);
            stepButton(steps, "+", "Lauter", "volume_up", new JSONObject(), 8);
            mute(steps);
            if (steps.getChildCount()>0) {
                right.addView(text(context, "Lautstärke", 13, MUTED));
                gap(right, 6);
                right.addView(steps);
            }
        }
        host.options(right, "Klang", "select_sound_mode", "sound_mode", attrs.optJSONArray("sound_mode_list"), attrs.optString("sound_mode"));
        if (right.getChildCount()>0) addView(right, rp);
    }

    private TextView badge(Context c, String label, int color) {
        TextView b=text(c, label, 14, color==MUTED?TEXT:color);
        b.setPadding(dp(c, 12), dp(c, 5), dp(c, 12), dp(c, 5));
        b.setBackground(bg((color&0x00ffffff)|0x22000000, dp(c, 14)));
        b.setMaxLines(1);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2, -2);
        p.rightMargin=dp(c, 8);
        b.setLayoutParams(p);
        return b;
    }

    private TextView chip(Context c, String label, boolean active, Runnable action) {
        TextView chip=button(c, label, ()->{
            if (!active) action.run();
        });
        chip.setMinHeight(dp(c, 52));
        if (active) {
            chip.setTextColor(CYAN);
            chip.setBackground(bg(NAV, dp(c, 12)));
        }
        chip.setEnabled(!busy);
        chip.setAlpha(busy?.4f:1);
        chip.setContentDescription(label+(active?", aktiv":""));
        return chip;
    }

    private JSONObject json(String key, Object value) {
        JSONObject data=new JSONObject();
        try {
            data.put(key, value);
        } catch (Exception ignored) {
            Logs.ignored("MediaControls.json", ignored);
        }
        return data;
    }

    private void addIcon(LinearLayout row, String kind, String label, String action, JSONObject payload, boolean main, boolean on) {
        if (!host.can(action, payload)) return;
        Context c=getContext();
        FrameLayout touch=new FrameLayout(c);
        touch.addView(Icons.view(c, kind, main?Color.WHITE:on?Color.WHITE:TEXT, main?32:24, false),
                new FrameLayout.LayoutParams(dp(c, main?32:24), dp(c, main?32:24), Gravity.CENTER));
        touch.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22009fc7), bg(main||on?CYAN:NAV, dp(c, 44)), null));
        touch.setContentDescription(label);
        touch.setTooltipText(label);
        touch.setEnabled(!busy);
        touch.setAlpha(busy?.4f:1);
        touch.setOnClickListener(v->host.send(action, payload));
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(dp(c, main?80:56), dp(c, main?80:56));
        size.rightMargin=dp(c, 10);
        row.addView(touch, size);
    }

    private void stepButton(LinearLayout row, String symbol, String label, String action, JSONObject payload, int left) {
        if (!host.can(action, payload)) return;
        Context c=getContext();
        TextView b=button(c, symbol, ()->{
            host.send(action, payload);
            host.refresh();
        });
        b.setContentDescription(label);
        b.setTextSize(readableSize(24));
        b.setTextColor(CYAN);
        b.setBackground(bg(NAV, dp(c, 14)));
        b.setEnabled(!busy);
        b.setAlpha(busy?.4f:1);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0, dp(c, 60), 1);
        p.leftMargin=dp(c, row.getChildCount()==0?0:8);
        row.addView(b, p);
    }

    private void mute(LinearLayout row) {
        if (!(attrs.opt("is_volume_muted") instanceof Boolean)) return;
        boolean muted=attrs.optBoolean("is_volume_muted");
        JSONObject payload=json("is_volume_muted", !muted);
        if (!host.can("volume_mute", payload)) return;
        Context c=getContext();
        // Icon shows the current state: speaker with waves while audible, crossed-out speaker in amber while muted.
        FrameLayout b=new FrameLayout(c);
        b.addView(Icons.view(c, muted?"speaker-off":"speaker", muted?AMBER:CYAN, 28, false),
                new FrameLayout.LayoutParams(dp(c, 28), dp(c, 28), Gravity.CENTER));
        String label=muted?"Ton einschalten":"Stummschalten";
        b.setContentDescription(label);
        b.setTooltipText(label);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22009fc7),
                bg(muted?(AMBER&0x00ffffff)|0x22000000:NAV, dp(c, 14)), null));
        b.setOnClickListener(v->host.send("volume_mute", payload));
        b.setEnabled(!busy);
        b.setAlpha(busy?.4f:1);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0, dp(c, 60), 1);
        p.leftMargin=dp(c, row.getChildCount()==0?0:8);
        row.addView(b, p);
    }

    private void volume(LinearLayout target) {
        Context c=getContext();
        double reported=attrs.optDouble("volume_level", Double.NaN);
        int pct=MediaVolume.percent(reported);
        boolean known=pct>=0;
        LinearLayout top=row(c);
        TextView label=text(c, "Lautstärke", 14, MUTED);
        top.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        TextView value=text(c, known?pct+" %":"Unbekannt", 30, TEXT);
        top.addView(value);
        target.addView(top);
        QuietSeek slider=new QuietSeek(c);
        slider.setMax(1000);
        slider.setProgress(known?MediaVolume.position(pct):0);
        slider.setEnabled(known&&!busy);
        slider.setContentDescription("Lautstärke · 0 bis 100 Prozent");
        slider.setPadding(dp(c, 16), 0, dp(c, 16), 0);
        target.addView(slider, new LinearLayout.LayoutParams(-1, dp(c, 64)));
        LinearLayout steps=row(c);
        double level=attrs.optDouble("volume_level", Double.NaN);
        for (int direction:new int[]{-1, 1}) {
            double next=MediaVolume.step(level, direction, VOLUME_STEP);
            if (Double.isFinite(next)) stepButton(steps, direction<0?"−":"+", (direction<0?"Leiser":"Lauter")+" um "+VOLUME_STEP+" Prozent",
                    "volume_set", json("volume_level", next), 0);
        }
        mute(steps);
        if (steps.getChildCount()>0) target.addView(steps);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            boolean tracking;
            public void onStartTrackingTouch(SeekBar bar) {
                tracking=true;
                host.interacting(true);
            }
            public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                if (user) {
                    int percent=MediaVolume.at(progress);
                    value.setText(percent+" %");
                    if (!tracking) {
                        host.send("volume_set", json("volume_level", percent/100.));
                        host.refresh();
                    }
                }
            }
            public void onStopTrackingTouch(SeekBar bar) {
                tracking=false;
                host.interacting(false);
                if (!slider.cancelled) host.send("volume_set", json("volume_level", MediaVolume.at(bar.getProgress())/100.));
                host.refresh();
            }
        });
    }

    private static final class QuietSeek extends SeekBar {
        boolean cancelled;
        private final Paint paint=new Paint(3);
        QuietSeek(Context context) {
            super(context);
            setSplitTrack(false);
            setBackground(null);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked()==MotionEvent.ACTION_DOWN) cancelled=false;
            if (event.getActionMasked()==MotionEvent.ACTION_CANCEL) cancelled=true;
            return super.onTouchEvent(event);
        }

        @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setRangeInfo(android.view.accessibility.AccessibilityNodeInfo.RangeInfo.obtain(android.view.accessibility.AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,
                    0, 100, MediaVolume.at(getProgress())));
        }

        @Override public boolean performAccessibilityAction(int action, android.os.Bundle args) {
            if (!isEnabled()) return false;
            int pct=MediaVolume.at(getProgress());
            if (action==android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId()) {
                if (args==null) return false;
                float requested=args.getFloat(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, Float.NaN);
                if (!Float.isFinite(requested)||requested<0||requested>100) return false;
                pct=Math.round(requested);
            } else if (action==android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) pct++;
            else if (action==android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) pct--;
            else return super.performAccessibilityAction(action, args);
            applyPercent(pct);
            return true;
        }

        private void applyPercent(int percent) {
            setProgress(MediaVolume.position(percent));
            OnSeekBarChangeListener listener=changeListener;
            if (listener!=null) listener.onProgressChanged(this, getProgress(), true);
        }

        private OnSeekBarChangeListener changeListener;
        @Override public void setOnSeekBarChangeListener(OnSeekBarChangeListener listener) {
            changeListener=listener;
            super.setOnSeekBarChangeListener(listener);
        }

        @Override public boolean onKeyDown(int key, android.view.KeyEvent event) {
            if (isEnabled()&&(key==android.view.KeyEvent.KEYCODE_DPAD_LEFT||key==android.view.KeyEvent.KEYCODE_DPAD_RIGHT)) {
                applyPercent(MediaVolume.at(getProgress())+(key==android.view.KeyEvent.KEYCODE_DPAD_LEFT?-1:1));
                return true;
            }
            return super.onKeyDown(key, event);
        }

        @Override protected synchronized void onDraw(Canvas canvas) {
            float d=getResources().getDisplayMetrics().density, left=getPaddingLeft(), right=getWidth()-getPaddingRight(),
                    cy=getHeight()/2f, x=left+(right-left)*getProgress()/Math.max(1, getMax());
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(LINE);
            canvas.drawRoundRect(new RectF(left, cy-6*d, right, cy+6*d), 6*d, 6*d, paint);
            paint.setColor(isEnabled()?CYAN:MUTED);
            canvas.drawRoundRect(new RectF(left, cy-6*d, x, cy+6*d), 6*d, 6*d, paint);
            paint.setColor(PANEL);
            canvas.drawCircle(x, cy, 13*d, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3*d);
            paint.setColor(isEnabled()?CYAN:MUTED);
            canvas.drawCircle(x, cy, 12*d, paint);
            paint.setStyle(Paint.Style.FILL);
            if (isFocused()) {
                paint.setColor(CYAN);
                canvas.drawCircle(x, cy, 4*d, paint);
            }
        }
    }
}
