package com.example.easytap.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.easytap.R;
import com.example.easytap.core.App;
import com.example.easytap.core.EdgeToEdge;
import com.example.easytap.core.Executors;
import com.example.easytap.data.model.Scheme;
import com.example.easytap.data.repo.SchemeRepository;
import com.example.easytap.data.repo.TaskCenter;
import com.example.easytap.databinding.ActivityMainBinding;
import com.example.easytap.permission.PermissionCenter;
import com.example.easytap.permission.PermissionState;
import com.example.easytap.record.PointPicker;
import com.example.easytap.service.FloatWindowService;
import com.example.easytap.ui.adapter.SchemeAdapter;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import java.util.ArrayList;
import java.util.List;

/** 首页：权限提示条 + 方案列表 + 新建 FAB + 悬浮窗开关。 */
public final class MainActivity extends AppCompatActivity {
    private static final String TAG = "MainActivity";
    private static final int REQ_NOTIFY = 100;

    private ActivityMainBinding binding;
    private SchemeAdapter adapter;
    private final List<Scheme> schemeCache = new ArrayList<>();
    private long currentId = 0L;
    private long lastFabClick = 0L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        EdgeToEdge.apply(this, binding.getRoot());

        setupList();
        setupListeners();
        observePermission();
        observeSchemes();
        observeCurrentTask();
    }

    private void setupList() {
        adapter = new SchemeAdapter(new SchemeAdapter.Listener() {
            @Override
            public void onOpen(Scheme s) {
                openScheme(s.id);
            }

            @Override
            public void onDelete(Scheme s) {
                confirmDelete(s);
            }
        });
        binding.schemeList.setLayoutManager(new LinearLayoutManager(this));
        binding.schemeList.setAdapter(adapter);
    }

    private void setupListeners() {
        binding.floatSwitch.setChecked(TaskCenter.get(this).floatBallEnabled());
        binding.floatSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (checked && !PermissionCenter.canDrawOverlays(MainActivity.this)) {
                btn.setChecked(false);
                snackbarOverlay();
                return;
            }
            TaskCenter.get(this).setFloatBallEnabled(checked);
            if (!checked) {
                FloatWindowService.hide(this);
            }
        });

        binding.fab.setOnClickListener(v -> {
            long now = System.currentTimeMillis();
            if (now - lastFabClick < 300L) return;
            lastFabClick = now;
            doNew();
        });
    }

    private void observePermission() {
        PermissionCenter.get(this).state().observe(this, this::renderPermBar);
    }

    private void observeSchemes() {
        SchemeRepository.get(this).observeSchemes().observe(this, list -> {
            schemeCache.clear();
            if (list != null) schemeCache.addAll(list);
            adapter.submitList(list);
            int size = list == null ? 0 : list.size();
            binding.emptyView.setVisibility(size == 0 ? View.VISIBLE : View.GONE);
            binding.toolbar.setTitle(getString(R.string.scheme_list_title, size));
        });
    }

    private void observeCurrentTask() {
        TaskCenter.get(this).currentIdLive().observe(this, id -> {
            currentId = id == null ? 0L : id;
            adapter.setCurrentId(currentId);
        });
    }

    private void renderPermBar(PermissionState s) {
        binding.permBar.removeAllViews();
        if (s == null) return;
        boolean any = false;
        if (!s.accessibility || !s.serviceReady) {
            boolean starting = s.accessibility && !s.serviceReady;
            addPermRow(starting ? R.string.perm_a11y_starting : R.string.perm_a11y_name,
                    v -> PermissionCenter.get(this).gotoAccessibilitySettings(this));
            any = true;
        }
        if (!s.overlay) {
            addPermRow(R.string.perm_overlay_name,
                    v -> PermissionCenter.get(this).gotoOverlaySettings(this));
            any = true;
        }
        if (!s.notification) {
            addPermRow(R.string.perm_notify_name,
                    v -> PermissionCenter.get(this).requestNotificationPermission(this, REQ_NOTIFY));
            any = true;
        }
        binding.permBar.setVisibility(any ? View.VISIBLE : View.GONE);
        binding.romHint.setVisibility((!s.accessibility || !s.serviceReady) ? View.VISIBLE : View.GONE);
    }

    private void addPermRow(int textRes, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(8), dp(16), dp(8));

        TextView warn = new TextView(this);
        warn.setText("⚠");
        warn.setTextSize(14);

        TextView label = new TextView(this);
        label.setText(textRes);
        label.setTextSize(14);
        label.setTextColor(0xFF7A5200);

        TextView go = new TextView(this);
        go.setText(R.string.perm_action_grant);
        go.setTextColor(0xFF4F7CFF);
        go.setPadding(dp(12), 0, 0, 0);
        go.setOnClickListener(onClick);

        row.addView(warn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        labelLp.leftMargin = dp(4);
        row.addView(label, labelLp);
        row.addView(go, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        binding.permBar.addView(row);
    }

    // ---------- 操作 ----------

    private void doNew() {
        String name = getString(R.string.scheme_unnamed, schemeCache.size() + 1);
        Executors.io().execute(() -> {
            long id = SchemeRepository.get(this).createScheme(name);
            Executors.main().post(() -> {
                if (id == 0L) {
                    toast(R.string.scheme_limit_reached);
                    return;
                }
                openScheme(id);
            });
        });
    }

    private void openScheme(long id) {
        TaskCenter.get(this).load(id);
        Intent it = new Intent(this, SchemeDetailActivity.class);
        it.putExtra(SchemeDetailActivity.EXTRA_SCHEME_ID, id);
        startActivity(it);
    }

    private void confirmDelete(Scheme s) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.scheme_delete_title)
                .setMessage(getString(R.string.scheme_delete_message, s.name))
                .setPositiveButton(R.string.common_delete, (d, w) ->
                        Executors.io().execute(() -> {
                            SchemeRepository.get(this).deleteScheme(s.id);
                            Executors.main().post(() -> toast(R.string.common_deleted));
                        }))
                .setNegativeButton(R.string.common_cancel, null)
                .show();
    }

    // ---------- 生命周期 ----------

    @Override
    protected void onResume() {
        super.onResume();
        PermissionCenter.get(this).refresh();
        // 悬浮窗可能在面板里被「关闭」，回前台时按真实状态回显开关
        boolean floatEnabled = TaskCenter.get(this).floatBallEnabled();
        if (binding.floatSwitch.isChecked() != floatEnabled) {
            binding.floatSwitch.setChecked(floatEnabled);
        }
        FloatWindowService.hide(this);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (PointPicker.isPicking()) return;
        if (!App.isForeground() && TaskCenter.get(this).floatBallEnabled()
                && PermissionCenter.canDrawOverlays(this)) {
            FloatWindowService.show(this);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIFY) {
            PermissionCenter.get(this).refresh();
            if (!PermissionCenter.canPostNotification(this)) {
                toast(R.string.perm_notify_missing);
            }
        }
    }

    private void snackbarOverlay() {
        Snackbar.make(binding.getRoot(), R.string.perm_overlay_missing, Snackbar.LENGTH_SHORT)
                .setAction(R.string.perm_action_grant,
                        v -> PermissionCenter.get(this).gotoOverlaySettings(this))
                .show();
    }

    private void toast(int resId) {
        Toast.makeText(this, resId, Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
