package com.biibiagent.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/*
 * Perpetual 18-row queue for the Bilibili grid feed.
 * The queue is logically three groups of six rows (36 videos). Rows that have
 * scrolled far above the current screen are unloaded from the head and the same
 * number of rows are appended from the smart pending buffer.
 */
final class GridFeedBuffer {
    static final int GROUP_COUNT = 3;
    static final int GROUP_ROWS = 6;
    static final int QUEUE_ROWS = GROUP_COUNT * GROUP_ROWS; // 18 rows
    /** Rows needed before the first grid page is revealed (rest fills in the background). */
    static final int INITIAL_REVEAL_ROWS = 6;
    static final int ROWS_AFTER_FOCUS = 9;
    static final int PENDING_TARGET_ROWS = 10; // one API page is 20 videos = 10 rows

    private final ArrayList<VideoItem> active = new ArrayList<>();
    private final ArrayList<VideoItem> pending = new ArrayList<>();

    void clear() {
        this.active.clear();
        this.pending.clear();
    }

    int activeRowCount() {
        return this.active.size() / 2;
    }

    int activeItemCount() {
        return this.active.size();
    }

    int pendingRowCount() {
        return this.pending.size() / 2;
    }

    boolean hasPendingItems() {
        return !this.pending.isEmpty();
    }

    void enqueueItems(List<VideoItem> items) {
        if (items != null && !items.isEmpty()) {
            this.pending.addAll(items);
        }
    }

    /**
     * Reset the Bilibili grid queue to the supplied list so switching back from
     * the immersive feed can reuse already-loaded videos instead of refetching.
     */
    void seed(List<VideoItem> items) {
        this.active.clear();
        this.pending.clear();
        if (items == null || items.isEmpty()) return;
        int count = items.size() - (items.size() & 1);
        for (int i = 0; i < count; i += 1) {
            VideoItem item = items.get(i);
            if (item != null) this.active.add(item);
        }
    }

    List<VideoItem> snapshot() {
        return new ArrayList<>(this.active);
    }

    List<VideoItem> appendPendingRows(int rows) {
        if (rows <= 0) {
            return Collections.emptyList();
        }
        int availableRows = this.pending.size() / 2;
        int takeRows = Math.min(rows, availableRows);
        if (takeRows <= 0) {
            return Collections.emptyList();
        }
        int count = takeRows * 2;
        List<VideoItem> appended = new ArrayList<>(this.pending.subList(0, count));
        this.pending.subList(0, count).clear();
        this.active.addAll(appended);
        return appended;
    }

    boolean removeBvid(String bvid, long aid) {
        for (int i = this.active.size() - 1; i >= 0; i -= 1) {
            VideoItem item = this.active.get(i);
            if (matches(item, bvid, aid)) {
                // Keep the two-column row pairing intact: remove the hidden card
                // together with its pair instead of leaving an odd tail.
                int partner = (i & 1) == 0 ? i + 1 : i - 1;
                int first = Math.max(i, partner);
                int second = Math.min(i, partner);
                if (!(partner >= 0 && partner < this.active.size())) {
                    first = -1;
                    second = i;
                }
                if (first >= 0 && first < this.active.size()) this.active.remove(first);
                if (second >= 0 && second < this.active.size()) this.active.remove(second);
                return true;
            }
        }
        for (int i = this.pending.size() - 1; i >= 0; i -= 1) {
            VideoItem item = this.pending.get(i);
            if (matches(item, bvid, aid)) {
                int partner = (i & 1) == 0 ? i + 1 : i - 1;
                int first = Math.max(i, partner);
                int second = Math.min(i, partner);
                if (!(partner >= 0 && partner < this.pending.size())) {
                    first = -1;
                    second = i;
                }
                if (first >= 0 && first < this.pending.size()) this.pending.remove(first);
                if (second >= 0 && second < this.pending.size()) this.pending.remove(second);
                return true;
            }
        }
        return false;
    }

    private static boolean matches(VideoItem item, String bvid, long aid) {
        if (item == null) return false;
        if (bvid != null && !bvid.isEmpty() && bvid.equals(item.bvid)) return true;
        return (item.bvid == null || item.bvid.isEmpty()) && aid > 0 && item.aid == aid;
    }

    boolean containsBvid(String bvid, long aid) {
        for (VideoItem item : this.active) {
            if (item == null) continue;
            if ((bvid != null && !bvid.isEmpty() && bvid.equals(item.bvid))
                    || (item.bvid == null || item.bvid.isEmpty()) && aid > 0 && item.aid == aid) {
                return true;
            }
        }
        for (VideoItem item : this.pending) {
            if (item == null) continue;
            if ((bvid != null && !bvid.isEmpty() && bvid.equals(item.bvid))
                    || (item.bvid == null || item.bvid.isEmpty()) && aid > 0 && item.aid == aid) {
                return true;
            }
        }
        return false;
    }

    boolean removeFirstRows(int rows) {
        if (rows <= 0) {
            return false;
        }
        int count = Math.min(this.active.size(), rows * 2);
        if (count <= 0) {
            return false;
        }
        this.active.subList(0, count).clear();
        return true;
    }
}
