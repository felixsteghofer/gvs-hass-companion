package org.example.dahoam;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;

import static org.example.dahoam.Widgets.*;

/** Native wall-panel dashboard. KNX controls and HA displays have distinct data paths.
 *
 * Lifecycle, navigation shell and rendering. Feature screens live in the layered
 * superclasses (DashboardState -> HomeScreens -> DeviceCardScreens ->
 * EntitySettingsScreens -> HardwareScreens -> SettingsScreens -> MainActivity). */
public final class MainActivity extends SettingsScreens {
    private PowerManager.WakeLock backgroundButtons;
    private final SyncPill syncPill=new SyncPill(this, handler);

    private void openSipCall(String key) {
        SipService sip=SipService.instance;
        if (key==null||key.isEmpty()||sip==null||!key.equals(sip.key())) return;
        if (sipCallDialog!=null&&sipCallDialog.isShowing()) sipCallDialog.dismiss();
        if (rotary!=null) rotary.cancel();
        if (hardwareButtons!=null) hardwareButtons.cancel();
        modal=true;
        sipCallDialog=new SipCallDialog(this, key, ()->modal=false);
        sipCallDialog.show();
    }

    ClockCard clockCard() {
        JSONObject prefs=PanelCards.clock(config);
        ClockCard card=new ClockCard(this, prefs.optBoolean("seconds"), !prefs.optString("source", "auto").equals("panel"),
                this::editClock);
        visibleClocks.add(card);
        card.update(knx.clock, knx.live());
        return card;
    }

    boolean homeClockShown() {
        return PanelCards.home(config)&&panelShown(PanelCards.card());
    }

    void addHomeClock(LinearLayout target) {
        boolean editing=layoutEditScope.equals("locations"), shown=homeClockShown();
        if (!PanelCards.home(config)||!editing&&!shown) return;
        ClockCard clock=clockCard();
        clock.setOnLongClickListener(v->{
            enterLayoutEdit("locations");
            return true;
        });
        if (editing) clock.visibilityEditing(shown, ()->togglePresentation(PanelLayout.card(PanelCards.card())));
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1, -2);
        size.bottomMargin=dp(this, 18);
        target.addView(clock, size);
    }

    private CheckBox clockOption(LinearLayout form, String label, boolean checked) {
        CheckBox box=new CheckBox(this);
        box.setText(label);
        box.setTextColor(TEXT);
        box.setTextSize(19);
        box.setMinHeight(dp(this, 56));
        box.setChecked(checked);
        form.addView(box);
        return box;
    }

    void editClock() {
        JSONObject old=PanelCards.clock(config);
        LinearLayout form=form();
        form.addView(text(this,
                "Die Uhr ist auf Zuhause verfügbar. Zum Ausblenden die Karte lange drücken und im Bearbeitungsmodus antippen.", 14, MUTED));
        gap(form, 12);
        settingsLabel(form, "Zeitquelle");
        Spinner source=spinner(form, Arrays.asList("Automatisch · KNX, HA, Android", "Android verwenden"), old.optString("source", "auto")
                .equals("panel")?1:0);
        source.setContentDescription("Zeitquelle der Uhrkarte");
        TextView clockSource=text(this, "", 12, MUTED);
        form.addView(clockSource);
        TimeZoneSettings zone=new TimeZoneSettings(this, form);
        CheckBox visible=clockOption(form, "Karte anzeigen", panelLayout().shown(PanelLayout.card(PanelCards.card())));
        CheckBox favorite=clockOption(form, "In Favoriten anzeigen", old.optBoolean("favorite"));
        settingsLabel(form, "Zusätzlich in einem Raum");
        Spinner location=roomsSpinner(form, old.optString("room"));
        location.setContentDescription("Uhrkarte im Raum");
        CheckBox seconds=clockOption(form, "Sekunden anzeigen", old.optBoolean("seconds"));
        AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle("Datum & Uhrzeit").setView(scrollForm(form))
                .setPositiveButton("Speichern", null).setNegativeButton("Abbrechen", null);
        AlertDialog dialog=builder.create();
        Runnable saveClock=()->{
            try {
                String rid=roomId(location.getSelectedItemPosition());
                JSONObject cards=JsonTree.copy(config.data.optJSONObject("panel_cards")==null?new JSONObject()
                        :config.data.getJSONObject("panel_cards"));
                cards.put("clock", new JSONObject().put("enabled", true).put("home", true).put("favorite", favorite.isChecked())
                        .put("room", rid).put("source", source.getSelectedItemPosition()==0?"auto":"panel")
                        .put("seconds", seconds.isChecked()));
                String key=PanelLayout.card(PanelCards.card());
                if (panelLayout().shown(key)!=visible.isChecked()
                        &&!savePanelLayout(panelLayout().visibility(key, visible.isChecked()))) return;
                savePreferences("panel_cards", cards);
                dialog.dismiss();
                render();
            } catch (Exception invalid) {
                message("Uhrkarte konnte nicht gespeichert werden");
            }
        };
        showForm(dialog, ()->{
            if (!zone.requested()) {
                saveClock.run();
                return;
            }
            if (knx.clock.source(SystemClock.elapsedRealtime(), knx.live(),
                    source.getSelectedItemPosition()==0)!=ClockModel.Source.ANDROID) {
                message("Eine automatische Zeitquelle ist verfügbar. Zum Ändern der Android-Zeitzone bitte Android als Zeitquelle wählen.");
                return;
            }
            if (knx.interactionTest) {
                message("Zeitzone wird im Testmodus nicht geändert");
                return;
            }
            final String selectedZone=zone.selected();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
            zone.saving(true);
            source.setEnabled(false);
            dialog.setCancelable(false);
            new Thread(()->{
                String result=HardwareClient.command("time-zone:"+selectedZone);
                handler.post(()->{
                    if (isDestroyed()) return;
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);
                    zone.saving(false);
                    source.setEnabled(true);
                    dialog.setCancelable(true);
                    if ("TIME_SET".equals(result)) {
                        TimeZone.setDefault(null);
                        knx.clock.clear();
                        saveClock.run();
                    }
                    else if ("CHECK_TIME".equals(result)) {
                        message("Zeitzone konnte nicht vollständig wiederhergestellt werden. Bitte Android-Datum & Uhrzeit prüfen.");
                    }
                    else {
                        new AlertDialog.Builder(this).setTitle("Zeitzone über Android ändern")
                                .setMessage("Die Zeitzone konnte nicht direkt gespeichert werden. Die übrigen Änderungen sind noch nicht gespeichert.")
                                .setPositiveButton("Android-Einstellungen", (d, w)->{
                            dialog.dismiss();
                            TimeZoneSettings.systemSettings(this);
                        }).setNegativeButton("Zurück", null).show();
                    }
                });
            }, "dahoam-time-zone").start();
        });
        Runnable updateSource=new Runnable() {
            public void run() {
                if (!dialog.isShowing()) return;
                boolean automatic=source.getSelectedItemPosition()==0;
                ClockModel.Source active=knx.clock.source(SystemClock.elapsedRealtime(), knx.live(), automatic);
                zone.enabled(active==ClockModel.Source.ANDROID);
                String label=active==ClockModel.Source.KNX_TIME?"Aktuell: gültige KNX-Zeit.":active==ClockModel.Source.KNX_ZONE
                        ?"Aktuell: Zeitzone aus KNX (ETS) · "+knx.clock.zoneDescription(System.currentTimeMillis())+". Uhrzeit von Android.":active==ClockModel.Source.HA_ZONE
                        ?"Aktuell: Zeitzone von Home Assistant · "+knx.clock.homeAssistantZoneId()
                        .replace('_', ' ')+". Uhrzeit von Android.":automatic
                        ?"Keine KNX- oder HA-Zeitzone verfügbar. Wähle die Android-Zeitzone.":"Android-Zeit und Android-Zeitzone werden verwendet.";
                if (!label.contentEquals(clockSource.getText())) clockSource.setText(label);
                handler.postDelayed(this, 1000);
            }
        };
        handler.post(updateSource);

    }

    private Config blockedFor;
    private long blockedRevision=-1;
    private Map<String, Set<String>> blockedKeys=Collections.emptyMap();

    /** Cached per config object and model revision; recomputed after every HA import. */
    private synchronized Map<String, Set<String>> blockedKnxKeys() {
        Config current=config;
        if (current!=blockedFor||modelRevision!=blockedRevision) {
            blockedKeys=current==null?Collections.emptyMap():CompanionProfile.blockedKeys(current);
            blockedFor=current;
            blockedRevision=modelRevision;
        }
        return blockedKeys;
    }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        appearance=new Appearance(this);
        sidebarVisible=appearance.sidebar();
        applyAppTheme();
        if (getIntent().getBooleanExtra("release_display_admin", false)) {
            ((android.app.admin.DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE))
                    .removeActiveAdmin(DisplaySleepService.admin(this));
            finish();
            return;
        }
        getWindow().getDecorView()
                .setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        getWindow()
                .addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON|WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED|WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        store=new Store(this);
        diagnosticsStore=new Store(this);
        try {
            config=store.config();
        } catch (Exception e) {
            try {
                config=Config.empty();
            } catch (Exception ignored) {
                Logs.ignored("MainActivity.onCreate", ignored);
            }
            message("Konfiguration konnte nicht geladen werden; Original bleibt gespeichert");
        }
        try {
            displays=store.read("displays.json");
        } catch (Exception ignored) {
            Logs.ignored("MainActivity.onCreate", ignored);
        }
        try {
            JSONObject location=DashboardLocation.restore(new JSONObject(getSharedPreferences("navigation", 0)
                    .getString("dashboard", "{}")), config);
            page=location.optString("page"); room=location.optString("room"); filter=location.optString("filter", "Alle");
            homeTopic=location.optString("topic"); inventoryDomain=location.optString("domain"); focusDevice=location.optString("device");
        } catch (Exception invalid) {
            Logs.ignored("MainActivity.restoreDashboard", invalid);
        }
        knx=new Knx(new Store(this), this);
        knx.clock.homeAssistantZone(()->ha==null?null:ha.clockZone());
        knx.clockPolicy(()->!PanelCards.clock(config).optString("source", "auto").equals("panel"));
        bell=new BellController(this, ()->config, ()->knx);
        knx.channels(config.data.optJSONObject("knx_channels"));
        knx.blocked(this::blockedKnxKeys);
        knx.interactionTest=getIntent().getBooleanExtra("interaction_test", new File(getFilesDir(), "interaction-test").exists());
        getSharedPreferences("ha", 0).edit().putBoolean("audio_test", knx.interactionTest).apply();
        ha=new Ha(this, ()->config, ()->{
            synchronized (knx) {
                try {
                    return knx.mock?new JSONObject():CompanionProfile.inventory(knx.objects);
                } catch (Exception invalid) {
                    return new JSONObject();
                }
            }
        }, new Ha.Listener() {
            public void synced(JSONArray f, JSONArray a, JSONArray e, JSONArray d) {
                MainActivity.this.synced(f, a, e, d);
            }
            public void synced(JSONArray f, JSONArray a, JSONArray e, JSONArray d, CompanionProfile profile) {
                MainActivity.this.synced(f, a, e, d, profile);
                startSettingsSync();
            }
            public void syncStarted(boolean manual) {
                registryImportGeneration++;
                syncPill.start(manual);
            }
            public void syncFailed(String reason) {
                syncPill.fail(reason);
            }
            public void syncReset() {
                registryImportGeneration++;
                syncPill.reset();
            }
            public void message(String m) {
                MainActivity.this.message(m);
            }
            public void stateChanged(String id) {
                if (stateAffectsPage(id)) MainActivity.this.changedSoon();
            }
            public boolean previewBirthday(JSONObject event) {
                CalendarModel.Birthday birthday=CalendarModel.Birthday.parse(event);
                return birthday!=null&&displayController!=null&&displayController.previewBirthday(birthday);
            }
            public void settingsRequested() {
                syncPanelSettings();
            }
            public void shoppingChanged() {
                updateShoppingNav();
                if (page.equals("shopping")&&shoppingScreen!=null) shoppingScreen.update();
            }
            public void changed() {
                boolean statusChanged=ha!=null&&ha.ready!=lastHaReady;
                String status=ha==null?"":ha.status()+":"+ha.detail()+":"+ha.states.size();
                statusChanged|=!status.equals(lastHaStatus);
                lastHaStatus=status;
                lastHaReady=ha!=null&&ha.ready;
                if (statusChanged||page.equals("detail")||page.equals("home_topic")||page.equals("room")||page.equals("home")
                        ||page.equals("devices")||page.equals("favorites")) MainActivity.this.changed();
            }
        });
        nativeCards=new NativeCards(this, ha, new NativeCards.Host() {
            public boolean test() {
                return knx.interactionTest;
            }
            public Config config() {
                return MainActivity.this.config;
            }
            public JSONObject effectiveState(String entity) {
                return homeState(entity);
            }
            public void details(String id) {
                openDetails(data("entity_id", id));
            }
            public void navigate(String path) {
                nativeNavigate(path);
            }
            public void controls(LinearLayout target, String id) {
                displayedHaEntities.add(id);
                if (EntitySync.source(entityModel(id)).equals("ha")) addHaControls(target, id, ha.states.get(id));
                else if (EntitySync.source(entityModel(id))
                        .equals("knx")) target.addView(knxCard(entityModel(id).optString("knx_uid"), id));
            }
            public void source(LinearLayout target, String id) {
                sourceIndicator(target, EntitySync.source(entityModel(id)));
            }
            public void depend(String id) {
                if (!id.isEmpty()) displayedHaEntities.add(id);
            }
            public boolean can(String id, String action, JSONObject value) {
                return haCan(id, action, value);
            }
            public void send(String id, String action, JSONObject value) {
                haSend(id, action, value);
            }
        });
        if ("sip".equals(getIntent().getStringExtra("setup_page"))) {
            page="settings";
            settingsTab="sip";
        }
        if ("rotary".equals(getIntent().getStringExtra("setup_page"))) {
            page="settings";
            settingsTab="rotary";
        }
        if ("display".equals(getIntent().getStringExtra("setup_page"))) {
            page="settings";
            settingsTab="display";
        }
        displayController=new DisplayController(this, new DisplayController.Host() {
            public DisplayPrefs displayPrefs() {
                return new DisplayPrefs(config.data.optJSONObject("display"));
            }
            public boolean occupied() {
                return knx.occupied();
            }
            private java.time.LocalDateTime panelTime() {
                return knx.clock.time(System.currentTimeMillis(), SystemClock.elapsedRealtime(), knx.live(),
                        !PanelCards.clock(config).optString("source", "auto").equals("panel"));
            }
            public float ambientBrightness() {
                LightingPrefs prefs=lightingPrefs();
                int hour=panelTime().getHour();
                return prefs.night&&prefs.inNight(hour)?.05f:hour>=18?.15f:.35f;
            }
            public View ambientView(CalendarModel.Birthday preview) {
                return new AmbientView(MainActivity.this, ha, this::panelTime, this::displayPrefs, preview);
            }
            public boolean mayBlank() {
                return !modal&&hasWindowFocus()&&!keyboardShown();
            }
            public boolean keepButtonInput() {
                return hardwareOwner!=null&&hardwareOwner.owned();
            }
            public void displayAwoke() {
                render();
            }
        });
        initRotary();
        try {
            haLighting=new HaLightingBridge(ha, rotaryInput, new HaLightingBridge.Host() {
                public boolean test() {
                    return knx.interactionTest;
                }
                public boolean resumed() {
                    return rotaryResumed;
                }
                public void save(JSONObject value) throws Exception {
                    savePreferences("lighting_remote", value);
                }
            }, config.data.optJSONObject("lighting_remote"));
        } catch (Exception error) {
            message("HA-LED-Verbindung konnte nicht geladen werden");
        }
        haCamera=new HaCameraBridge(this, ha, ()->knx.interactionTest);
        haBell=new HaBellBridge(this, ha, ()->config, ()->knx, ()->{
            bell.reload();
            render();
        });
        hardwareOwner=new HardwareClient(new HardwareClient.Host() {
            public void acquired() {
                if (!rotaryResumed) {
                    releaseHardware(()->{});
                    return;
                }
                rotary.cancel();
                hardwareButtons.cancel();
                knx.connectOwned();
                rotaryInput.startOwned();
                displayController.settingsChanged();
            }
            public void lost() {
                if (backgroundButtons!=null) releaseHardware(()->{});
                else {
                    knx.disconnect();
                    rotaryInput.stop();
                    rotary.cancel();
                    hardwareButtons.cancel();
                }
                message("Hardware-Verbindung unterbrochen; Übergabe wird gesichert");
            }
            public void retry() {
                if ((rotaryResumed||backgroundButtons!=null)&&hardwareOwner.owned()) {
                    if (!knx.running()) knx.connectOwned();
                    if (!rotaryInput.running()) {
                        rotary.cancel();
                        hardwareButtons.cancel();
                        rotaryInput.startOwned();
                    }
                }
            }
        });
        knx.ownership(()->hardwareOwner.owned());
        rotaryInput.ownership(()->hardwareOwner.owned());
        handler.postDelayed(hardwareReport, 3000);
        handler.post(lightingTick);
        render();
        if (getIntent().getBooleanExtra("mock_knx", isEmulator())&&isEmulator()) knx.loadMock();
        if (getIntent().getBooleanExtra("mock_ha", false)&&isEmulator()) ha.loadMock();
        else ha.start();
        if (isEmulator()&&getIntent().hasExtra("widget_fixture")) {
            try {
                JSONObject fixture=store.read("mock-native-cards.json").getJSONObject(getIntent().getStringExtra("widget_fixture"));
                detailReturnPage="home";
                detailCard=fixture;
                page="detail";
                render();
            } catch (Exception e) {
                message("Karten-Testdatei fehlt");
            }
        }
        if (isEmulator()&&getIntent().hasExtra("read_probe")) readProbe(0);
        if (isEmulator()&&getIntent()
                .hasExtra("detail_entity")) openDetails(data("entity_id", getIntent().getStringExtra("detail_entity")));
        handler.post(()->{
            AudioReceiverService.sync(this);
            SipService.sync(this);
        });
        if (isEmulator()&&getIntent().getBooleanExtra("sip_self_test", false)) SipDiagnostics.run(this);
        if (getIntent().hasExtra("sip_call")) handler.post(()->openSipCall(getIntent().getStringExtra("sip_call")));
    }

    void writeDiagnostic(String name, JSONObject payload) {
        diagnosticsWorker.execute(()->{
            try {
                diagnosticsStore.write(name, payload);
            } catch (Exception ignored) {
                Logs.ignored("MainActivity.writeDiagnostic", ignored);
            }
        });
    }

    private void readProbe(int attempt) {
        String path=getIntent().getStringExtra("read_probe");
        if (path==null||!path.startsWith("/api/navimower/")||attempt>45) return;
        if (!ha.ready) {
            handler.postDelayed(()->readProbe(attempt+1), 1000);
            return;
        }
        ha.readJson(path, (result, error)->{
            try {
                JSONObject output=new JSONObject().put("error", error).put("result", result);
                writeDiagnostic("read-probe.json", output);
            } catch (Exception ignored) {
                Logs.ignored("MainActivity.readProbe", ignored);
            }
        });
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (i.hasExtra("sip_call")) openSipCall(i.getStringExtra("sip_call"));
        if (i.hasExtra("interaction_test")) {
            if (nativeCards!=null) nativeCards.closeMedia();
            knx.interactionTest=i.getBooleanExtra("interaction_test", false);
            if (haCamera!=null) haCamera.policyChanged();
            AudioReceiverService.testMode(this, knx.interactionTest);
            SipService.sync(this);
        }
        if ("rotary".equals(i.getStringExtra("setup_page"))) {
            page="settings";
            settingsTab="rotary";
        }
        if ("sip".equals(i.getStringExtra("setup_page"))) {
            page="settings";
            settingsTab="sip";
        }
        // Deliver a mock sensor edge after idle without a second intent pausing the activity.
        if (isEmulator()&&knx.mock&&knx.interactionTest&&i.hasExtra("simulate_presence_after_ms")) {
            int delay=i.getIntExtra("simulate_presence_after_ms", 0);
            boolean occupied=i.getBooleanExtra("occupied", false);
            if (delay>0&&delay<=120000) handler.postDelayed(()->{
                if (knx.interactionTest&&rotaryResumed) knx.mockPresence(occupied);
            }, delay);
        }
        if (isEmulator()&&i.hasExtra("simulate_knx_feedback")) {
            knx.mockFeedback(i.getStringExtra("simulate_knx_feedback"), i.getIntExtra("feedback_frame", 1),
                    i.getStringExtra("feedback_value")==null?"1":i.getStringExtra("feedback_value"),
                    i.getBooleanExtra("feedback_initial", false));
            return;
        }
        if (isEmulator()&&i.hasExtra("simulate_button")) {
            int number=i.getIntExtra("simulate_button", 0);
            boolean hold=i.getBooleanExtra("simulate_button_long", false);
            if (number>=1&&number<=4) handler.postDelayed(()->simulateButton(number, hold, rotaryFocus()), 100);
            return;
        }
        if (isEmulator()&&i.hasExtra("detail_entity")) {
            openDetails(data("entity_id", i.getStringExtra("detail_entity")));
            return;
        }
        if (rotaryInput!=null&&rotaryResumed&&!isEmulator()&&!HardwarePolicy.disabled(getFilesDir())
                &&i.getBooleanExtra("exclusive_extension", false)) {
            rotary.cancel();
            hardwareButtons.cancel();
            rotaryInput.start();
        }
        if (!HardwarePolicy.disabled(getFilesDir())&&i.getBooleanExtra("exclusive_knx", false)) {
            i.removeExtra("exclusive_knx");
            knx.connect();
        } else render();
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request==HaCameraBridge.PERMISSION&&haCamera!=null) {
            if (grants.length>0&&grants[0]==android.content.pm.PackageManager.PERMISSION_GRANTED) haCamera.enabled(true);
            render();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        releaseBackgroundButtons();
        ReturnShortcut.show(this);
        rotaryResumed=true;
        handler.removeCallbacks(clockTick);
        handler.post(clockTick);
        if (hardwareOwner!=null&&!isEmulator()&&!HardwarePolicy.disabled(getFilesDir())) hardwareOwner.start();
        if (rotaryInput!=null&&!isEmulator()&&!HardwarePolicy.disabled(getFilesDir())&&getIntent()
                .getBooleanExtra("exclusive_extension", false)) rotaryInput.start();
        if (displayController!=null) {
            displayController.resume();
            if (page.equals("settings")&&settingsTab.equals("display")) render();
        }
        if (knx!=null&&!HardwarePolicy.disabled(getFilesDir())&&getIntent().getBooleanExtra("exclusive_knx", false)&&!knx.live()) {
            getIntent().removeExtra("exclusive_knx");
            knx.connect();
        }
    }

    @Override protected void onPause() {
        cancelRoomLighting();
        handler.removeCallbacks(clockTick);
        Feedback.cancel();
        clearTransientHint();
        if (knx!=null) knx.stopRelative();
        if (!isFinishing()) ReturnShortcut.show(this);
        rotaryResumed=false;
        if (hardwareButtons!=null) hardwareButtons.cancel();
        if (rotary!=null) rotary.cancel();
        if (hardwareOwner!=null&&!isEmulator()) {
            if (!isFinishing()&&hardwareOwner.owned()&&!HardwarePolicy.disabled(getFilesDir())) {
                // The extension UART needs an awake CPU to deliver button frames with Android's screen off.
                backgroundButtons=getSystemService(PowerManager.class)
                        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Dahoam:background-buttons");
                backgroundButtons.acquire();
            } else releaseHardware(()->{});
        }
        if (nativeCards!=null) nativeCards.closeMedia();
        if (displayController!=null) displayController.pause();
        super.onPause();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked()==MotionEvent.ACTION_UP) {
            lastTouchUp=event.getEventTime();
            android.util.Log.i("DahoamCommand", "touch_dispatch_ms="+(SystemClock.uptimeMillis()-lastTouchUp));
        }
        if (displayController!=null&&displayController.touch(event)) return true;
        if (systemShadeGesture(event)||sidebarGesture(event)) return true;
        return super.dispatchTouchEvent(event);
    }

    private boolean systemShadeGesture(MotionEvent event) {
        int action=event.getActionMasked();
        if (action==MotionEvent.ACTION_DOWN) {
            shadeX=event.getX();
            shadeY=event.getY();
            shadeEligible=shadeY<=dp(this, 24);
            shadeConsumed=false;
        }
        if (event.getPointerCount()>1) shadeEligible=false;
        if (action==MotionEvent.ACTION_MOVE&&shadeEligible&&!shadeConsumed) {
            float dx=Math.abs(event.getX()-shadeX), dy=event.getY()-shadeY;
            if (dx>dp(this, 32)&&dx>Math.abs(dy)) shadeEligible=false;
            else if (dy>dp(this, 64)&&dy>dx*1.5f) {
                MotionEvent cancel=MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                sidebarSwipeEligible=false;
                shadeConsumed=true;
                openNotifications();
            }
        }
        boolean consumed=shadeConsumed;
        if (action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL) {
            shadeEligible=false;
            shadeConsumed=false;
        }
        return consumed;
    }

    void openNotifications() {
        try {
            Object bar=getSystemService("statusbar");
            bar.getClass().getMethod("expandNotificationsPanel").invoke(bar);
        } catch (Exception error) {
            message("Benachrichtigungen konnten nicht geöffnet werden. Android-Einstellungen verwenden.");
        }
    }

    private boolean sidebarGesture(MotionEvent event) {
        int action=event.getActionMasked();
        if (action==MotionEvent.ACTION_DOWN) {
            sidebarSwipeConsumed=false;
            sidebarDownX=event.getX();
            sidebarDownY=event.getY();
            sidebarSwipeEligible=!modal&&sidebarDownX<dp(this, sidebarDp());
        }
        if (event.getPointerCount()>1) sidebarSwipeEligible=false;
        if (action==MotionEvent.ACTION_MOVE&&sidebarSwipeEligible&&!sidebarSwipeConsumed) {
            float dx=event.getX()-sidebarDownX, dy=event.getY()-sidebarDownY;
            if (Math.abs(dy)>dp(this, 32)&&Math.abs(dy)>Math.abs(dx)) sidebarSwipeEligible=false;
            else if (Math.abs(dx)>dp(this, 64)&&Math.abs(dx)>Math.abs(dy)*1.7f&&(sidebarVisible?dx<0:dx>0)) {
                MotionEvent cancel=MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                sidebarSwipeConsumed=true;
                setSidebarVisible(!sidebarVisible);
            }
        }
        boolean consumed=sidebarSwipeConsumed;
        if (action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL) {
            sidebarSwipeEligible=false;
            sidebarSwipeConsumed=false;
        }
        return consumed;
    }

    void setSidebarVisible(boolean visible) {
        sidebarVisible=visible;
        appearance.sidebar(visible);
        applySidebarMode();
        if (menuButton!=null) menuButton.setContentDescription(visible?"Navigation einklappen":"Navigation ausklappen");
    }

    /** Collapsed, the navigation stays as a narrow rail of its icons; labels, counts and the name come back on expand. */
    private void applySidebarMode() {
        if (sidebar==null) return;
        boolean expanded=sidebarVisible;
        int side=dp(this, expanded?18:10);
        sidebar.setPadding(side, dp(this, 16), side, dp(this, 12));
        sidebar.getLayoutParams().width=dp(this, sidebarDp());
        if (sidebarBrand!=null) sidebarBrand.setVisibility(expanded?View.VISIBLE:View.GONE);
        for (LinearLayout item:navigationItems.values()) {
            item.setGravity(expanded?android.view.Gravity.CENTER_VERTICAL:android.view.Gravity.CENTER);
            item.setPadding(expanded?dp(this, 14):0, 0, expanded?dp(this, 12):0, 0);
            for (int i=1;i<item.getChildCount();i++) item.getChildAt(i).setVisibility(expanded?View.VISIBLE:View.GONE);
        }
        sidebar.requestLayout();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (isEmulator()&&event.getKeyCode()>=KeyEvent.KEYCODE_F1&&event.getKeyCode()<=KeyEvent.KEYCODE_F4) {
            if (event.getAction()==KeyEvent.ACTION_DOWN
                    ||event.getAction()==KeyEvent.ACTION_UP) buttonFrame(event.getKeyCode()-KeyEvent.KEYCODE_F1+1,
                    event.getAction()==KeyEvent.ACTION_DOWN?"1":"2");
            return true;
        }
        if (displayController!=null&&displayController.key(event)) return true;
        if (isEmulator()&&(event.getKeyCode()==KeyEvent.KEYCODE_VOLUME_UP||event.getKeyCode()==KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (event.getAction()==KeyEvent.ACTION_DOWN) simulateRotary(event.getKeyCode()==KeyEvent.KEYCODE_VOLUME_UP);
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (!focus) cancelRoomLighting();
        if (!focus&&rotary!=null) rotary.cancel();
        if (!focus&&hardwareButtons!=null) hardwareButtons.cancel();
        if (focus&&displayController!=null) displayController.activity();
    }

    @Override protected void onDestroy() {
        if (haBell!=null) haBell.close();
        if (haCamera!=null) haCamera.close();
        if (haLighting!=null) haLighting.close();
        if (bell!=null) bell.close();
        if (sipCallDialog!=null) sipCallDialog.dismiss();
        if (isFinishing()) ReturnShortcut.hide(this);
        deviceSearchWorker.shutdown();
        modelWorker.shutdown();
        diagnosticsWorker.shutdown();
        if (hardwareOwner!=null&&!isEmulator()) releaseHardware(()->{});
        if (layoutOrdering!=null) layoutOrdering.close();
        if (sceneOrdering!=null) sceneOrdering.close();
        if (hardwareButtons!=null) hardwareButtons.cancel();
        if (rotary!=null) rotary.cancel();
        if (rotaryInput!=null) rotaryInput.stop();
        if (displayController!=null) displayController.close();
        if (knx!=null) knx.close();
        if (ha!=null) ha.shutdown();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (!layoutEditScope.isEmpty()) {
            finishLayoutEdit();
            return;
        }
        if (page.equals("detail")) {
            closeDetails();
            return;
        }
        if (!page.equals("home")) {
            page="home";
            room="";
            render();
        } else {
            Intent home=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo current=getPackageManager().resolveActivity(home, 0);
            if (current==null||current.activityInfo==null||!getPackageName().equals(current.activityInfo.packageName)) gvs();
        }
    }

    @Override public void message(String s) {
        runOnUiThread(()->Feedback.show(this, s));
    }

    void clearTransientHint() {
        handler.removeCallbacks(hideRotary);
        hideRotary.run();
    }

    // SIP polls its own status; HA refreshes must not replace unsaved form values.
    boolean sipSettingsOpen() {
        return page.equals("settings")&&settingsTab.equals("sip");
    }

    private void changedSoon() {
        if (sipSettingsOpen()||modal||!layoutEditScope.isEmpty()||deviceSearchFocused()||displayController!=null
                &&displayController.isBlank()) return;
        handler.removeCallbacks(refreshPage);
        refreshQueued=true;
        handler.postDelayed(refreshPage, 80);
    }

    @Override public void feedback(String uid, int frame, String value, boolean initialSync) {
        if (bell!=null) bell.feedback(uid, frame, value, initialSync);
    }

    @Override public void resetFeedback() {
        if (bell!=null) bell.reset();
    }

    /** KNX telegrams for objects the page does not show must not rebuild it: a rebuild re-lays out every tile. */
    @Override public void knxChanged() {
        Set<String> changes=knx.takeChanges();
        if (displayController!=null&&(changes==null||changes.contains(KnxProximity.UID))) displayController.presenceChanged();
        if (changes!=null&&!displaysAllKnx&&Collections.disjoint(changes, displayedKnx)) return;
        changed();
    }

    @Override public void changed() {
        if (sipSettingsOpen()||modal||!layoutEditScope.isEmpty()||deviceSearchFocused()||refreshQueued||displayController!=null
                &&displayController.isBlank()) return;
        refreshQueued=true;
        handler.postDelayed(refreshPage, 650);
    }

    @Override public void synced(JSONArray f, JSONArray a, JSONArray e, JSONArray d) {
        synced(f, a, e, d, null);
    }

    @Override public void synced(JSONArray f, JSONArray a, JSONArray e, JSONArray d, CompanionProfile profile) {
        if (!ha.currentProfile(profile)) return;
        syncPill.snapshot(profile);
        localImportStatus="Räume und Geräte werden übernommen …";
        importRegistry(f, a, e, d, profile, ++registryImportGeneration, 0);
        changed();
    }

    private void importRegistry(JSONArray f, JSONArray a, JSONArray e, JSONArray d, CompanionProfile profile, int generation, int attempt) {
        if (fileBusy) {
            handler.postDelayed(()->{
                if (!isDestroyed()&&generation==registryImportGeneration) importRegistry(f, a, e, d, profile, generation, attempt);
            }, 200);
            return;
        }
        final Config before=config;
        final JSONObject beforeDisplays=displays;
        final long revision=modelRevision;
        final String source=ha.mock?"mock":"live";
        modelWorker.execute(()->{
            long started=SystemClock.elapsedRealtime();
            HaModelImport.Result built=null;
            Exception failure=null;
            try {
                JSONObject objects;
                synchronized (knx) {
                    objects=JsonTree.copy(knx.objects);
                }
                built=HaModelImport.registry(before, beforeDisplays, f, a, e, d, new HashMap<>(ha.states), source, profile, objects);
            } catch (Exception error) {
                failure=error;
            }
            final HaModelImport.Result result=built;
            final Exception error=failure;
            handler.post(()->{
                if (isDestroyed()||isFinishing()||generation!=registryImportGeneration||!ha.currentProfile(profile)) return;
                if (fileBusy) {
                    importRegistry(f, a, e, d, profile, generation, attempt);
                    return;
                }
                if (before!=config||beforeDisplays!=displays||revision!=modelRevision) {
                    if (attempt<4) importRegistry(f, a, e, d, profile, generation, attempt+1);
                    else {
                        localImportStatus="Lokale Änderungen beibehalten · bitte erneut synchronisieren";
                        syncPill.fail(localImportStatus);
                        changed();
                    }
                    return;
                }
                if (error!=null) {
                    localImportStatus="Synchronisierung konnte nicht übernommen werden";
                    android.util.Log.w("DahoamSync", "Registry import failed: "+error.getClass().getSimpleName());
                    syncPill.fail(localImportStatus);
                    changed();
                    return;
                }
                config=result.config;
                knx.channels(config.data.optJSONObject("knx_channels"));
                displays=result.displays;
                modelRevision++;
                homePlan=null;
                homeStatsConfig=null;
                importedEntities=EntitySync.currentCount(config);
                localImportStatus=result.mappingError
                        ?"Synchronisiert · "+result.mappingCount+" KNX-Zuordnungen übernommen · übrige Zuordnungen prüfen (Konflikt, Berechtigung oder fehlendes Objekt)":"Räume und Geräte synchronisiert";
                persistImportedModel(config, displays, generation);
                android.util.Log.i("DahoamSync",
                        "Registry import complete entities="+importedEntities+" elapsed_ms="+(SystemClock.elapsedRealtime()-started));
                if (deviceSearchFocused()&&deviceSearchListing!=null) entitySettingsList(deviceSearchListing);
                else if (layoutEditScope.isEmpty()&&!sipSettingsOpen()) render();
            });
        });
    }

    private void persistImportedModel(Config savedConfig, JSONObject savedDisplays, int generation) {
        modelWorker.execute(()->{
            try {
                synchronized (store) {
                    if (config!=savedConfig||displays!=savedDisplays) {
                        handler.post(()->{
                            if (generation==registryImportGeneration) syncPill.fail("Lokale Änderungen beibehalten · bitte erneut synchronisieren");
                        });
                        return;
                    }
                    store.save(savedConfig);
                    store.write("displays.json", savedDisplays);
                }
                handler.post(()->{
                    if (isDestroyed()||generation!=registryImportGeneration) return;
                    syncPill.complete();
                });
            } catch (Exception error) {
                handler.post(()->{
                    if (!isDestroyed()&&generation==registryImportGeneration) {
                        localImportStatus="Übernahme erfolgt · Speichern fehlgeschlagen";
                        syncPill.fail(localImportStatus);
                        changed();
                    }
                });
            }
        });
    }

    boolean keyboardShown() {
        android.graphics.Rect visible=new android.graphics.Rect();
        View decor=getWindow().getDecorView();
        decor.getWindowVisibleDisplayFrame(visible);
        return decor.getRootView().getHeight()-visible.bottom>dp(this, 120);
    }

    boolean isEmulator() {
        return Build.HARDWARE.equals("ranchu")||Build.HARDWARE.equals("goldfish");
    }

    void save() {
        modelRevision++;
        homePlan=null;
        homeStatsConfig=null;
        try {
            store.save(config);
        } catch (Exception e) {
            message("Konfiguration konnte nicht gespeichert werden");
        }
    }

    void go(String p) {
        if (p.equals("calendar")&&page.equals(p)&&calendarScreen!=null) calendarScreen.resetFocus();
        layoutEditScope="";
        inventoryDomain="";
        focusDevice="";
        page=p;
        room="";
        filter="Alle";
        displayOffset=0;
        render();
    }

    private String savedDashboard="";

    private void rememberDashboard() {
        try {
            JSONObject location=DashboardLocation.capture(page, room, filter, homeTopic, inventoryDomain, focusDevice);
            if (location==null) return; // Settings and transient details retain the previous dashboard.
            String value=location.toString();
            if (!value.equals(savedDashboard) && getSharedPreferences("navigation", 0).edit()
                    .putString("dashboard", value).commit()) savedDashboard=value;
        } catch (Exception invalid) {
            Logs.ignored("MainActivity.rememberDashboard", invalid);
        }
    }

    void render() {
        rememberDashboard();
        cancelRoomLighting();
        String validEditScope=page.equals("home")||page.equals("settings")
                &&settingsTab.equals("rooms")?"locations":page.equals("room")?"devices:"+room:page.equals("favorites")?"devices:"+PanelLayout.FAVORITES:page.equals("devices")?"devices:"+PanelLayout.DEVICES:"";
        if (!layoutEditScope.isEmpty()&&!layoutEditScope.equals(validEditScope)) layoutEditScope="";
        final long renderStarted=SystemClock.elapsedRealtime();
        final String renderPage=page;
        String route=page+":"+room+":"+filter+":"+homeTopic+(page.equals("settings")?":"+settingsTab:page.equals("devices")?":"+inventoryDomain+":"+focusDevice:"");
        int scroll=renderedRoute.equals(route)&&content!=null&&content.getParent() instanceof ScrollView?((ScrollView) content.getParent())
                .getScrollY():0;
        int favoriteX=renderedRoute.equals(route)&&favoritesScroll!=null?favoritesScroll.getScrollX():0;
        renderedRoute=route;
        favoritesScroll=null;
        renderVisible=null;
        renderOwners=null;
        renderRoomCounts=null;
        renderRoomStatus=null;
        visibleClocks.clear();
        ordinaryHaEntities.clear();
        displayedHaEntities.clear();
        conditionEntities.clear();
        displayedKnx.clear();
        // Only these pages record the KNX objects they show; every other page refreshes on any KNX change.
        displaysAllKnx=!Arrays.asList("favorites", "devices", "room", "detail").contains(page);
        homeRoomLabels.clear();
        homeRoomActivity.clear();
        homeSummaryLabels.clear();
        if (root==null) createShell();
        String title=page.equals("home")?"Zuhause":page.equals("room")?config.roomName(room):page.equals("detail")?(detailCard!=null
                &&RoomLighting.is(detailCard)?"Beleuchtung":"Gerät im Detail"):page.equals("devices")?"Geräte":page.equals("favorites")?"Favoriten":page.equals("calendar")?"Kalender":page.equals("shopping")?"Einkaufsliste":page.equals("home_topic")?HomeLayout.title(homeTopic):"Einstellungen";
        pageTitle.setText(title);
        headerStart.removeAllViews();
        headerEnd.removeAllViews();
        // Favoriten badges change how title and header controls share the row; every render starts from the default.
        pageTitle.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        headerEnd.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        String nextRotaryScope=rotaryScreen();
        if (!nextRotaryScope.equals(rotaryScope)) {
            rotaryScope=nextRotaryScope;
            if (hardwareButtons!=null) hardwareButtons.cancel();
            if (rotary!=null) rotary.cancel();
            if (rotaryHint!=null) rotaryHint.setVisibility(View.GONE);
        }
        badge.setText((knx.mock?(knx.live()?"KNX · SIMULATION · online":"KNX · SIMULATION · offline")
                :(knx.live()?"● KNX verbunden":"○ KNX offline"))+(knx.interactionTest?" · Testmodus":"")+(ha.ready
                ?(ha.mock?"   HA · SIMULATION":"   HA live"):"   HA offline"));
        badge.setTextColor(knx.live()?CYAN:MUTED);
        badge.setVisibility(page.equals("settings")?View.VISIBLE:View.GONE);
        if (layoutDone!=null) layoutDone.setVisibility(!layoutEditScope.isEmpty()?View.VISIBLE:page.equals("detail")?View.GONE:View.INVISIBLE);
        LinearLayout calendarNav=navigationItems.get("calendar");
        if (calendarNav!=null) calendarNav.setVisibility(CalendarScreen.available(ha)||page.equals("calendar")?View.VISIBLE:View.GONE);
        updateShoppingNav();
        String selectedNav=page.equals("home_topic")||page.equals("room")?"home":page;
        boolean openingCalendar=page.equals("calendar")&&!activeNav.equals("calendar");
        if (!activeNav.equals(selectedNav)) {
            activeNav=selectedNav;
            for (Map.Entry<String, LinearLayout> e:navigationItems.entrySet()) {
                boolean selected=e.getKey().equals(selectedNav);
                LinearLayout item=e.getValue();
                item.setBackground(bg(selected?NAV:PANEL, dp(this, 12)));
                ((Icons) item.getChildAt(0)).tint(selected?CYAN:MUTED);
                ((TextView) item.getChildAt(1)).setTextColor(selected?CYAN:TEXT);
            }
        }
        // Scenes first: closing an ordering clears the scroll view's drag listener, which the device ordering then re-owns.
        if (sceneOrdering!=null) {
            sceneOrdering.close();
            sceneOrdering=null;
        }
        if (layoutOrdering!=null) {
            layoutOrdering.close();
            layoutOrdering=null;
        }
        deviceSearchGeneration++;
        handler.removeCallbacks(deviceSearchUpdate);
        deviceSearchInput=null;
        deviceSearchListing=null;
        content.removeAllViews();
        switch (page) {
            case "home":
                home();
                break;
            case "room":
                roomView();
                break;
            case "detail":
                detailView();
                break;
            case "devices":
                deviceView(false);
                break;
            case "favorites":
                deviceView(true);
                break;
            case "calendar":
                calendarView(openingCalendar);
                break;
            case "shopping":
                shoppingView();
                break;
            case "home_topic":
                homeTopicView();
                break;
            default:
                settings();
        }
        if (favoritesScroll!=null) {
            HorizontalScrollView strip=favoritesScroll;
            strip.post(()->strip.scrollTo(favoriteX, 0));
        }
        displayedStateCount=ha.states.size();
        scrollView.post(()->scrollView.scrollTo(0, scroll));
        if (getIntent().getBooleanExtra("profile_ui", false)) {
            long built=SystemClock.elapsedRealtime()-renderStarted;
            content.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                public boolean onPreDraw() {
                    content.getViewTreeObserver().removeOnPreDrawListener(this);
                    android.util.Log.i("DahoamUi",
                            "page="+renderPage+" build_ms="+built+" ready_ms="+(SystemClock.elapsedRealtime()-renderStarted));
                    return true;
                }
            });
        }
    }

    private void createShell() {
        root=row(this);
        root.setBackgroundColor(BG);
        sidebar=column(this);
        sidebar.setPadding(dp(this, 18), dp(this, 16), dp(this, 18), dp(this, 12));
        sidebar.setBackgroundColor(PANEL);
        root.addView(sidebar, new LinearLayout.LayoutParams(dp(this, SIDEBAR_DP), -1));
        TextView brand=text(this, Brand.NAME.replace(" Companion", "\nCompanion"), 22, TEXT);
        brand.setContentDescription(Brand.NAME);
        // At larger control sizes the screen is too short for the name and all entries; the entries win.
        float heightDp=getResources().getDisplayMetrics().heightPixels/getResources().getDisplayMetrics().density;
        sidebarBrand=null;
        if (heightDp>=560) {
            LinearLayout brandBlock=column(this);
            brandBlock.addView(brand);
            gap(brandBlock, 20);
            sidebar.addView(brandBlock);
            sidebarBrand=brandBlock;
        }
        nav("⌂  Zuhause", "home");
        nav("☷  Geräte", "devices");
        nav("☆  Favoriten", "favorites");
        nav("▦  Kalender", "calendar");
        nav("🛒  Einkaufsliste", "shopping");
        View space=new View(this);
        sidebar.addView(space, new LinearLayout.LayoutParams(1, 0, 1));
        nav("⚙  Einstellungen", "settings");
        gap(sidebar, 12);
        nav("↗  GVS öffnen", "gvs");
        body=column(this);
        body.setPadding(dp(this, 26), dp(this, 22), dp(this, 26), dp(this, 16));
        root.addView(body, new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout header=row(this);
        menuButton=headerButton(this, "menu", sidebarVisible?"Navigation einklappen":"Navigation ausklappen",
                ()->setSidebarVisible(!sidebarVisible));
        LinearLayout.LayoutParams menuSize=new LinearLayout.LayoutParams(dp(this, 56), dp(this, 56));
        menuSize.rightMargin=dp(this, 12);
        header.addView(menuButton, menuSize);
        headerStart=row(this);
        header.addView(headerStart);
        String title=page.equals("home")?"Zuhause":page.equals("room")?config.roomName(room):page.equals("detail")?(detailCard!=null
                &&RoomLighting.is(detailCard)?"Beleuchtung":"Gerät im Detail"):page.equals("devices")?"Geräte":page.equals("favorites")?"Favoriten":page.equals("calendar")?"Kalender":page.equals("shopping")?"Einkaufsliste":page.equals("home_topic")?HomeLayout.title(homeTopic):"Einstellungen";
        pageTitle=text(this, title, 28, TEXT);
        pageTitle.setSingleLine(true);
        pageTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(pageTitle, new LinearLayout.LayoutParams(0, -2, 1));
        headerEnd=row(this);
        header.addView(headerEnd);
        badge=text(this, (knx.mock?(knx.live()?"KNX · SIMULATION · online":"KNX · SIMULATION · offline")
                :(knx.live()?"● KNX verbunden":"○ KNX offline"))+(knx.interactionTest?" · Testmodus":"")+(ha.ready
                ?(ha.mock?"   HA · SIMULATION":"   HA live"):"   HA offline"), 12, knx.live()?CYAN:MUTED);
        badge.setPadding(dp(this, 12), dp(this, 9), dp(this, 12), dp(this, 9));
        badge.setBackground(outline(PANEL, dp(this, 20)));
        header.addView(badge);
        layoutDone=primary(this, "Fertig", this::finishLayoutEdit);
        layoutDone.setContentDescription("Bearbeiten beenden");
        layoutDone.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams doneSize=new LinearLayout.LayoutParams(dp(this, 96), -2);
        doneSize.leftMargin=dp(this, 12);
        header.addView(layoutDone, doneSize);
        body.addView(header);
        syncPill.attach(header, body);
        rotaryHint=text(this, "", 13, CYAN);
        rotaryHint.setPadding(dp(this, 12), dp(this, 8), dp(this, 12), dp(this, 8));
        rotaryHint.setBackground(bg(NAV, dp(this, 10)));
        rotaryHint.setVisibility(View.GONE);
        body.addView(rotaryHint);
        gap(body, 18);
        scrollView=new ScrollView(this);
        scrollView.setFillViewport(false);
        root.getViewTreeObserver().addOnGlobalLayoutListener(this::layoutViewport);
        content=column(this);
        scrollView.addView(content);
        body.addView(scrollView, new LinearLayout.LayoutParams(-1, 0, 1));
        applySidebarMode();
        setContentView(displayController==null?root:displayController.wrap(root));
    }

    private ShoppingScreen shoppingScreen;
    private TextView shoppingCount;

    /** Show the entry only with a configured list; its open count sits on the right. */
    private void updateShoppingNav() {
        LinearLayout item=navigationItems.get("shopping");
        if (item==null) return;
        item.setVisibility(ShoppingScreen.available(ha)||page.equals("shopping")?View.VISIBLE:View.GONE);
        if (shoppingCount==null||shoppingCount.getParent()!=item) { // The sidebar is rebuilt on theme changes.
            shoppingCount=text(this, "", 13, MUTED);
            shoppingCount.setGravity(android.view.Gravity.END);
            item.addView(shoppingCount, new LinearLayout.LayoutParams(0, -2, 1));
        }
        shoppingCount.setVisibility(sidebarVisible?View.VISIBLE:View.GONE);
        int open=ShoppingScreen.openCount(ha);
        shoppingCount.setText(open>0?String.valueOf(open):"");
    }

    private void shoppingView() {
        if (!ShoppingScreen.available(ha)) {
            LinearLayout panel=card(this);
            panel.addView(Icons.view(this, "cart", MUTED, 40, false));
            gap(panel, 12);
            boolean waiting=!ha.ready||!ha.profileReady();
            panel.addView(text(this, waiting?"Einkaufsliste wird geladen …":"Keine Einkaufsliste eingerichtet", 20, TEXT));
            gap(panel, 6);
            panel.addView(text(this, waiting?"Die Verbindung zu Home Assistant wird hergestellt."
                    :"Die Liste wird in Home Assistant für dieses Panel gewählt: Panel-Einstellungen → Shopping list.", 14, MUTED));
            appendSettingsCard(content, panel);
            return;
        }
        if (shoppingScreen==null) shoppingScreen=new ShoppingScreen(this, ha, ()->knx.interactionTest);
        shoppingScreen.build(content);
    }

    private void calendarView(boolean opening) {
        if (opening&&calendarScreen!=null) calendarScreen.resetFocus();
        if (!CalendarScreen.available(ha)) {
            LinearLayout panel=card(this);
            panel.addView(Icons.view(this, "calendar", MUTED, 40, false));
            gap(panel, 12);
            boolean waiting=!ha.ready||!ha.profileReady();
            panel.addView(text(this, waiting?"Kalender wird geladen …":"Kein Kalender eingerichtet", 20, TEXT));
            gap(panel, 6);
            panel.addView(text(this, waiting?"Die Verbindung zu Home Assistant wird hergestellt."
                    :"Kalender werden in Home Assistant für dieses Panel ausgewählt: Panel-Einstellungen → Show on panel → Calendar.", 14, MUTED));
            appendSettingsCard(content, panel);
            return;
        }
        if (calendarScreen==null) calendarScreen=new CalendarScreen(this, ha, new CalendarScreen.Host() {
            public boolean test() {
                return knx.interactionTest;
            }

            public void form(AlertDialog dialog, Runnable save) {
                showForm(dialog, save, 940); // Two columns: details and time beside the month grid.
            }
        });
        calendarScreen.build(content);
    }

    private void nav(String label, String id) {
        String[] names={"home", "devices", "favorites", "calendar", "shopping", "settings", "gvs"}, icons={"home", "devices", "star", "calendar", "cart", "settings", "source-display"};
        String icon="home";
        for (int i=0;i<names.length;i++) if (names[i].equals(id)) icon=icons[i];
        boolean active=page.equals(id);
        LinearLayout item=row(this);
        item.setPadding(dp(this, 14), 0, dp(this, 12), 0);
        item.setBackground(bg(active?NAV:PANEL, dp(this, 12)));
        item.addView(Icons.view(this, icon, active?CYAN:MUTED, id.equals("settings")?32:23, false));
        TextView t=text(this, label.substring(label.indexOf("  ")+2), 15, active?CYAN:TEXT);
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-2, -2);
        tp.leftMargin=dp(this, 14);
        item.addView(t, tp);
        navigationItems.put(id, item);
        item.setContentDescription(label);
        item.setOnClickListener(v->{
            if (id.equals("gvs")) gvs();
            else go(id);
        });
        sidebar.addView(item, new LinearLayout.LayoutParams(-1, dp(this, 56)));
        gap(sidebar, 4);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request==24) {
            finishGvsDefault();
            return;
        }
        if (request==23) {
            render();
            return;
        }
        if (result!=RESULT_OK||data==null||data.getData()==null||request!=EXPORT&&request!=IMPORT||fileBusy) return;
        final android.net.Uri uri=data.getData();
        final Config before=config;
        final JSONObject beforeDisplays=displays;
        fileBusy=true;
        modal=true;
        ProgressDialog progress=new ProgressDialog(this);
        progress.setMessage(request==EXPORT?"Konfiguration wird exportiert …":"Konfiguration wird importiert …");
        progress.setCancelable(false);
        progress.show();
        modelWorker.execute(()->{
            Config imported=null;
            JSONObject importedDisplays=null;
            boolean success=false;
            try {
                if (request==EXPORT) {
                    JSONObject bundle=new JSONObject().put("config", before.data).put("displays", beforeDisplays);
                    try (OutputStream output=getContentResolver().openOutputStream(uri)) {
                        if (output==null) throw new IOException("No output");
                        Writer writer=new BufferedWriter(new OutputStreamWriter(output, "UTF-8"));
                        JsonStream.write(writer, bundle);
                        writer.flush();
                    }
                }
                else {
                    JSONObject bundle;
                    try (InputStream input=getContentResolver().openInputStream(uri)) {
                        if (input==null) throw new IOException("No input");
                        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                        byte[] chunk=new byte[8192];
                        int n;
                        while ((n=input.read(chunk))!=-1) {
                            if (bytes.size()+n>4*1024*1024) throw new IOException("File too large");
                            bytes.write(chunk, 0, n);
                        }
                        bundle=new JSONObject(bytes.toString("UTF-8"));
                    }
                    imported=new Config(bundle.getJSONObject("config"));
                    importedDisplays=bundle.has("displays")?bundle.getJSONObject("displays"):new JSONObject();
                    synchronized (store) {
                        store.write("config-before-import.json", before.data);
                        store.write("displays-before-import.json", beforeDisplays);
                        try {
                            store.save(imported);
                            store.write("displays.json", importedDisplays);
                        } catch (Exception failure) {
                            store.save(before);
                            store.write("displays.json", beforeDisplays);
                            throw failure;
                        }
                    }
                }
                success=true;
            } catch (Exception error) {
                android.util.Log.w("DahoamFiles", "File operation failed: "+error.getClass().getSimpleName());
            }
            final boolean completed=success;
            final Config next=imported;
            final JSONObject nextDisplays=importedDisplays;
            handler.post(()->{
                fileBusy=false;
                modal=false;
                if (isDestroyed()) return;
                progress.dismiss();
                if (completed) {
                    if (request==IMPORT) {
                        config=next;
                        displays=nextDisplays;
                        modelRevision++;
                        homePlan=null;
                        homeStatsConfig=null;
                    }
                    message(request==EXPORT?"Konfiguration exportiert":"Konfiguration importiert");
                    render();
                } else {
                    message("Datei konnte nicht verarbeitet werden; gültige Konfiguration erforderlich");
                    changed();
                }
            });
        });
    }

    void section(String title) {
        gap(content, 12);
        content.addView(text(this, title, 18, TEXT));
        gap(content, 12);
    }

    void empty(String title, String detail) {
        LinearLayout c=card(this);
        c.addView(text(this, title, 17, TEXT));
        gap(c, 8);
        c.addView(text(this, detail, 13, MUTED));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin=dp(this, 12);
        content.addView(c, p);
    }

    void addCard(LinearLayout row, View card) {
        row.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0, -1, 1);
        p.rightMargin=dp(this, 12);
        p.bottomMargin=dp(this, 12);
        row.addView(card, p);
    }

    void completeRow(LinearLayout row, int columns) {
        while (row.getChildCount()<columns) {
            View spacer=new View(this);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0, -1, 1);
            p.rightMargin=dp(this, 12);
            row.addView(spacer, p);
        }
    }

    void releaseHardware(Runnable done) {
        releaseHardware(done, null);
    }

    void releaseHardware(Runnable done, Runnable failed) {
        releaseBackgroundButtons();
        if (hardwareButtons!=null) hardwareButtons.cancel();
        if (rotary!=null) rotary.cancel();
        if (rotaryInput!=null) rotaryInput.stop();
        if (knx!=null) knx.disconnect();
        if (hardwareOwner!=null) {
            if (failed==null) hardwareOwner.release(done);
            else hardwareOwner.release(done, failed);
        } else done.run();
    }

    private void releaseBackgroundButtons() {
        if (backgroundButtons==null) return;
        backgroundButtons.release();
        backgroundButtons=null;
    }

    void gvs() {
        releaseHardware(()->{
            Intent i=getPackageManager().getLaunchIntentForPackage("com.gvs.touchpanel");
            if (i!=null) startActivity(i);
            else message("GVS nicht gefunden");
        });
    }
}
