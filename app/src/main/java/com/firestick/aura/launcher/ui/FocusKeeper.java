package com.firestick.aura.launcher.ui;

import android.view.View;

import androidx.recyclerview.widget.RecyclerView;

/**
 * One rule for keeping the highlight where it was after a list changes: the same position, pulled
 * inside what the list holds now, and the first item when that position has gone. A list that
 * empties leaves the focus alone so the caller can move it somewhere sensible. Screens used to
 * each decide this for themselves, which is how a row that changed under the highlight could lose
 * it. The arithmetic is separate from the views, so JUnit covers it without a device.
 */
public final class FocusKeeper {
    private FocusKeeper() { }

    /** The position to keep after a change; -1 when there is nothing to focus. */
    public static int index(int previous, int count) {
        if (count <= 0) return -1;
        return Math.max(0, Math.min(count - 1, previous));
    }

    /** The adapter position of the item that holds the focus, or -1 when the list does not. */
    public static int focusedPosition(RecyclerView list) {
        // findFocus() can return the RecyclerView itself or a nested child with
        // non-RecyclerView layout params. Only a direct item has an adapter position.
        View focus = list.getFocusedChild();
        if (focus == null) return -1;
        return list.getChildAdapterPosition(focus);
    }

    /**
     * Puts the highlight back after the list was rebuilt: on the same film or app when it is still
     * there, on the nearest one when it is not, and nowhere when the list is empty.
     */
    public static void keep(final RecyclerView list, final int previous) {
        if (list.getAdapter() == null) return;
        final int target = index(previous, list.getAdapter().getItemCount());
        if (target < 0) return;
        if (target != previous) list.scrollToPosition(target);
        list.post(new Runnable() {
            @Override public void run() {
                RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(target);
                if (holder != null) holder.itemView.requestFocus();
            }
        });
    }
}
