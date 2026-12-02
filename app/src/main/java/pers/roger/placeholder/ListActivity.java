package pers.roger.placeholder;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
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
     * 只查询一次应用列表，并在后台线程执行，避免阻塞 UI。
     *
     * 使用 ApplicationInfo 而不是带有 Activity 明细的 PackageInfo，
     * 本页面只需要应用名称、包名和图标，不需要 GET_ACTIVITIES。
     */
    private void loadInstalledApplications() {
        queryExecutor.execute(() -> {
            try {
                List<ApplicationInfo> applications =
                        getPackageManager().getInstalledApplications(0);

                // 拷贝一份列表交给 Adapter，避免持有系统返回的集合。
                List<ApplicationInfo> result =
                        new ArrayList<>(applications);

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }

                    AppsAdapter adapter =
                            new AppsAdapter(this, getPackageManager(), result);
                    listview_main.setAdapter(adapter);

                    loading.setText("已加载 " + result.size() + " 个应用");
                    listview_main.setVisibility(View.VISIBLE);
                    progressBar.setVisibility(View.GONE);
                    loading.setVisibility(View.GONE);

                    Log.i(TAG, "Loaded installed applications: " + result.size());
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
        super.onDestroy();
    }
}


class AppsAdapter extends RecyclerView.Adapter<AppsViewHolder> {

    private static final String TAG = "AppsAdapter";

    private final List<ApplicationInfo> appInfos;
    private final PackageManager packageManager;
    private final Activity context;

    AppsAdapter(Activity context,
                PackageManager packageManager,
                List<ApplicationInfo> appInfos) {
        this.context = context;
        this.packageManager = packageManager;
        this.appInfos = new ArrayList<>(appInfos);
    }

    @NonNull
    @Override
    public AppsViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View itemView = LayoutInflater.from(context)
                .inflate(R.layout.item_app, parent, false);

        itemView.setOnClickListener(v -> {
            Object tag = v.getTag();
            if (!(tag instanceof ApplicationInfo)) {
                return;
            }

            ApplicationInfo appInfo = (ApplicationInfo) tag;
            String packageName = appInfo.packageName;
            String appName = packageManager
                    .getApplicationLabel(appInfo).toString();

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
        ApplicationInfo appInfo = appInfos.get(position);

        holder.apps_title.setText(packageManager
                .getApplicationLabel(appInfo).toString());
        holder.apps_pkg.setText(appInfo.packageName);
        holder.itemView.setTag(appInfo);

        // 只为当前屏幕需要显示的条目加载图标，避免在构造 Adapter 时
        // 一次性解码数百个图标造成卡顿。
        try {
            Drawable icon = packageManager.getApplicationIcon(appInfo);
            holder.imageView.setImageDrawable(icon);
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to load icon: " + appInfo.packageName, e);
            holder.imageView.setImageDrawable(
                    packageManager.getDefaultActivityIcon()
            );
        }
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
