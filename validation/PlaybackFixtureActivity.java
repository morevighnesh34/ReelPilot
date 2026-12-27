package com.reelpilot.validation;

import android.app.Activity;
import android.media.MediaPlayer;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.graphics.Color;
import android.widget.*;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Validation-only cross-process player. Never bundled into ReelPilot. No social-app claims. */
public class PlaybackFixtureActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private MediaSession session;
    private TextView status;
    private int page = 0;
    private boolean ended;
    private final Runnable sample = new Runnable() {
        public void run() {
            publish();
            handler.postDelayed(this, 200);
        }
    };
    public void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            // An actual decoded 8-second PCM media file, with no audible content.
            File file = new File(getFilesDir(), "fixture.wav");
            byte[] data = new byte[8000 * 2 * 8];
            ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            header.put(new byte[]{'R','I','F','F'}).putInt(36 + data.length);
            header.put(new byte[]{'W','A','V','E','f','m','t',' '}).putInt(16).putShort((short)1).putShort((short)1);
            header.putInt(8000).putInt(16000).putShort((short)2).putShort((short)16);
            header.put(new byte[]{'d','a','t','a'}).putInt(data.length);
            try (FileOutputStream output = new FileOutputStream(file)) { output.write(header.array()); output.write(data); }
            player = new MediaPlayer(); player.setDataSource(file.getAbsolutePath()); player.prepare();
            player.setOnCompletionListener(p -> { ended = true; publish(); Log.i("ReelPilotFixture", "MEDIA_END page=" + page); });
            session = new MediaSession(this, "ReelPilot validation player");
            session.setCallback(new MediaSession.Callback() {
                public void onPlay() { play(); Log.i("ReelPilotFixture", "MEDIA_PLAY page=" + page); }
                public void onPause() { pause(); Log.i("ReelPilotFixture", "MEDIA_PAUSE page=" + page); }
            });
            session.setActive(true);
            LinearLayout layout = new LinearLayout(this); layout.setOrientation(LinearLayout.VERTICAL);
            status = new TextView(this); status.setTextSize(18); status.setPadding(20,20,20,20); layout.addView(status);
            LinearLayout controls = new LinearLayout(this);
            Button play = new Button(this); play.setText("Play video"); play.setOnClickListener(v -> play()); controls.addView(play);
            Button pause = new Button(this); pause.setText("Pause video"); pause.setOnClickListener(v -> pause()); controls.addView(pause);
            Button restart = new Button(this); restart.setText("Restart fixture"); restart.setOnClickListener(v -> { player.seekTo(0); play(); }); controls.addView(restart);
            layout.addView(controls);
            ScrollView scroll = new ScrollView(this); LinearLayout feed = new LinearLayout(this); feed.setOrientation(LinearLayout.VERTICAL);
            final int pageHeight = getResources().getDisplayMetrics().heightPixels / 2;
            for (int i = 0; i < 20; i++) {
                TextView item = new TextView(this); item.setText("Validation media " + i + "\nNative scroll target\n8 seconds of actual MediaPlayer playback");
                item.setTextSize(28); item.setTextColor(Color.WHITE); item.setPadding(30,60,30,30);
                item.setBackgroundColor(Color.rgb(35 + i * 5, 30, 85 + i * 4));
                feed.addView(item, new LinearLayout.LayoutParams(-1, pageHeight));
            }
            scroll.addView(feed); layout.addView(scroll, new LinearLayout.LayoutParams(-1,0,1)); setContentView(layout);
            scroll.setOnScrollChangeListener((v,x,y,oldX,oldY) -> {
                int next = Math.min(19, y / pageHeight);
                if (next != page) { page = next; player.pause(); player.seekTo(0); metadata(); play(); Log.i("ReelPilotFixture", "NAVIGATION page=" + page); }
            });
            metadata(); play(); handler.post(sample);
        } catch (Exception e) { throw new IllegalStateException("Fixture failed", e); }
    }
    private void metadata() {
        session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "fixture:" + page)
            .putString(MediaMetadata.METADATA_KEY_TITLE, "Validation " + page).putLong(MediaMetadata.METADATA_KEY_DURATION, player.getDuration()).build());
    }
    private void play() { ended = false; player.start(); publish(); }
    private void pause() { player.pause(); ended = false; publish(); }
    private void publish() {
        if (player == null || session == null) return;
        int position = ended ? player.getDuration() : player.getCurrentPosition();
        int state = ended ? PlaybackState.STATE_STOPPED : player.isPlaying() ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
        session.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE)
            .setState(state, position, player.isPlaying() ? 1f : 0f, SystemClock.elapsedRealtime()).build());
        if (status != null) status.setText("Fixture " + page + " · " + position + "/" + player.getDuration() + "ms · " + (ended ? "ENDED" : player.isPlaying() ? "PLAYING" : "PAUSED"));
    }
    public void onDestroy() {
        handler.removeCallbacks(sample);
        if (session != null) session.release();
        if (player != null) player.release();
        super.onDestroy();
    }
}
