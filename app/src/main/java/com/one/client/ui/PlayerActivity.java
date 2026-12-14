package com.one.client.ui;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.ui.PlayerView;

import com.one.client.R;
import com.one.client.net.OneClient;

import java.util.Locale;

/**
 * 播放页。HLS 与直链共用一套 ExoPlayer，
 * 统一注入 App 的 UA 与认证头，避免分片请求被拒。
 */
@OptIn(markerClass = UnstableApi.class)
public class PlayerActivity extends AppCompatActivity {

    private static final String EXTRA_URL = "url";
    private static final String EXTRA_TITLE = "title";

    private ExoPlayer player;

    public static void start(Context ctx, String url, String title) {
        Intent i = new Intent(ctx, PlayerActivity.class);
        i.putExtra(EXTRA_URL, url);
        i.putExtra(EXTRA_TITLE, title);
        ctx.startActivity(i);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_player);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR);

        String url = getIntent().getStringExtra(EXTRA_URL);
        String title = getIntent().getStringExtra(EXTRA_TITLE);

        TextView titleView = findViewById(R.id.title);
        TextView edaView = findViewById(R.id.eda);
        titleView.setText(title);
        edaView.setText("准备中…");

        OneClient client = OneClient.get(this);
        // 分片请求同样需要认证头，否则可能被拒
        java.util.Map<String, String> auth =
                com.one.client.net.OneProtocol.authHeaders(
                        client.deviceId(), client.token(), client.userKey());

        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent(OneProtocolUserAgent.value())
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(20000)
                .setReadTimeoutMs(20000)
                .setDefaultRequestProperties(auth);

        MediaSource source;
        boolean isHls = url != null && (url.contains(".m3u8") || url.contains("m3u8"));
        MediaItem item = MediaItem.fromUri(url);
        if (isHls) {
            source = new HlsMediaSource.Factory(httpFactory).createMediaSource(item);
        } else {
            source = new ProgressiveMediaSource.Factory(httpFactory).createMediaSource(item);
        }

        player = new ExoPlayer.Builder(this).build();
        PlayerView view = findViewById(R.id.player);
        view.setPlayer(player);
        player.setMediaSource(source);
        player.prepare();
        player.setPlayWhenReady(true);

        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_BUFFERING) {
                    edaView.setText(isHls ? "缓冲中 · HLS" : "缓冲中");
                } else if (state == Player.STATE_READY) {
                    long ms = player.getDuration();
                    String dur = ms > 0 ? format(ms) : "--:--";
                    edaView.setText((isHls ? "HLS · " : "") + dur);
                } else if (state == Player.STATE_ENDED) {
                    edaView.setText("播放结束");
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                edaView.setText("播放失败: " + error.getErrorCodeName());
            }
        });

        // 全屏时隐藏底栏文字，交给系统栏控制
        view.setOnClickListener(v -> {
            boolean visible = edaView.getVisibility() == View.VISIBLE;
            edaView.setVisibility(visible ? View.GONE : View.VISIBLE);
            titleView.setVisibility(visible ? View.GONE : View.VISIBLE);
        });
    }

    private static String format(long ms) {
        long total = ms / 1000;
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (player != null) player.pause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (player != null) {
            player.release();
            player = null;
        }
    }

    /** 让 UA 常量在匿名内部类里可用 */
    static final class OneProtocolUserAgent {
        static String value() {
            return com.one.client.net.OneProtocol.USER_AGENT;
        }
    }
}
