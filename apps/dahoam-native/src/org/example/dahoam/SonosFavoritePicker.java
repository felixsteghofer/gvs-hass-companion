package org.example.dahoam;

import android.app.*;
import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.*;
import android.text.TextUtils;
import org.json.*;
import java.util.function.Consumer;
import static org.example.dahoam.Widgets.*;

/** Flat, virtualized tile grid; artwork failures never prevent selecting a favorite. */
final class SonosFavoritePicker {
    static void show(Activity activity, Ha ha, JSONArray entries, Consumer<JSONObject> select, Runnable dismiss) {
        int available=activity.getResources().getDisplayMetrics().widthPixels;
        int width=Math.min(dp(activity, Math.max(2, Math.min(5, entries.length()))*180+40), available-dp(activity, 64));
        int columns=Math.max(2, Math.min(5, (width-dp(activity, 32))/dp(activity, 165)));
        GridView grid=new GridView(activity);
        grid.setNumColumns(columns);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(activity, 12));
        grid.setVerticalSpacing(dp(activity, 12));
        grid.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 16));
        grid.setClipToPadding(false);
        grid.setContentDescription("Sonos-Favoriten als Kacheln");
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle("Sonos-Favoriten auswählen").setView(grid)
                .setNegativeButton("Abbrechen", null).setOnDismissListener(d->dismiss.run()).create();
        grid.setAdapter(new BaseAdapter() {
            public int getCount() {
                return entries.length();
            }
            public Object getItem(int position) {
                return entries.optJSONObject(position);
            }
            public long getItemId(int position) {
                return position;
            }
            public View getView(int position, View recycled, ViewGroup parent) {
                JSONObject item=entries.optJSONObject(position);
                LinearLayout tile=column(activity);
                tile.setPadding(dp(activity, 10), dp(activity, 10), dp(activity, 10), dp(activity, 10));
                tile.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22009fc7), outline(PANEL, dp(activity, 14)), null));
                FrameLayout art=new FrameLayout(activity);
                art.setBackground(bg(NAV, dp(activity, 10)));
                art.setClipToOutline(true);
                String category=item.optString("category"),
                        icon=category.equals("Radio")?"radio":category.equals("Playlists")?"playlist":"album";
                art.addView(Icons.view(activity, icon, CYAN, 48, false),
                        new FrameLayout.LayoutParams(dp(activity, 48), dp(activity, 48), Gravity.CENTER));
                ImageView image=new ImageView(activity);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                art.addView(image, new FrameLayout.LayoutParams(-1, -1));
                tile.addView(art, new LinearLayout.LayoutParams(-1, dp(activity, 122)));
                gap(tile, 10);
                TextView name=text(activity, item.optString("name"), 15, TEXT);
                name.setGravity(Gravity.CENTER);
                name.setMaxLines(2);
                name.setEllipsize(TextUtils.TruncateAt.END);
                tile.addView(name, new LinearLayout.LayoutParams(-1, dp(activity, 50)));
                tile.setLayoutParams(new AbsListView.LayoutParams(-1, dp(activity, 212)));
                FavoriteArtwork.get(activity).load(image, ha, item.optString("thumbnail"));
                return tile;
            }
        });
        grid.setOnItemClickListener((parent, view, position, id)->{
            if (!dialog.isShowing()) return;
            dialog.dismiss();
            select.accept(entries.optJSONObject(position));
        });
        dialog.show();
        int rows=(entries.length()+columns-1)/columns;
        int maxHeight=activity.getResources().getDisplayMetrics().heightPixels-dp(activity, 210);
        grid.getLayoutParams().height=Math.min(Math.max(dp(activity, 212), maxHeight), dp(activity, rows*224+28));
        dialog.getWindow().setLayout(width, -2);
    }
}
