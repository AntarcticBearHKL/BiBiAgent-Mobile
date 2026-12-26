package com.biibiagent.app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import androidx.core.app.NotificationManagerCompat;
import androidx.media3.common.ForwardingPlayer;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.session.MediaSession;

/* JADX INFO: loaded from: classes3.dex */
final class PlaybackSession {
    private static MediaSession session;
    private static Player attachedPlayer;

    private PlaybackSession() {
    }

    static void clearNotification(Context context) {
        if (context == null) {
            return;
        }
        try {
            NotificationManagerCompat.from(context).cancel(1101);
        } catch (Throwable ignored) {
        }
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                NotificationManager manager = (NotificationManager) context.getSystemService("notification");
                if (manager != null) {
                    manager.deleteNotificationChannel("biibiagent_playback");
                }
            } catch (Throwable ignored) {
            }
        }
    }

    static void attach(Context context, Player player, VideoItem item) {
        clearNotification(context);
        if (context == null || player == null || item == null || !PlaybackSettings.lockScreen(context)) {
            detach(player);
            return;
        }
        release();
        MediaMetadata.Builder metadata = new MediaMetadata.Builder()
            .setTitle(item.title == null ? "" : item.title)
            .setArtist(item.owner == null ? "" : item.owner);
        if (item.pic != null && !item.pic.isEmpty()) {
            try {
                metadata.setArtworkUri(Uri.parse(item.pic));
            } catch (Throwable ignored) {
            }
        }
        final MediaMetadata value = metadata.build();
        Player wrapped = new ForwardingPlayer(player) {
            @Override // androidx.media3.common.ForwardingPlayer, androidx.media3.common.Player
            public MediaItem getCurrentMediaItem() {
                MediaItem base = super.getCurrentMediaItem();
                return base == null ? null : base.buildUpon().setMediaMetadata(value).build();
            }

            @Override // androidx.media3.common.ForwardingPlayer, androidx.media3.common.Player
            public MediaItem getMediaItemAt(int index) {
                MediaItem base = super.getMediaItemAt(index);
                return base == null ? null : base.buildUpon().setMediaMetadata(value).build();
            }
        };
        try {
            PendingIntent intent = PendingIntent.getActivity(context, 0,
                new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            session = new MediaSession.Builder(context, wrapped)
                .setSessionActivity(intent)
                .build();
            attachedPlayer = player;
        } catch (Throwable th) {
            session = null;
            attachedPlayer = null;
        }
    }

    static void detach(Player player) {
        if (session == null) {
            return;
        }
        if (player != null && attachedPlayer != player) {
            return;
        }
        try {
            session.release();
        } catch (Throwable ignored) {
        }
        session = null;
        attachedPlayer = null;
    }

    private static void release() {
        detach(null);
    }
}
