package com.one.client.ui;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.bumptech.glide.Glide;
import com.google.android.material.tabs.TabLayout;
import com.one.client.R;
import com.one.client.net.Item;
import com.one.client.net.OneClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final Handler ui = new Handler(Looper.getMainLooper());

    private OneClient client;
    private Adapter adapter;
    private SwipeRefreshLayout refresh;
    private View loading;
    private TextView status;
    private TabLayout tabs;

    private android.widget.Button accountBtn;
    private static final int REQ_LOGIN = 1001;

    private final List<JSONObject> navigations = new ArrayList<>();
    private int currentNavIndex = -1;
    private int page = 1;
    private boolean loadingMore = false;
    private boolean hasMore = true;
    private boolean actorMode = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        client = OneClient.get(this);
        refresh = findViewById(R.id.refresh);
        loading = findViewById(R.id.loading);
        status = findViewById(R.id.status);
        tabs = findViewById(R.id.tabs);

        RecyclerView list = findViewById(R.id.list);
        list.setLayoutManager(new GridLayoutManager(this, 2));
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (dy <= 0 || loadingMore || !hasMore) return;
                GridLayoutManager lm = (GridLayoutManager) rv.getLayoutManager();
                if (lm != null && lm.findLastVisibleItemPosition() >= adapter.getItemCount() - 4) {
                    loadPage(page + 1);
                }
            }
        });

        refresh.setOnRefreshListener(() -> {
            if (currentNavIndex >= 0 && currentNavIndex < navigations.size()) {
                loadNav(currentNavIndex, true);
            } else {
                bootstrap();
            }
        });

        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) {
                loadNav(tab.getPosition(), true);
            }
            @Override public void onTabUnselected(TabLayout.Tab tab) { }
            @Override public void onTabReselected(TabLayout.Tab tab) { }
        });

        // 右上角登录 / 已登录入口
        accountBtn = findViewById(R.id.account);
        accountBtn.setOnClickListener(v -> {
            if (client.isLoggedIn()) {
                new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle("账号")
                        .setMessage("已登录\n\nuser_key: "
                                + client.userKey().substring(0, Math.min(8, client.userKey().length()))
                                + "…")
                        .setPositiveButton("退出登录", (d, w) -> pool.execute(() -> {
                            try { client.logout(); } catch (Exception ignored) { }
                            ui.post(() -> {
                                accountBtn.setText("登录");
                                bootstrap();
                            });
                        }))
                        .setNegativeButton("取消", null)
                        .show();
            } else {
                startActivityForResult(
                        new android.content.Intent(this, LoginActivity.class), REQ_LOGIN);
            }
        });
        accountBtn.setText(client.isLoggedIn() ? "已登录" : "登录");

        bootstrap();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_LOGIN && resultCode == RESULT_OK) {
            accountBtn.setText("已登录");
            // 重新拉一次，登录后可见内容会变多
            if (currentNavIndex >= 0) loadNav(currentNavIndex, true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (accountBtn != null) {
            accountBtn.setText(client.isLoggedIn() ? "已登录" : "登录");
        }
    }

    /** 第一步：bootstrap 拿游客 token，再取分类 */
    private void bootstrap() {
        loading.setVisibility(View.VISIBLE);
        status.setVisibility(View.GONE);
        pool.execute(() -> {
            try {
                JSONObject boot = client.bootstrap();
                if (boot.optInt("code") != 200) {
                    throw new Exception("bootstrap 失败: " + boot.optString("message"));
                }
                JSONObject nav = client.mainNavigations();
                JSONArray list = nav.optJSONObject("data") != null
                        ? nav.getJSONObject("data").optJSONArray("list") : null;

                ui.post(() -> {
                    loading.setVisibility(View.GONE);
                    navigations.clear();
                    tabs.removeAllTabs();
                    if (list != null) {
                        for (int i = 0; i < list.length(); i++) {
                            JSONObject o = list.optJSONObject(i);
                            if (o == null) continue;
                            navigations.add(o);
                            tabs.addTab(tabs.newTab().setText(o.optString("name")));
                        }
                    }
                    if (navigations.isEmpty()) {
                        showStatus("没有分类数据");
                    } else {
                        loadNav(0, true);
                    }
                });
            } catch (Exception e) {
                ui.post(() -> {
                    loading.setVisibility(View.GONE);
                    showStatus("加载失败：" + e.getMessage());
                });
            }
        });
    }

    /** 加载某个分类下的作者列表 */
    private void loadNav(int index, boolean reset) {
        if (index < 0 || index >= navigations.size()) return;
        currentNavIndex = index;
        actorMode = true;
        if (reset) {
            page = 1;
            hasMore = true;
            adapter.clear();
        }
        JSONObject nav = navigations.get(index);
        String navId = nav.optString("id");
        String tagIds = "";
        JSONArray tags = nav.optJSONArray("tags");
        if (tags != null && tags.length() > 0) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < tags.length(); i++) {
                JSONObject t = tags.optJSONObject(i);
                if (t == null) continue;
                if (sb.length() > 0) sb.append(',');
                sb.append(t.optString("id"));
            }
            tagIds = sb.toString();
        }
        loadPage(1, navId, tagIds);
    }

    private void loadPage(int p) {
        if (loadingMore || !hasMore) return;
        if (currentNavIndex < 0) return;
        JSONObject nav = navigations.get(currentNavIndex);
        String tagIds = "";
        JSONArray tags = nav.optJSONArray("tags");
        if (tags != null && tags.length() > 0) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < tags.length(); i++) {
                JSONObject t = tags.optJSONObject(i);
                if (t == null) continue;
                if (sb.length() > 0) sb.append(',');
                sb.append(t.optString("id"));
            }
            tagIds = sb.toString();
        }
        loadPage(p, nav.optString("id"), tagIds);
    }

    private void loadPage(int p, String navId, String tagIds) {
        loadingMore = true;
        final int targetPage = p;
        pool.execute(() -> {
            try {
                JSONObject r = client.navActors(navId, targetPage, 20, tagIds);
                JSONArray arr = r.optJSONObject("data") != null
                        ? r.getJSONObject("data").optJSONArray("list") : null;
                List<Item> items = Item.list(arr, true, client);
                ui.post(() -> {
                    loadingMore = false;
                    refresh.setRefreshing(false);
                    loading.setVisibility(View.GONE);
                    if (items.isEmpty()) {
                        hasMore = false;
                        if (adapter.getItemCount() == 0) {
                            showStatus(targetPage == 1
                                    ? "该分类暂无内容（可能需要登录）" : "没有更多了");
                        }
                    } else {
                        page = targetPage;
                        adapter.addAll(items);
                        status.setVisibility(View.GONE);
                    }
                });
            } catch (Exception e) {
                ui.post(() -> {
                    loadingMore = false;
                    refresh.setRefreshing(false);
                    loading.setVisibility(View.GONE);
                    showStatus("加载失败：" + e.getMessage());
                });
            }
        });
    }

    private void showStatus(String text) {
        status.setText(text);
        status.setVisibility(View.VISIBLE);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        pool.shutdownNow();
    }

    // ---------------- Adapter ----------------

    private class Adapter extends RecyclerView.Adapter<Adapter.VH> {

        private final List<Item> data = new ArrayList<>();

        void clear() {
            data.clear();
            notifyDataSetChanged();
        }

        void addAll(List<Item> items) {
            int start = data.size();
            data.addAll(items);
            notifyItemRangeInserted(start, items.size());
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_card, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            Item it = data.get(position);
            h.title.setText(it.title);
            h.subtitle.setText(it.subtitle);
            h.extra.setText(it.extra == null ? "" : it.extra);
            Glide.with(h.cover.getContext())
                    .load(it.cover)
                    .placeholder(R.color.transparent)
                    .into(h.cover);
            h.itemView.setOnClickListener(v -> DetailActivity.start(
                    MainActivity.this, it.id, it.title, it.cover));
        }

        @Override
        public int getItemCount() {
            return data.size();
        }

        class VH extends RecyclerView.ViewHolder {
            final ImageView cover;
            final TextView title;
            final TextView subtitle;
            final TextView extra;

            VH(@NonNull View v) {
                super(v);
                cover = v.findViewById(R.id.cover);
                title = v.findViewById(R.id.title);
                subtitle = v.findViewById(R.id.subtitle);
                extra = v.findViewById(R.id.extra);
            }
        }
    }
}
