package org.example.dahoam;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.*;
import org.json.*;
import static org.example.dahoam.Widgets.*;

/** Touch-sized playback and quiet-range volume, HA commands only. */
final class MediaControls extends LinearLayout {
    interface Host {
        boolean can(String action, JSONObject data);
        void send(String action, JSONObject data);
        void favorites();
        void interacting(boolean active);
        void refresh();
    }

    private final Host host;
    private final JSONObject attrs;
    private final boolean busy;
    MediaControls(Context context, JSONObject state, boolean busy, boolean sonos, Host host) {
        super(context);
        setOrientation(VERTICAL);
        this.host=host;
        this.busy=busy;
        attrs=HaCommands.attrs(state);
        String artist=attrs.optString("media_artist"), album=attrs.optString("media_album_name");
        TextView track=text(context, MediaPresentation.title(state), 23, TEXT);
        track.setMaxLines(2);
        track.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (!MediaPresentation.title(state).equals(StateLabels.display(state.optString("state")))) addView(track);
        if ((state.optString("state").equals("playing")||state.optString("state").equals("paused"))
                &&(!artist.isEmpty()||!album.isEmpty())) {
            gap(this, 8);
            TextView byline=text(context, artist+(artist.isEmpty()||album.isEmpty()?"":" · ")+album, 13, MUTED);
            byline.setMaxLines(2);
            addView(byline);
        }
        gap(this, 16);
        LinearLayout playback=row(context);
        playback.setGravity(Gravity.CENTER);
        addIcon(playback, "previous", "Vorheriger Titel", "media_previous_track", false);
        boolean playing=state.optString("state").equals("playing");
        addIcon(playback, playing?"pause":"play", playing?"Wiedergabe pausieren":"Wiedergabe starten", playing?"media_pause":"media_play",
                true);
        addIcon(playback, "next", "Nächster Titel", "media_next_track", false);
        if (sonos) addIcon(playback, "music", "Sonos-Favoriten auswählen", "favorites", false);
        addView(playback);
        LinearLayout secondary=row(context);
        addIcon(secondary, "stop", "Wiedergabe stoppen", "media_stop", false);
        if (attrs.opt("is_volume_muted") instanceof Boolean) {
            boolean muted=attrs.optBoolean("is_volume_muted");
            JSONObject payload=json("is_volume_muted", !muted);
            if (host.can("volume_mute", payload)) {
                TextView mute=button(context, muted?"Ton einschalten":"Stummschalten", ()->host.send("volume_mute", payload));
                mute.setEnabled(!busy);
                mute.setAlpha(busy?.4f:1);
                secondary.addView(mute);
            }
        }
        if (secondary.getChildCount()>0) {
            gap(this, 8);
            addView(secondary);
        }
        if (host.can("volume_set", json("volume_level", .05))) {
            gap(this, 18);
            volume();
        }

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

    private void addIcon(LinearLayout row, String kind, String label, String action, boolean main) {
        if (!action.equals("favorites")&&!host.can(action, new JSONObject())) return;
        Context c=getContext();
        FrameLayout touch=new FrameLayout(c);
        touch.addView(Icons.view(c, kind, main?Color.WHITE:TEXT, main?30:24, false),
                new FrameLayout.LayoutParams(dp(c, main?30:24), dp(c, main?30:24), Gravity.CENTER));
        touch.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22009fc7), bg(main?CYAN:NAV, dp(c, 40)), null));
        touch.setContentDescription(label);
        touch.setTooltipText(label);
        touch.setEnabled(!busy);
        touch.setAlpha(busy?.4f:1);
        touch.setOnClickListener(v->{
            if (action.equals("favorites")) host.favorites();
            else host.send(action, new JSONObject());
        });
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(dp(c, main?76:60), dp(c, main?76:60));
        size.leftMargin=size.rightMargin=dp(c, 12);
        row.addView(touch, size);
    }

    private void volume() {
        Context c=getContext();
        double reported=attrs.optDouble("volume_level", Double.NaN);
        int pct=MediaVolume.percent(reported);
        boolean known=pct>=0;
        LinearLayout top=row(c);
        TextView label=text(c, "Lautstärke", 14, MUTED);
        top.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        TextView value=text(c, known?pct+" %":"Unbekannt", 26, TEXT);
        top.addView(value);
        addView(top);
        gap(this, 8);
        QuietSeek slider=new QuietSeek(c);
        slider.setMax(1000);
        slider.setProgress(known?MediaVolume.position(pct):0);
        slider.setEnabled(known&&!busy);
        slider.setContentDescription("Lautstärke · 0 bis 100 Prozent");
        slider.setPadding(dp(c, 16), 0, dp(c, 16), 0);
        addView(slider, new LinearLayout.LayoutParams(-1, dp(c, 72)));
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
