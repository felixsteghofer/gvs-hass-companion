package org.example.dahoam;

import android.app.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;
import static org.example.dahoam.Widgets.*;

/** Search changes only the visible choices. Only an explicit row tap selects a target. */
final class SearchPicker {
    static void show(Activity activity, String title, List<PickerSearch.Item> items, String selected, Consumer<String> pick,
            Runnable closed) {
        LinearLayout form=column(activity);
        form.setPadding(dp(activity, 20), dp(activity, 16), dp(activity, 20), dp(activity, 8));
        form.setFocusableInTouchMode(true);
        form.requestFocus();
        form.addView(text(activity, title, 18, TEXT));
        gap(form, 12);
        EditText search=new EditText(activity);
        search.setSingleLine(true);
        search.setTextSize(18);
        search.setHint(title.equals("Raum auswählen")?"Raum oder Etage suchen":"Name, Raum oder Entitäts-ID suchen");
        search.setContentDescription(title.equals("Raum auswählen")?"Räume suchen":"Geräte suchen");
        final IBinder[] inputToken={null};
        search.setOnFocusChangeListener((view, focused)->{
            if (focused) inputToken[0]=view.getWindowToken();
        });
        styleSettingsField(search);
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        search.setOnEditorActionListener((view, action, event)->{
            if (action!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            ((InputMethodManager) activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(search.getWindowToken(), 0);
            return true;
        });
        LinearLayout searchRow=row(activity);
        searchRow.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
        TextView clear=button(activity, "×", ()->search.setText(""));
        clear.setContentDescription("Suche leeren");
        searchRow.addView(clear, new LinearLayout.LayoutParams(dp(activity, 56), -2));
        form.addView(searchRow);
        gap(form, 8);
        TextView count=text(activity, "", 12, MUTED);
        form.addView(count);
        gap(form, 8);
        List<PickerSearch.Item> shown=new ArrayList<>(items);
        BaseAdapter adapter=new BaseAdapter() {
            public int getCount() {
                return shown.size();
            }
            public Object getItem(int p) {
                return shown.get(p);
            }
            public long getItemId(int p) {
                return p;
            }
            public View getView(int p, View reuse, android.view.ViewGroup parent) {
                LinearLayout row;
                if (reuse instanceof LinearLayout) row=(LinearLayout) reuse;
                else {
                    row=column(activity);
                    row.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));
                    row.addView(text(activity, "", 16, TEXT));
                    gap(row, 5);
                    row.addView(text(activity, "", 12, MUTED));
                    row.setMinimumHeight(dp(activity, 76));
                }
                PickerSearch.Item item=shown.get(p);
                boolean active=item.id.equals(selected);
                row.setBackground(outline(active?NAV:PANEL, dp(activity, 10)));
                ((TextView) row.getChildAt(0)).setText((active?"✓  ":"")+item.title);
                ((TextView) row.getChildAt(2)).setText(item.detail);
                row.setContentDescription(item.title+" · "+item.detail+(active?" · ausgewählt":""));
                return row;
            }
        };
        AlertDialog dialog=settingsDialog(activity).setCustomTitle(form).setAdapter(adapter, (d, position)->{})
                .setNegativeButton("Abbrechen", null).create();
        Handler handler=new Handler(Looper.getMainLooper());
        Runnable filter=()->{
            shown.clear();
            shown.addAll(PickerSearch.find(items, search.getText().toString()));
            count.setText(shown.isEmpty()?"Keine Treffer · anderen Namen, Raum oder ID versuchen":shown.size()+" Treffer");
            adapter.notifyDataSetChanged();
            if (dialog.getListView()!=null) dialog.getListView().setSelection(0);
        };
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                handler.removeCallbacks(filter);
                handler.postDelayed(filter, 120);
            }
            public void afterTextChanged(Editable e) {}
        });
        dialog.setOnDismissListener(d->{
            handler.removeCallbacks(filter);
            ((InputMethodManager) activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(inputToken[0], 0);
            closed.run();
        });
        dialog.getWindow()
                .setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(MUTED);
        android.util.DisplayMetrics screen=activity.getResources().getDisplayMetrics();
        dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        dialog.getWindow().setLayout(Math.min(dp(activity, 800), screen.widthPixels-dp(activity, 40)), -2);
        ListView list=dialog.getListView();
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setContentDescription("Suchergebnisse");
        list.setOnItemClickListener((parent, view, position, id)->{
            String target=shown.get(position).id;
            ((InputMethodManager) activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(search.getWindowToken(), 0);
            dialog.dismiss();
            pick.accept(target);
        });
        filter.run();
    }
}
