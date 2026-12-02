package pers.roger.placeholder;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.content.res.Resources;
import android.util.LruCache;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ListActivity extends AppCompatActivity {

    private static final String TAG = "ListActivity";

    private RecyclerView listview_main;
    private ProgressBar progressBar;
    private TextView loading;
    private AppsAdapter appsAdapter;

    private final ExecutorService queryExecutor =
            Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_list);

        listview_main = findViewById(R.id.listview_main);
        progressBar = findViewById(R.id.progressBar);
        loading = findViewById(R.id.loading);

        listview_main.setLayoutManager(new LinearLayoutManager(this));
        // 不再预先缓存 100 个 View，避免额外占用内存。
        listview_main.setItemViewCacheSize(12);

        loading.setText("正在读取已安装应用…");
        loadInstalledApplications();
    }

    /**
     * 只显示用户安装的应用，并按最后更新时间倒序排列。
     *
     * getInstalledApplications() 用于取得轻量的 ApplicationInfo 列表；
     * 对每个用户应用单独读取 PackageInfo.lastUpdateTime，避免一次性
     * 通过 Binder 传输数百个完整 PackageInfo。
     */
    private void loadInstalledApplications() {
        queryExecutor.execute(() -> {
            try {
                List<ApplicationInfo> applications =
                        getPackageManager().getInstalledApplications(0);

                List<AppEntry> userApplications = new ArrayList<>();
                PackageManager pm = getPackageManager();

                for (ApplicationInfo app : applications) {
                    // 系统应用以及系统应用的更新版本都不参与替换，因此过滤掉。
                    int systemFlags = ApplicationInfo.FLAG_SYSTEM
                            | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP;
                    if ((app.flags & systemFlags) != 0) {
                        continue;
                    }

                    long lastUpdateTime = 0L;
                    try {
                        lastUpdateTime = pm.getPackageInfo(app.packageName, 0)
                                .lastUpdateTime;
                    } catch (PackageManager.NameNotFoundException ignored) {
                        // 查询期间应用可能刚好被卸载；保留条目并排在时间较早的位置。
                    } catch (RuntimeException e) {
                        Log.w(TAG, "Unable to read update time: " + app.packageName, e);
                    }

                    String appName;
                    try {
                        appName = pm.getApplicationLabel(app).toString();
                    } catch (RuntimeException e) {
                        appName = app.packageName;
                    }
                    userApplications.add(new AppEntry(app, appName, lastUpdateTime));
                }

                // 最近更新（通常也是最近安装）的应用排在最前面。
                java.util.Collections.sort(userApplications,
                        (left, right) -> Long.compare(
                                right.lastUpdateTime, left.lastUpdateTime));

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }

                    appsAdapter = new AppsAdapter(this, pm, userApplications);
                    listview_main.setAdapter(appsAdapter);

                    Log.i(TAG, "Loaded user applications: " + userApplications.size());
                    listview_main.setVisibility(View.VISIBLE);
                    progressBar.setVisibility(View.GONE);
                    loading.setVisibility(View.GONE);
                });
            } catch (RuntimeException e) {
                Log.e(TAG, "Failed to query installed applications", e);

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    progressBar.setVisibility(View.GONE);
                    loading.setVisibility(View.VISIBLE);
                    loading.setText("读取应用列表失败，请重试");
                    Toast.makeText(
                            this,
                            "读取应用列表失败：" + e.getMessage(),
                            Toast.LENGTH_LONG
                    ).show();
                });
            }
        });
    }

    @Override
    protected void onDestroy() {
        queryExecutor.shutdownNow();
        if (appsAdapter != null) {
            appsAdapter.shutdown();
        }
        super.onDestroy();
    }
}


/** 应用信息及最后更新时间。 */
class AppEntry {
    final ApplicationInfo appInfo;
    final String appName;
    final long lastUpdateTime;

    AppEntry(ApplicationInfo appInfo, String appName, long lastUpdateTime) {
        this.appInfo = appInfo;
        this.appName = appName;
        this.lastUpdateTime = lastUpdateTime;
    }
}

class AppsAdapter extends RecyclerView.Adapter<AppsViewHolder> {

    private static final String TAG = "AppsAdapter";

    private final List<AppEntry> appInfos;
    private final PackageManager packageManager;
    private final Activity context;
    private final Resources resources;
    private final ExecutorService iconExecutor = Executors.newFixedThreadPool(3);
    private final LruCache<String, Drawable.ConstantState> iconCache =
            new LruCache<String, Drawable.ConstantState>(80);

    AppsAdapter(Activity context,
                PackageManager packageManager,
                List<AppEntry> appInfos) {
        this.context = context;
        this.packageManager = packageManager;
        this.resources = context.getResources();
        this.appInfos = new ArrayList<>(appInfos);
    }

    @NonNull
    @Override
    public AppsViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View itemView = LayoutInflater.from(context)
                .inflate(R.layout.item_app, parent, false);

        itemView.setOnClickListener(v -> {
            Object tag = v.getTag();
            if (!(tag instanceof AppEntry)) {
                return;
            }

            AppEntry entry = (AppEntry) tag;
            ApplicationInfo appInfo = entry.appInfo;
            String packageName = appInfo.packageName;
            String appName = entry.appName;

            ClipboardManager clipboard = (ClipboardManager)
                    context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                ClipData clip = ClipData.newPlainText("simple text", packageName);
                clipboard.setPrimaryClip(clip);
            }

            Toast.makeText(
                    context,
                    "Copy Success: " + packageName,
                    Toast.LENGTH_SHORT
            ).show();

            Log.i(TAG, packageName);

            Intent intent = new Intent();
            intent.putExtra("SELECT_PACKAGE_NAME", packageName);
            intent.putExtra("SELECT_APP_NAME", appName);

            context.setResult(Activity.RESULT_OK, intent);
            context.finish();
        });

        return new AppsViewHolder(itemView);
    }

    @Override
    public void onBindViewHolder(@NonNull AppsViewHolder holder, int position) {
        ApplicationInfo appInfo = appInfos.get(position).appInfo;

        AppEntry entry = appInfos.get(position);
        holder.apps_title.setText(entry.appName);
        holder.apps_pkg.setText(appInfo.packageName);
        holder.itemView.setTag(entry);

        // 先显示默认图标；真实图标在后台线程加载，避免阻塞主线程。
        holder.imageView.setTag(appInfo.packageName);
        holder.imageView.setImageDrawable(packageManager.getDefaultActivityIcon());

        Drawable cachedIcon = getCachedIcon(appInfo.packageName);
        if (cachedIcon != null) {
            holder.imageView.setImageDrawable(cachedIcon);
            return;
        }

        final String packageName = appInfo.packageName;
        iconExecutor.execute(() -> {
            Drawable loadedIcon = null;
            try {
                loadedIcon = packageManager.getApplicationIcon(appInfo);
            } catch (RuntimeException e) {
                Log.w(TAG, "Unable to load icon: " + packageName, e);
            }

            if (loadedIcon == null) {
                return;
            }

            Drawable.ConstantState state = loadedIcon.getConstantState();
            if (state != null) {
                synchronized (iconCache) {
                    iconCache.put(packageName, state);
                }
            }

            final Drawable result = state != null
                    ? state.newDrawable(resources)
                    : loadedIcon;

            if (!context.isFinishing() && !context.isDestroyed()) {
                holder.imageView.post(() -> {
                    Object currentTag = holder.imageView.getTag();
                    if (packageName.equals(currentTag)) {
                        holder.imageView.setImageDrawable(result);
                    }
                });
            }
        });
    }

    private Drawable getCachedIcon(String packageName) {
        synchronized (iconCache) {
            Drawable.ConstantState state = iconCache.get(packageName);
            return state == null ? null : state.newDrawable(resources);
        }
    }

    @Override
    public void onViewRecycled(@NonNull AppsViewHolder holder) {
        holder.imageView.setTag(null);
        holder.imageView.setImageDrawable(null);
        super.onViewRecycled(holder);
    }

    void shutdown() {
        iconExecutor.shutdownNow();
        iconCache.evictAll();
    }

    @Override
    public int getItemCount() {
        return appInfos.size();
    }
}

class AppsViewHolder extends RecyclerView.ViewHolder {

    final TextView apps_title;
    final TextView apps_pkg;
    final ImageView imageView;

    AppsViewHolder(@NonNull View itemView) {
        super(itemView);
        apps_title = itemView.findViewById(R.id.apps_title);
        apps_pkg = itemView.findViewById(R.id.apps_pkg);
        imageView = itemView.findViewById(R.id.apps_icon);
    }
}
