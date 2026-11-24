package org.example.dahoam;

import android.app.Activity;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.*;
import java.util.*;
import static org.example.dahoam.Widgets.*;

/**
 * Einkaufsliste page: one Home Assistant to-do list. HA pushes the whole list whenever it
 * changes anywhere; ticks show immediately and settle when HA confirms them.
 */
final class ShoppingScreen {
    interface Host {
        boolean test();
    }

    private final Activity activity;
    private final Ha ha;
    private final Host host;
    private final Map<String, Boolean> pending=new HashMap<>();
    private LinearLayout root, list;
    private EditText input;
    private TextView addButton;
    private boolean adding, clearing, fetched;
    private String error="";

    ShoppingScreen(Activity activity, Ha ha, Host host) {
        this.activity=activity;
        this.ha=ha;
        this.host=host;
    }

    static boolean available(Ha ha) {
        return ha.shopping()!=null;
    }

    /** Open items for the sidebar, or -1 while unknown. */
    static int openCount(Ha ha) {
        JSONArray items=ha.shoppingItems();
        if (items==null) return -1;
        return ShoppingModel.parse(items, null).open.size();
    }

    void build(LinearLayout content) {
        JSONObject info=ha.shopping();
        String draft=input==null?"":input.getText().toString();
        root=column(activity);
        content.addView(root, new LinearLayout.LayoutParams(-1, -2));
        if (info.optBoolean("can_add")) {
            LinearLayout entry=card(activity);
            LinearLayout row=row(activity);
            input=new EditText(activity);
            input.setSingleLine(true);
            input.setHint("Was wird gebraucht?");
            input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            input.setImeOptions(EditorInfo.IME_ACTION_DONE);
            input.setTextSize(readableSize(16));
            styleSettingsField(input);
            input.setText(draft);
            input.setOnEditorActionListener((v, action, event)->{
                if (action==EditorInfo.IME_ACTION_DONE||event!=null&&event.getKeyCode()==KeyEvent.KEYCODE_ENTER) {
                    add();
                    return true;
                }
                return false;
            });
            row.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
            addButton=primary(activity, "+  Hinzufügen", this::add);
            LinearLayout.LayoutParams bp=(LinearLayout.LayoutParams) addButton.getLayoutParams();
            bp.leftMargin=dp(activity, 12);
            bp.rightMargin=0;
            row.addView(addButton);
            entry.addView(row);
            gap(entry, 10);
            entry.addView(text(activity, "Synchronisiert mit „"+info.optString("name", "Einkaufsliste")+"“ in Home Assistant", 12, MUTED));
            appendSettingsCard(root, entry);
        } else {
            input=null;
            addButton=null;
        }
        list=card(activity);
        root.addView(list, new LinearLayout.LayoutParams(-1, -2));
        draw();
        if (ha.shoppingItems()==null&&!fetched) fetch();
    }

    /** HA pushed a new list (from this panel or anywhere else). */
    void update() {
        JSONArray items=ha.shoppingItems();
        if (items!=null) ShoppingModel.settle(pending, items);
        if (list!=null&&list.isAttachedToWindow()) draw();
    }

    private void fetch() {
        fetched=true;
        ha.shoppingQuery("items", new JSONObject(), (result, failure)->{
            if (failure.isEmpty()&&result instanceof JSONObject) {
                JSONArray items=((JSONObject) result).optJSONArray("items");
                if (items!=null) ha.shoppingItems(items);
            } else {
                error="Einkaufsliste konnte nicht geladen werden";
                if (list!=null&&list.isAttachedToWindow()) draw();
            }
        });
    }

    private void draw() {
        list.removeAllViews();
        JSONObject info=ha.shopping();
        JSONArray items=ha.shoppingItems();
        if (info==null) return;
        if (items==null) {
            list.addView(text(activity, error.isEmpty()?"Einkaufsliste wird geladen …":error, 14, error.isEmpty()?MUTED:AMBER));
            if (!error.isEmpty()) {
                gap(list, 10);
                list.addView(button(activity, "Erneut versuchen", ()->{
                    error="";
                    draw();
                    fetch();
                }));
            }
            return;
        }
        ShoppingModel model=ShoppingModel.parse(items, pending);
        boolean canCheck=info.optBoolean("can_check");
        LinearLayout header=row(activity);
        TextView title=text(activity, info.optString("name", "Einkaufsliste"), 20, TEXT);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(text(activity, ShoppingModel.count(model.open.size()), 14, model.open.isEmpty()?GREEN:MUTED));
        list.addView(header);
        gap(list, 14);
        if (model.open.isEmpty()) {
            LinearLayout empty=row(activity);
            empty.setPadding(dp(activity, 16), dp(activity, 16), dp(activity, 16), dp(activity, 16));
            empty.setBackground(bg(BG, dp(activity, 12)));
            empty.addView(Icons.view(activity, "cart", GREEN, 28, false));
            TextView note=text(activity, info.optBoolean("can_add")?"Nichts zu besorgen. Neue Einträge oben hinzufügen.":"Nichts zu besorgen.", 15, MUTED);
            LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(0, -2, 1);
            np.leftMargin=dp(activity, 12);
            empty.addView(note, np);
            list.addView(empty);
        } else {
            grid(list, model.open, canCheck);
        }
        if (!model.done.isEmpty()) {
            gap(list, 20);
            LinearLayout doneHeader=row(activity);
            TextView label=text(activity, "Erledigt · "+model.done.size(), 14, MUTED);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            doneHeader.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            if (info.optBoolean("can_clear")) {
                TextView clear=button(activity, clearing?"Wird entfernt …":"Erledigte entfernen", this::clearDone);
                clear.setEnabled(!clearing);
                ((LinearLayout.LayoutParams) clear.getLayoutParams()).rightMargin=0;
                doneHeader.addView(clear);
            }
            list.addView(doneHeader);
            gap(list, 8);
            grid(list, model.done, canCheck);
        }
    }

    /** Two columns of large touch rows. */
    private void grid(LinearLayout parent, List<ShoppingModel.Item> items, boolean canCheck) {
        for (int i=0;i<items.size();i+=2) {
            LinearLayout line=row(activity);
            for (int c=0;c<2;c++) {
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0, -2, 1);
                lp.setMargins(c==0?0:dp(activity, 5), dp(activity, 4), c==0?dp(activity, 5):0, dp(activity, 4));
                if (i+c<items.size()) line.addView(itemRow(items.get(i+c), canCheck), lp);
                else line.addView(new View(activity), lp);
            }
            parent.addView(line);
        }
    }

    private View itemRow(ShoppingModel.Item item, boolean canCheck) {
        boolean waiting=pending.containsKey(item.uid);
        LinearLayout row=row(activity);
        row.setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 14), dp(activity, 10));
        row.setMinimumHeight(dp(activity, 60));
        row.setBackground(bg(BG, dp(activity, 12)));
        TextView box=text(activity, item.done?"✓":"", 14, 0xffffffff);
        box.setGravity(Gravity.CENTER);
        GradientDrawable ring=new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        if (item.done) ring.setColor(GREEN);
        else ring.setStroke(dp(activity, 2), MUTED);
        box.setBackground(ring);
        row.addView(box, new LinearLayout.LayoutParams(dp(activity, 28), dp(activity, 28)));
        TextView label=text(activity, item.summary, 17, item.done?MUTED:TEXT);
        label.setMaxLines(2);
        label.setEllipsize(TextUtils.TruncateAt.END);
        if (item.done) label.setPaintFlags(label.getPaintFlags()|Paint.STRIKE_THRU_TEXT_FLAG);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0, -2, 1);
        lp.leftMargin=dp(activity, 14);
        row.addView(label, lp);
        if (waiting) row.setAlpha(.6f);
        row.setContentDescription(item.summary+(item.done?", erledigt":", offen"));
        if (canCheck) row.setOnClickListener(v->toggle(item));
        return row;
    }

    private boolean suppressed() {
        if (!host.test()) return false;
        Feedback.show(activity, "Testmodus: Einkaufsliste wurde nicht geändert");
        return true;
    }

    private void toggle(ShoppingModel.Item item) {
        if (pending.containsKey(item.uid)||suppressed()) return;
        boolean wanted=!item.done;
        pending.put(item.uid, wanted);
        draw();
        try {
            ha.shoppingQuery("check", new JSONObject().put("uid", item.uid).put("done", wanted), (result, failure)->{
                if (!failure.isEmpty()) {
                    pending.remove(item.uid);
                    Feedback.show(activity, "Eintrag konnte nicht geändert werden");
                    if (list.isAttachedToWindow()) draw();
                    return;
                }
                accept(result);
            });
        } catch (JSONException invalid) {
            pending.remove(item.uid);
        }
    }

    private void add() {
        if (input==null||adding) return;
        String value=ShoppingModel.entry(input.getText().toString());
        if (value==null) {
            Feedback.show(activity, "Bitte einen Eintrag eingeben");
            return;
        }
        // Close the keyboard before the HA round trip. Done is consumed here, so Android won't close it itself.
        closeKeyboard();
        if (suppressed()) return;
        adding=true;
        addButton.setEnabled(false);
        addButton.setAlpha(.6f);
        try {
            ha.shoppingQuery("add", new JSONObject().put("summary", value), (result, failure)->{
                adding=false;
                if (addButton!=null) {
                    addButton.setEnabled(true);
                    addButton.setAlpha(1f);
                }
                if (!failure.isEmpty()) {
                    Feedback.show(activity, "Eintrag konnte nicht hinzugefügt werden");
                    return;
                }
                if (input!=null) input.setText("");
                accept(result);
            });
        } catch (JSONException invalid) {
            adding=false;
        }
    }

    private void clearDone() {
        if (clearing||suppressed()) return;
        clearing=true;
        draw();
        ha.shoppingQuery("clear", new JSONObject(), (result, failure)->{
            clearing=false;
            if (!failure.isEmpty()) Feedback.show(activity, "Erledigte Einträge konnten nicht entfernt werden");
            else accept(result);
            if (list.isAttachedToWindow()) draw();
        });
    }

    private void closeKeyboard() {
        InputMethodManager keyboard=(InputMethodManager) activity.getSystemService(Activity.INPUT_METHOD_SERVICE);
        if (keyboard!=null) keyboard.hideSoftInputFromWindow(input.getWindowToken(), 0);
    }

    /** Write results carry the updated list; the watch push follows with the same content. */
    private void accept(Object result) {
        JSONArray items=result instanceof JSONObject?((JSONObject) result).optJSONArray("items"):null;
        if (items!=null) ha.shoppingItems(items);
    }
}
