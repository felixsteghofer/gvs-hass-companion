package org.example.dahoam;

import android.app.AlertDialog;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;
import java.util.*;
import static org.example.dahoam.Widgets.*;

/** Reordering via settings handles or long-pressed dashboard cards. */
final class LocationOrder {
    interface Host {
        boolean move(boolean floor, String source, String target, boolean after);
        void busy(boolean active);
        void refresh();
    }

    private final FrameLayout scroll;
    private final boolean horizontal, columnMajor;
    private final Host host;
    private final String itemName;
    private final List<Entry> entries=new ArrayList<>();
    private Entry active;
    private boolean dirty;
    private int direction;
    private float pointerX, pointerY;
    private final Runnable scrolling=new Runnable() {
        public void run() {
            if (direction==0||active==null) return;
            scroll.scrollBy(horizontal?dp(scroll.getContext(), direction*8):0, horizontal?0:dp(scroll.getContext(), direction*8));
            mark();
            scroll.postDelayed(this, 24);
        }
    };
    private final class Entry {
        final boolean floor;
        final String id, group, name;
        final View target, shadow;
        final float alpha;
        Runnable cancelHold;
        final Marker marker=new Marker();
        Entry(boolean floor, String id, String group, String name, View target, View shadow) {
            this.floor=floor;
            this.id=id;
            this.group=group;
            this.name=name;
            this.target=target;
            this.shadow=shadow;
            this.alpha=target.getAlpha();
        }
    }

    LocationOrder(FrameLayout scroll, Host host) {
        this(scroll, host, null);
    }

    LocationOrder(FrameLayout scroll, Host host, String itemName) {
        this(scroll, host, itemName, false);
    }

    LocationOrder(FrameLayout scroll, Host host, String itemName, boolean columnMajor) {
        this.columnMajor=columnMajor;
        this.scroll=scroll;
        this.horizontal=scroll instanceof HorizontalScrollView;
        this.host=host;
        this.itemName=itemName;
        scroll.setOnDragListener((view, event)->{
            if (!ours(event)) return false;
            switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_LOCATION:
                    locate(view, event);
                    edge(horizontal?event.getX():event.getY());
                    break;
                case DragEvent.ACTION_DROP:
                    drop(view, event);
                    break;
                case DragEvent.ACTION_DRAG_EXITED:
                    stop();
                    break;
                case DragEvent.ACTION_DRAG_ENDED:
                    finish();
                    break;
            }
            return true;
        });
    }

    private boolean ours(DragEvent event) {
        return entries.contains(event.getLocalState());
    }

    private boolean compatible(Entry a, Entry b) {
        return a.floor==b.floor&&(a.floor||a.group.equals(b.group));
    }

    private void edge(float y) {
        int next=y<dp(scroll.getContext(), 48)?-1:y>(horizontal?scroll.getWidth():scroll.getHeight())-dp(scroll.getContext(), 48)?1:0;
        if (next!=direction) {
            stop();
            direction=next;
            if (next!=0) scroll.post(scrolling);
        }
    }

    private void locate(View receiver, DragEvent event) {
        int[] point=new int[2];
        receiver.getLocationOnScreen(point);
        pointerX=point[0]+event.getX();
        pointerY=point[1]+event.getY();
        mark();
    }

    private Entry hit() {
        if (active==null) return null;
        Rect visible=new Rect();
        for (Entry entry:entries) if (compatible(active, entry)&&screenRect(entry.target, visible)
                &&visible.contains((int) pointerX, (int) pointerY)) return entry;
        return null;
    }

    /** The visible part of a view in screen coordinates, like the pointer; a dialog's window does not start at the screen origin. */
    private static boolean screenRect(View view, Rect visible) {
        if (!view.getGlobalVisibleRect(visible)) return false;
        int[] screen=new int[2], window=new int[2];
        view.getLocationOnScreen(screen);
        view.getLocationInWindow(window);
        visible.offset(screen[0]-window[0], screen[1]-window[1]);
        return true;
    }

    private boolean after(Entry entry) {
        int[] point=new int[2];
        entry.target.getLocationOnScreen(point);
        return (entry.floor||horizontal)&&!columnMajor?pointerX>=point[0]+entry.target.getWidth()/2f
                :pointerY>=point[1]+entry.target.getHeight()/2f;
    }

    private void mark() {
        for (Entry entry:entries) clear(entry);
        Entry target=hit();
        if (target!=null&&target!=active) {
            target.marker.floor=(target.floor||horizontal)&&!columnMajor;
            target.marker.after=after(target);
            target.marker.setBounds(0, 0, target.target.getWidth(), target.target.getHeight());
            target.target.getOverlay().add(target.marker);
        }
    }

    private void drop(View receiver, DragEvent event) {
        locate(receiver, event);
        Entry target=hit();
        if (active!=null&&target!=null) commit(active, target, after(target));
        stop();
    }

    private void stop() {
        direction=0;
        scroll.removeCallbacks(scrolling);
    }

    private void clear(Entry entry) {
        entry.target.getOverlay().remove(entry.marker);
    }

    private void finish() {
        if (active==null) return;
        stop();
        scroll.requestDisallowInterceptTouchEvent(false);
        for (Entry entry:entries) {
            clear(entry);
            entry.target.setAlpha(entry.alpha);
        }
        active=null;
        host.busy(false);
        if (dirty) {
            dirty=false;
            scroll.post(host::refresh);
        }
    }

    private void commit(Entry source, Entry target, boolean after) {
        if (!source.id.equals(target.id)&&host.move(source.floor, source.id, target.id, after)) dirty=true;
    }

    View attach(boolean floor, String id, String group, String name, View target, View shadow) {
        Context context=target.getContext();
        Entry entry=entry(floor, id, group, name, target, shadow);
        dropTarget(entry);
        FrameLayout grip=new FrameLayout(context);
        grip.addView(Icons.view(context, "drag", MUTED, 24, false),
                new FrameLayout.LayoutParams(dp(context, 22), dp(context, 22), Gravity.CENTER));
        grip.setContentDescription((itemName==null?(floor?"Etage verschieben: ":"Raum verschieben: "):itemName+" verschieben: ")+name);
        grip.setTooltipText("Ziehen zum Verschieben · tippen für weitere Optionen");
        grip.setBackground(bg(NAV, dp(context, 10)));
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(dp(context, 48), dp(context, 56));
        size.leftMargin=dp(context, 8);
        grip.setLayoutParams(size);
        grip.setOnClickListener(view->{
            List<Entry> siblings=new ArrayList<>();
            for (Entry candidate:entries) if (compatible(entry, candidate)) siblings.add(candidate);
            int position=siblings.indexOf(entry);
            List<String> labels=new ArrayList<>();
            List<Runnable> actions=new ArrayList<>();
            if (position>0) {
                labels.add(floor||horizontal?"Nach vorn":"Nach oben");
                actions.add(()->commit(entry, siblings.get(position-1), false));
            }
            if (position+1<siblings.size()) {
                labels.add(floor||horizontal?"Nach hinten":"Nach unten");
                actions.add(()->commit(entry, siblings.get(position+1), true));
            }
            if (labels.isEmpty()) return;
            host.busy(true);
            new AlertDialog.Builder(context).setTitle(name)
                    .setItems(labels.toArray(new String[0]), (dialog, which)->actions.get(which).run()).setNegativeButton("Abbrechen", null)
                    .setOnDismissListener(dialog->{
                host.busy(false);
                if (dirty) {
                    dirty=false;
                    scroll.post(host::refresh);
                }
            }).show();
        });
        grip.setOnTouchListener(new View.OnTouchListener() {
            float x, y;
            boolean started;
            public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        x=event.getX();
                        y=event.getY();
                        started=false;
                        view.getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (!started&&Math.hypot(event.getX()-x, event.getY()-y)>ViewConfiguration.get(context).getScaledTouchSlop()) {
                        started=view.startDragAndDrop(ClipData.newPlainText("Reihenfolge", id), new View.DragShadowBuilder(shadow), entry,
                                0);
                        if (started) {
                            active=entry;
                            target.setAlpha(entry.alpha*.4f);
                            host.busy(true);
                        }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        view.getParent().requestDisallowInterceptTouchEvent(false);
                        if (!started) view.performClick();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        view.getParent().requestDisallowInterceptTouchEvent(false);
                        return true;
                }
                return true;
            }
        });
        return grip;
    }

    private void dropTarget(Entry entry) {
        entry.target.setOnDragListener((view, event)->{
            if (!ours(event)) return false;
            Entry source=(Entry) event.getLocalState();
            if (!compatible(source, entry)) return false;
            switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_ENTERED:
                case DragEvent.ACTION_DRAG_LOCATION:
                    locate(view, event);
                    int[] point=new int[2], origin=new int[2];
                    view.getLocationOnScreen(point);
                    scroll.getLocationOnScreen(origin);
                    edge(horizontal?point[0]-origin[0]+event.getX():point[1]-origin[1]+event.getY());
                    break;
                case DragEvent.ACTION_DROP:
                    drop(view, event);
                    break;
                case DragEvent.ACTION_DRAG_EXITED:
                    clear(entry);
                    break;
                case DragEvent.ACTION_DRAG_ENDED:
                    finish();
                    break;
            }
            return true;
        });
    }

    /** Long press belongs to the card surface; clickable action children keep their own gestures. */
    void attachLongPress(boolean floor, String id, String group, String name, View target) {
        attachLongPress(floor, id, group, name, target, null);
    }

    void attachLongPress(boolean floor, String id, String group, String name, View target, Runnable edit) {
        Entry entry=entry(floor, id, group, name, target, target);
        dropTarget(entry);
        final class Hold implements View.OnTouchListener, View.OnLongClickListener {
            boolean down, armed;
            float x, y;
            long began;
            final Runnable editing=()->{
                if (down&&armed&&active==null&&target.isAttachedToWindow()) {
                    down=false;
                    armed=false;
                    host.busy(false);
                    if (edit!=null) edit.run();
                }
            };
            void cancel() {
                target.removeCallbacks(editing);
                if (down&&active==null) host.busy(false);
                down=false;
                armed=false;
            }

            public boolean onLongClick(View view) {
                if (!down) return false;
                armed=true;
                if (edit!=null) view.postDelayed(editing,
                        Math.max(0,
                        CardHold.editAfter(ViewConfiguration.getLongPressTimeout())-(android.os.SystemClock.uptimeMillis()-began)));
                return true;
            }

            public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        cancel();
                        down=true;
                        began=android.os.SystemClock.uptimeMillis();
                        x=event.getX();
                        y=event.getY();
                        host.busy(true);
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (down&&armed
                                &&CardHold.drag(event.getX()-x, event.getY()-y, ViewConfiguration.get(view.getContext())
                                .getScaledTouchSlop())) {
                        target.removeCallbacks(editing);
                        down=false;
                        armed=false;
                        boolean started=view.startDragAndDrop(ClipData.newPlainText("Reihenfolge", id), new View.DragShadowBuilder(target),
                                entry, 0);
                        if (started) {
                            active=entry;
                            target.setAlpha(entry.alpha*.4f);
                            view.getParent().requestDisallowInterceptTouchEvent(true);
                            host.busy(true);
                        } else host.busy(false);
                        return true;
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        cancel();
                        break;
                }
                return false;
            }
        }
        Hold hold=new Hold();
        entry.cancelHold=hold::cancel;
        target.setOnTouchListener(hold);
        target.setOnLongClickListener(hold);
        target.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View hostView, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(hostView, info);
                Object shown=hostView.getTag(R.id.layout_visibility);
                if (shown instanceof Boolean) {
                    info.setCheckable(true);
                    info.setChecked((Boolean) shown);
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,
                            (Boolean) shown?"Ausblenden":"Anzeigen"));
                }
                List<Entry> siblings=siblings(entry);
                int position=siblings.indexOf(entry);
                if (position>0) info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(R.id.order_before,
                        "Nach vorn verschieben"));
                if (position+1<siblings.size()) info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(R.id.order_after,
                        "Nach hinten verschieben"));
            }
            @Override public boolean performAccessibilityAction(View hostView, int action, android.os.Bundle arguments) {
                List<Entry> siblings=siblings(entry);
                int position=siblings.indexOf(entry);
                if (action==R.id.order_before&&position>0) {
                    commit(entry, siblings.get(position-1), false);
                } else if (action==R.id.order_after&&position+1<siblings.size()) {
                    commit(entry, siblings.get(position+1), true);
                } else return super.performAccessibilityAction(hostView, action, arguments);
                if (dirty) {
                    dirty=false;
                    scroll.post(host::refresh);
                }
                return true;
            }
        });
    }

    private Entry entry(boolean floor, String id, String group, String name, View target, View shadow) {
        for (Entry item:entries) if (item.target==target) return item;
        Entry item=new Entry(floor, id, group, name, target, shadow);
        entries.add(item);
        return item;
    }

    void close() {
        stop();
        for (Entry item:entries) {
            if (item.cancelHold!=null) item.cancelHold.run();
            clear(item);
            item.target.setAlpha(item.alpha);
        }
        if (active!=null) host.busy(false);
        active=null;
        dirty=false;
        scroll.setOnDragListener(null);
        scroll.requestDisallowInterceptTouchEvent(false);
    }

    private List<Entry> siblings(Entry entry) {
        List<Entry> result=new ArrayList<>();
        for (Entry candidate:entries) if (compatible(entry, candidate)) result.add(candidate);
        return result;
    }

    private final class Marker extends Drawable {
        boolean floor, after;
        private final Paint paint=new Paint(3);
        @Override public void draw(Canvas canvas) {
            float inset=dp(scroll.getContext(), 3);
            paint.setColor(CYAN);
            paint.setStrokeWidth(dp(scroll.getContext(), 4));
            Rect b=getBounds();
            if (floor) {
                float x=after?b.right-inset:b.left+inset;
                canvas.drawLine(x, b.top+inset, x, b.bottom-inset, paint);
            } else {
                float y=after?b.bottom-inset:b.top+inset;
                canvas.drawLine(b.left+inset, y, b.right-inset, y, paint);
            }
        }

        @Override public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override public void setColorFilter(ColorFilter filter) {
            paint.setColorFilter(filter);
        }

        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
