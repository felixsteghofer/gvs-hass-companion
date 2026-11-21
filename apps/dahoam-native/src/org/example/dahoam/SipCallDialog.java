package org.example.dahoam;

import android.app.*;
import android.os.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import static org.example.dahoam.Widgets.*;

/** Touch-sized call controls. A stale screen cannot control a subsequent call. */
final class SipCallDialog extends Dialog {
    private final Activity host;
    SipCallDialog(Activity host, String key, Runnable closed) {
        super(host);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        this.host=host;
        callKey=key;
        setOnDismissListener(d->closed.run());
    }

    private final Handler handler=new Handler();
    private String callKey="";
    private TextView state, remote, answer, mute, door;
    private TextureView video;
    private ScrollView controls;
    private TextView restoreControls;
    private final Runnable tick=new Runnable() {
        public void run() {
            SipService s=SipService.instance;
            if (s==null||!callKey.equals(s.key())||callKey.isEmpty()) {
                dismiss();
                return;
            }
            update(state, s.callState());
            update(remote, s.peer());
            answer.setVisibility(s.incoming()?View.VISIBLE:View.GONE);
            update(mute, s.muted()?"Mikrofon einschalten":"Mikrofon stummschalten");
            mute.setEnabled(s.connected());
            door.setVisibility(s.doorDigits().isEmpty()?View.GONE:View.VISIBLE);
            door.setEnabled(s.connected());
            video.setVisibility(s.video()?View.VISIBLE:View.GONE);
            handler.postDelayed(this, 300);
        }
    };
    @Override public void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        getWindow()
                .addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED|WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON|WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON|WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().getDecorView()
                .setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK));
        getWindow().getDecorView().setPadding(0, 0, 0, 0);
        FrameLayout root=new FrameLayout(host);
        root.setBackgroundColor(android.graphics.Color.BLACK);
        LinearLayout content=row(host);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout picture=new FrameLayout(host);
        content.addView(picture, new LinearLayout.LayoutParams(0, -1, 1));
        video=new TextureView(host);
        video.setContentDescription("Türkamera · tippen für Bedienung");
        video.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        video.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob)->android.util.Log.i("DahoamSip",
                "video_viewport="+(r-l)+"x"+(b-t)));
        picture.addView(video, new FrameLayout.LayoutParams(-1, -1));
        // Keep the whole decoded image visible; nothing above/below it reduces portrait height.
        video.setOnClickListener(v->showControls(controls.getVisibility()!=View.VISIBLE));
        controls=new ScrollView(host);
        controls.setFillViewport(true);
        controls.setBackgroundColor(BG);
        int width=Math.min(dp(host, 300), host.getResources().getDisplayMetrics().widthPixels/3);
        content.addView(controls, new LinearLayout.LayoutParams(width, -1));
        LinearLayout panel=column(host);
        panel.setPadding(dp(host, 16), dp(host, 12), dp(host, 16), dp(host, 12));
        controls.addView(panel, new ScrollView.LayoutParams(-1, -2));
        state=text(host, "SIP-Anruf", 20, TEXT);
        remote=text(host, "", 13, MUTED);
        remote.setMaxLines(2);
        remote.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        panel.addView(state);
        gap(panel, 6);
        panel.addView(remote);
        gap(panel, 12);
        answer=primary(host, "Annehmen", ()->command("answer"));
        addControl(panel, answer);
        addControl(panel, button(host, "Beenden / Ablehnen", ()->command("hangup")));
        mute=button(host, "Mikrofon stummschalten", ()->command("mute"));
        addControl(panel, mute);
        door=button(host, "Tür öffnen", ()->new AlertDialog.Builder(host).setTitle("Tür öffnen?")
                .setMessage("Die konfigurierte DTMF-Folge wird an die verbundene Gegenstelle gesendet.")
                .setNegativeButton("Abbrechen", null).setPositiveButton("Tür öffnen", (d, w)->{
            SipService service=service();
            if (service!=null) service.dtmf(service.doorDigits(), callKey);
        }).show());
        addControl(panel, door);
        addControl(panel, button(host, "Ziffernfeld", this::keypad));
        addControl(panel, button(host, "Video maximieren", ()->showControls(false)));
        addControl(panel, button(host, "Dashboard", this::dismiss));
        restoreControls=button(host, "Bedienung", ()->showControls(true));
        FrameLayout.LayoutParams restore=new FrameLayout.LayoutParams(-2, -2, Gravity.TOP|Gravity.RIGHT);
        restore.setMargins(dp(host, 12), dp(host, 12), dp(host, 12), 0);
        root.addView(restoreControls, restore);
        restoreControls.setVisibility(View.GONE);
        setContentView(root);
    }

    private void addControl(LinearLayout panel, TextView control) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1, -2);
        p.topMargin=dp(host, 4);
        p.bottomMargin=dp(host, 4);
        panel.addView(control, p);
    }

    private void showControls(boolean shown) {
        controls.setVisibility(shown?View.VISIBLE:View.GONE);
        restoreControls.setVisibility(shown?View.GONE:View.VISIBLE);
    }

    private static void update(TextView view, String value) {
        if (!view.getText().toString().equals(value)) view.setText(value);
    }

    private SipService service() {
        SipService s=SipService.instance;
        return s!=null&&callKey.equals(s.key())?s:null;
    }

    private void command(String name) {
        SipService s=service();
        if (s!=null) s.command(name, callKey);
    }

    private void keypad() {
        LinearLayout keys=column(host);
        for (String chars:new String[]{"123", "456", "789", "*0#"}) {
            LinearLayout line=row(host);
            for (char c:chars.toCharArray()) line.addView(button(host, String.valueOf(c), ()->{
                SipService s=service();
                if (s!=null) s.dtmf(String.valueOf(c), callKey);
            }));
            keys.addView(line);
        }
        new AlertDialog.Builder(host).setTitle("DTMF-Ziffernfeld").setView(keys).setNegativeButton("Schließen", null).show();
    }

    @Override protected void onStart() {
        super.onStart();
        getWindow().setLayout(-1, -1);
        SipService s=service();
        if (s!=null) s.attachVideo(video);
        handler.post(tick);
    }

    @Override protected void onStop() {
        handler.removeCallbacks(tick);
        SipService s=service();
        if (s!=null) s.attachVideo(null);
        super.onStop();
    }
}
