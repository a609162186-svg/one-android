package com.one.client.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.bumptech.glide.Glide;
import com.one.client.R;
import com.one.client.net.OneClient;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class DetailActivity extends AppCompatActivity {

    private static final String EXTRA_ID = "id";
    private static final String EXTRA_TITLE = "title";
    private static final String EXTRA_COVER = "cover";

    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    public static void start(Context ctx, String id, String title, String cover) {
        Intent i = new Intent(ctx, DetailActivity.class);
        i.putExtra(EXTRA_ID, id);
        i.putExtra(EXTRA_TITLE, title);
        i.putExtra(EXTRA_COVER, cover);
        ctx.startActivity(i);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_detail);

        OneClient client = OneClient.get(this);
        String id = getIntent().getStringExtra(EXTRA_ID);
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        String cover = getIntent().getStringExtra(EXTRA_COVER);

        ImageView coverView = findViewById(R.id.cover);
        TextView titleView = findViewById(R.id.title);
        TextView metaView = findViewById(R.id.meta);
        TextView linksView = findViewById(R.id.links);
        Button playView = findViewById(R.id.play);
        ProgressBar loading = findViewById(R.id.loading);

        titleView.setText(title);
        Glide.with(this).load(cover).into(coverView);

        pool.execute(() -> {
            try {
                JSONObject r = client.articleDetail(id);
                JSONObject d = r.optJSONObject("data");
                if (d == null) {
                    throw new Exception("无数据: " + r.optString("message"));
                }

                String video = d.optString("video_file", d.optString("video", ""));
                String hls = d.optString("video_hls", "");
                String hlsH265 = d.optString("video_hls_h265", "");
                String audio = d.optString("audio_file", d.optString("audio_hls", ""));
                String download = client.absoluteUrl(d.optString("download_original", ""));

                StringBuilder meta = new StringBuilder();
                String pub = d.optString("published_at", "");
                if (!pub.isEmpty()) meta.append(pub).append("  ·  ");
                meta.append("♥ ").append(d.optInt("like_number")).append("  ·  ")
                        .append("👁 ").append(d.optInt("views"));

                StringBuilder links = new StringBuilder();
                links.append("video_file: ").append(video.isEmpty() ? "（空）" : video).append('\n');
                links.append("video_hls: ").append(hls.isEmpty() ? "（空）" : hls).append('\n');
                links.append("video_hls_h265: ").append(hlsH265.isEmpty() ? "（空）" : hlsH265).append('\n');
                links.append("audio: ").append(audio.isEmpty() ? "（空）" : audio).append('\n');
                links.append("download: ").append(download.isEmpty() ? "（空）" : download);

                ui.post(() -> {
                    loading.setVisibility(View.GONE);
                    metaView.setText(meta.toString());
                    linksView.setText(links.toString());

                    String playable = !hls.isEmpty() ? hls
                            : !video.isEmpty() ? video
                            : !hlsH265.isEmpty() ? hlsH265
                            : !audio.isEmpty() ? audio : "";

                    if (playable.isEmpty()) {
                        playView.setVisibility(View.GONE);
                        if (client.isLoggedIn()) {
                            Toast.makeText(this, "该条目没有可用媒体地址（可能需要付费或会员）",
                                    Toast.LENGTH_LONG).show();
                        } else {
                            new androidx.appcompat.app.AlertDialog.Builder(this)
                                    .setTitle("没有可用片源")
                                    .setMessage("当前为游客状态，服务端不会下发视频地址。\n登录后可完整观看。")
                                    .setPositiveButton("去登录", (dd, w) ->
                                            startActivity(new android.content.Intent(
                                                    this, LoginActivity.class)))
                                    .setNegativeButton("返回", null)
                                    .show();
                        }
                    } else {
                        playView.setVisibility(View.VISIBLE);
                        playView.setOnClickListener(v ->
                                PlayerActivity.start(this, playable,
                                        d.optString("title", title)));
                    }
                });
            } catch (Exception e) {
                ui.post(() -> {
                    loading.setVisibility(View.GONE);
                    Toast.makeText(this, "加载失败: " + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        pool.shutdownNow();
    }
}
