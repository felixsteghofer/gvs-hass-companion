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

/** Shared activity state: every field of the dashboard, in original declaration order, plus the cross-screen contract. */
abstract class DashboardState extends Activity implements Knx.Listener, Ha.Listener {
    HaLightingBridge haLighting;

    SipCallDialog sipCallDialog;

    final List<ClockCard> visibleClocks=new ArrayList<>();

    CalendarScreen calendarScreen;

    final Runnable clockTick=new Runnable() {
        public void run() {
            if (!rotaryResumed) return;
            if (displayController==null||!displayController.isBlank()) for (ClockCard card:visibleClocks) card.update(knx.clock,
                    knx.live());
            if (page.equals("calendar")&&calendarScreen!=null) calendarScreen.refreshToday();
            handler.postDelayed(this, 1000-System.currentTimeMillis()%1000);
        }
    };

    NativeCards nativeCards;

    HomeLayout.Plan homePlan;

    Config homePlanConfig;

    JSONObject homePlanDisplays;

    String homeTopic="";

    ButtonController hardwareButtons;

    String hardwareContext="", buttonPreviewFocus;

    RotaryController rotary;

    RotaryInput rotaryInput;

    HardwareClient hardwareOwner;

    boolean homeRollbackPending;

    final Runnable hardwareReport=new Runnable() {
        public void run() {
            try {
                JSONObject report=new JSONObject().put("camera", haCamera==null?new JSONObject():haCamera.diagnostics())
                        .put("knx_live", knx.live()).put("knx_mock", knx.mock)
                        .put("clock_knx_fresh", knx.clock.fresh(SystemClock.elapsedRealtime(), knx.live()))
                        .put("clock_knx_zone_available", knx.clock.zoneAvailable(knx.live()))
                        .put("clock_ha_zone", knx.clock.homeAssistantZoneId())
                        .put("clock_source",
                        knx.clock.source(SystemClock.elapsedRealtime(), knx.live(), !PanelCards.clock(config).optString("source", "auto")
                        .equals("panel")).name()).put("rotary_active", rotaryInput.active()).put("lighting", rotaryInput.lightingReport())
                        .put("rotary_turns", rotaryInput.turnEvents()).put("button_mask", rotaryInput.buttonMask())
                        .put("backlight_ready", displayController.helperReady()).put("hardware_owned", hardwareOwner.owned())
                        .put("ha_ready", ha.ready).put("ha_profile_ready", ha.profileReady()).put("ha_status", ha.status())
                        .put("ha_leds_ready", ha.ledsReady()).put("ha_import_status", localImportStatus)
                        .put("ha_import_entities", importedEntities).put("ha_import_generation", registryImportGeneration)
                        .put("interaction_test", knx.interactionTest).put("blank", displayController.isBlank())
                        .put("elapsed", SystemClock.elapsedRealtime());
                diagnosticsWorker.execute(()->{
                    try {
                        diagnosticsStore.write("runtime-status.json", report);
                    } catch (Exception ignored) {
                        Logs.ignored("DashboardState.run", ignored);
                    }
                });
            } catch (Exception ignored) {
                Logs.ignored("DashboardState.run", ignored);
            }
            handler.postDelayed(this, 3000);
        }
    };

    volatile boolean rotaryResumed;

    TextView rotaryHint;

    String rotaryScope="";

    long rotaryWakeUntil;

    final Runnable hideRotary=()->{
        if (rotaryHint!=null) rotaryHint.setVisibility(View.GONE);
    };

    JSONObject detailCard;

    String detailReturnPage="home";

    DisplayController displayController;

    Appearance appearance;

    boolean sidebarVisible=true, sidebarSwipeEligible, sidebarSwipeConsumed;

    float sidebarDownX, sidebarDownY;

    /** Expanded navigation width and the icon rail it collapses to, in dp. */
    static final int SIDEBAR_DP=244, SIDEBAR_RAIL_DP=76;

    View sidebarBrand;

    /** Width the navigation currently takes from the content, in dp. */
    int sidebarDp() {
        return sidebarVisible?SIDEBAR_DP:SIDEBAR_RAIL_DP;
    }

    View menuButton;

    final Map<String, TextView> homeRoomLabels=new HashMap<>(), homeSummaryLabels=new HashMap<>(), homeRoomActivity=new HashMap<>();
    /** Rooms Home left out as empty when it was last built; a change needs a full render, not a label refresh. */
    String homeHiddenRooms="";

    TextView pageTitle;
    /** Page-specific header controls (detail view: back, rotary hint, favorite, settings); cleared on every render. */
    LinearLayout headerStart, headerEnd;

    ScrollView scrollView;

    String activeNav="";

    final Map<String, LinearLayout> navigationItems=new LinkedHashMap<>();

    List<String> renderVisible;

    Map<String, String> renderOwners, renderRoomStatus;

    Map<String, Integer> renderRoomCounts;

    final Set<String> ordinaryHaEntities=new HashSet<>();

    final Set<String> displayedHaEntities=new HashSet<>(), conditionEntities=new HashSet<>();
    /** KNX objects the current page shows; a page that summarises all of KNX (Home) sets displaysAllKnx instead. */
    final Set<String> displayedKnx=new HashSet<>();
    boolean displaysAllKnx;

    int displayedStateCount;

    HaBellBridge haBell;

    HaCameraBridge haCamera;

    BellController bell;

    Store store, diagnosticsStore;

    final java.util.concurrent.ExecutorService diagnosticsWorker=java.util.concurrent.Executors.newSingleThreadExecutor();

    volatile Config config;

    Knx knx;

    Ha ha;

    LinearLayout root, sidebar, body, content;

    TextView badge;

    String page="home", room="", filter="Alle";

    String inventoryDomain="", focusDevice="";

    int displayOffset;

    String renderedRoute="";

    boolean modal, refreshQueued, lastHaReady, fileBusy;

    String lastHaStatus="";

    final Handler handler=new Handler();

    volatile JSONObject displays=new JSONObject();

    static final int EXPORT=21, IMPORT=22;

    long lastTouchUp;

    float shadeX, shadeY;

    boolean shadeEligible, shadeConsumed;

    final Runnable refreshPage=()->{
        refreshQueued=false;
        if (!sipSettingsOpen()&&!modal&&DashboardState.this.layoutEditScope.isEmpty()&&!deviceSearchFocused()&&!isFinishing()
                &&(displayController==null||!displayController.isBlank())) {
            if (page.equals("home")&&!homeRoomLabels.isEmpty()) refreshHomeLabels();
            else render();
        }
    };

    final java.util.concurrent.ExecutorService modelWorker=java.util.concurrent.Executors.newSingleThreadExecutor();

    long modelRevision;

    int registryImportGeneration;

    String localImportStatus="";

    int importedEntities;

    HorizontalScrollView favoritesScroll;

    int favoritesWidth=-1, favoritesHeight=-1;

    String layoutEditScope="";

    LocationOrder layoutOrdering, sceneOrdering;

    TextView layoutDone;

    PanelLayout cachedPanelLayout;

    JSONObject cachedPanelPrefs;

    boolean homePlanBuilding;

    HomeStats homeStats=new HomeStats();

    Config homeStatsConfig;

    long homeStatsAt;

    boolean homeStatsBuilding;

    int roomLightingTestRequests;

    boolean roomLightingPending;

    final List<Runnable> roomLightingStops=new ArrayList<>();

    String entitySettingsQuery="";

    int entitySettingsOffset;

    final java.util.concurrent.ExecutorService deviceSearchWorker=java.util.concurrent.Executors.newSingleThreadExecutor();

    int deviceSearchVisit, deviceSearchIndexVisit=-1;

    EditText deviceSearchInput;

    LinearLayout deviceSearchListing;

    int deviceSearchGeneration;

    DeviceSearchIndex deviceSearchIndex;

    JSONObject deviceSearchRoot;

    int deviceSearchObjectCount=-1;

    final Runnable deviceSearchUpdate=()->{
        if (deviceSearchListing!=null) entitySettingsList(deviceSearchListing);
    };

    final Runnable lightingTick=new Runnable() {
        public void run() {
            if (rotaryInput!=null&&config!=null) {
                LightingPrefs prefs=lightingPrefs();
                rotaryInput.lighting(lightingColors(), config.data.has("lighting"));
            }
            handler.postDelayed(this, 1000);
        }
    };

    String settingsTab="rooms", roomQuery="", floorFilter="*";

    static final String[] ROOM_ICONS={"", "home", "kitchen", "sofa", "dining", "bed", "bath", "desk", "wash", "garage", "garden", "food",
            "door", "floor", "server", "tools", "person"};

    static final String[] ROOM_ICON_NAMES={"Automatisch", "Zuhause", "Küche", "Wohnzimmer", "Essbereich", "Schlafzimmer", "Bad", "Büro",
            "Hauswirtschaft", "Garage", "Garten", "Vorratsraum", "Eingang", "Flur", "Technik", "Werkstatt", "Kinderzimmer"};

    // ---- Cross-screen contract: implemented by the screen layers above. ----
    abstract void home();
    abstract int floorRoomCount(String fid);
    abstract void refreshHomeLabels();
    abstract String mappedOwner(String uid);
    abstract List<String> visibleKnxIds();
    abstract int unnamedKnxCount();
    abstract void toggleUnnamedKnx();
    abstract List<String> roomIds(String room);
    abstract void finishLayoutEdit();
    abstract void enterLayoutEdit(String scope);
    abstract void togglePresentation(String key);
    abstract LocationOrder locationOrdering();
    abstract PanelLayout panelLayout();
    abstract String panelKnxKey(String uid);
    abstract boolean panelShown(JSONObject card);
    abstract boolean savePanelLayout(JSONObject prefs);
    abstract void persistPresentation(PresentationPatch patch, Object expected);
    abstract void roomView();
    abstract void deviceView(boolean favorites);
    abstract double knxOpening(String id, String key);
    abstract String knxSummary(String uid);
    abstract LinearLayout knxCard(String id);
    abstract LinearLayout knxCard(String id, String mappedEntity);
    abstract boolean stateAffectsPage(String id);
    abstract JSONObject entityModel(String id);
    abstract String effectiveRoom(JSONObject card);
    abstract int roomDeviceCount(String rid);
    abstract HomeLayout.Plan homeCards();
    abstract JSONObject homeState(String entity);
    abstract void openHomeTopic(String topic);
    abstract void homeTopicView();
    abstract void openImportedHomeView(String id);
    abstract void nativeInventory(String filter, String domain, String device);
    abstract void nativeNavigate(String path);
    abstract int deviceColumns();
    abstract LinearLayout compactDeviceCard(JSONObject card);
    abstract boolean sceneCard(JSONObject card);
    abstract View sceneRow(List<JSONObject> scenes, String roomId);
    abstract String sceneLabel(JSONObject card, String roomName);
    abstract void cancelRoomLighting();
    abstract void roomLightingSend(JSONObject card, String action, Double value);
    abstract boolean roomLightingSend(JSONObject card, String action, Double value, PressRepeat.Reply reply);
    abstract boolean roomLightingLocal(JSONObject card);
    abstract String roomLightingPower(JSONObject card);
    abstract String roomLightingAction(JSONObject card, String requested);
    abstract LinearLayout haCard(JSONObject card);
    abstract void openDetails(JSONObject card);
    abstract void favoriteBadges();
    abstract void pageBadges(String page, boolean editing);
    abstract void closeDetails();
    abstract void detailView();
    abstract FrameLayout favoriteButton(boolean local, String id);
    abstract JSONObject data(String key, Object value);
    abstract boolean haCan(String entity, String service, JSONObject data);
    abstract void haSend(String entity, String action, JSONObject data);
    abstract void addHaControls(LinearLayout c, String entity, JSONObject state);
    abstract void sourceIndicator(LinearLayout target, String source);
    abstract void entitySettings();
    abstract void layoutViewport();
    abstract boolean deviceSearchFocused();
    abstract void entitySettingsList(LinearLayout listing);
    abstract void saveDisplays();
    abstract Map<String, String> hardwareKnxState(String uid);
    abstract boolean buttonKnxAllowed(String uid, String key, String value);
    abstract void buttonFrame(int number, String value);
    abstract void simulateButton(int number, boolean hold, String focus);
    abstract LightingPrefs lightingPrefs();
    abstract int[] lightingColors();
    abstract String rotaryFocus();
    abstract String rotaryScreen();
    abstract RotaryController.Binding rotaryBinding();
    abstract String rotaryHintText(RotaryController.Binding knob);
    abstract void initRotary();
    abstract void simulateRotary(boolean clockwise);
    abstract void rotarySettings();
    abstract void applyAppTheme();
    abstract void settings();
    abstract LinearLayout heading(String icon, String title, String subtitle, int color);
    abstract void appendPanel(LinearLayout panel);
    abstract void savePreferences(String section, JSONObject prefs) throws JSONException;
    abstract void finishGvsDefault();
    abstract LinearLayout form();
    abstract EditText labeledField(LinearLayout form, String label, String hint, String value);
    abstract ScrollView scrollForm(LinearLayout form);
    abstract void showForm(AlertDialog dialog, Runnable saveAction);
    abstract void showForm(AlertDialog dialog, Runnable saveAction, int width);
    abstract void editRoom(String id);
    abstract void editRoom(String id, String initialFloor);
    abstract void editBinding(String id);
    abstract Spinner roomsSpinner(LinearLayout form, String id);
    abstract String roomId(int pos);
    abstract Spinner spinner(LinearLayout form, List<String> labels, int selected);
    abstract ClockCard clockCard();
    abstract boolean homeClockShown();
    abstract void addHomeClock(LinearLayout target);
    abstract void editClock();
    abstract void writeDiagnostic(String name, JSONObject payload);
    abstract void openNotifications();
    abstract void setSidebarVisible(boolean visible);
    abstract boolean sipSettingsOpen();
    abstract boolean keyboardShown();
    abstract boolean isEmulator();
    abstract void save();
    abstract void go(String p);
    abstract void render();
    abstract void section(String title);
    abstract void empty(String title, String detail);
    abstract void addCard(LinearLayout row, View card);
    abstract void completeRow(LinearLayout row, int columns);
    abstract void releaseHardware(Runnable done);
    abstract void releaseHardware(Runnable done, Runnable failed);
    abstract void gvs();
}
