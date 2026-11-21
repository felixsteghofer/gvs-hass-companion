package org.example.dahoam;

import android.app.*;
import android.content.*;
import android.widget.*;
import android.view.*;
import android.text.*;
import java.util.*;
import static org.example.dahoam.Widgets.*;

/** A draft in the parent clock dialog; selecting or cancelling never changes Android time. */
final class TimeZoneSettings {
    private String selected;
    private boolean chosen, available=true, busy;
    private final TextView choice;
    private final Context context;
    TimeZoneSettings(Context context, LinearLayout form) {
        this.context=context;
        selected=TimeZone.getDefault().getID();
        settingsLabel(form, "Android-Zeitzone");
        choice=button(context, label(selected), this::choose);
        choice.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        choice.setContentDescription("Zeitzone auswählen");
        form.addView(choice, new LinearLayout.LayoutParams(-1, -2));
        form.addView(text(context,
                "Gilt für das gesamte Panel. Sommer- und Winterzeit folgen der gewählten Region. Änderungen werden erst beim Speichern übernommen.",
                12, MUTED));
    }

    String selected() {
        return selected;
    }

    boolean requested() {
        return chosen;
    }

    void enabled(boolean enabled) {
        available=enabled;
        updateEnabled();
    }

    void saving(boolean value) {
        busy=value;
        updateEnabled();
    }

    private void updateEnabled() {
        choice.setEnabled(available&&!busy);
        choice.setAlpha(available&&!busy?1f:.45f);
    }

    private static String label(String id) {
        TimeZone zone=TimeZone.getTimeZone(id);
        int offset=zone.getOffset(System.currentTimeMillis())/60000;
        return id.replace('_', ' ')+String.format(Locale.ROOT, " · UTC%s%02d:%02d", offset<0?"−":"+", Math.abs(offset)/60,
                Math.abs(offset)%60);
    }

    private void choose() {
        LinearLayout title=column(context);
        title.setPadding(dp(context, 20), dp(context, 16), dp(context, 20), dp(context, 8));
        TextView heading=text(context, "Zeitzone auswählen", 18, TEXT);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        title.addView(heading);
        gap(title, 12);
        EditText query=new EditText(context);
        query.setSingleLine(true);
        query.setHint("Stadt oder Region suchen …");
        query.setContentDescription("Zeitzone suchen");
        styleSettingsField(query);
        title.addView(query, new LinearLayout.LayoutParams(-1, -2));
        List<String> ids=new ArrayList<>(), all=TimeZonePolicy.zones();
        ArrayAdapter<String> adapter=new ArrayAdapter<String>(context, android.R.layout.simple_list_item_single_choice,
                new ArrayList<String>()) {
            @Override public View getView(int position, View convert, ViewGroup parent) {
                TextView view=(TextView) super.getView(position, convert, parent);
                view.setTextColor(TEXT);
                view.setMinHeight(dp(context, 56));
                view.setTextSize(18);
                view.setMaxLines(2);
                return view;
            }
        };
        adapter.setNotifyOnChange(false);
        AlertDialog dialog=new AlertDialog.Builder(context).setCustomTitle(title).setSingleChoiceItems(adapter, -1, (d, index)->{
            selected=ids.get(index);
            chosen=true;
            choice.setText(label(selected));
            d.dismiss();
        }).setNegativeButton("Abbrechen", null).create();
        Runnable filter=()->{
            String term=query.getText().toString().trim().toLowerCase(Locale.ROOT).replace('_', ' ');
            ids.clear();
            for (String id:all) if (id.toLowerCase(Locale.ROOT).replace('_', ' ').contains(term)||TimeZone.getTimeZone(id)
                    .getDisplayName(Locale.GERMAN).toLowerCase(Locale.ROOT).contains(term)) ids.add(id);
            if (term.isEmpty()&&ids.remove(selected)) ids.add(0, selected);
            adapter.clear();
            for (String id:ids) adapter.add(label(id));
            adapter.notifyDataSetChanged();
            int index=ids.indexOf(selected);
            if (index>=0) dialog.getListView().setItemChecked(index, true);
            else dialog.getListView().clearChoices();
        };
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int f) {}
            public void onTextChanged(CharSequence s, int a, int b, int count) {
                filter.run();
            }
            public void afterTextChanged(Editable e) {}
        });
        dialog.getWindow()
                .setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.setOnShowListener(d->{
            dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            dialog.getWindow().setLayout(dp(context, 590), -2);
            filter.run();
        });
        dialog.show();
    }

    static void systemSettings(Context context) {
        context.startActivity(new Intent(android.provider.Settings.ACTION_DATE_SETTINGS));
    }
}
