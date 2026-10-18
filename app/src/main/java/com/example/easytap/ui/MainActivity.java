package com.example.easytap.ui;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.easytap.R;
import com.example.easytap.core.App;
import com.example.easytap.core.EdgeToEdge;
import com.example.easytap.core.Executors;
import com.example.easytap.core.LogX;
import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.data.model.RepeatMode;
import com.example.easytap.data.model.RunnerState;
import com.example.easytap.data.model.Scheme;
import com.example.easytap.data.repo.SchemeRepository;
import com.example.easytap.data.repo.TaskCenter;
import com.example.easytap.databinding.ActivityMainBinding;
import com.example.easytap.engine.SchemeExecutor;
import com.example.easytap.permission.PermissionCenter;
import com.example.easytap.permission.PermissionState;
import com.example.easytap.record.PointPicker;
import com.example.easytap.record.TouchRecorder;
import com.example.easytap.service.FloatWindowService;
import com.example.easytap.ui.adapter.SchemeAdapter;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

/** 主界面（单页形态）：权限提示条 + 方案设置 + 我的方案列表。 */
public final class MainActivity extends AppCompatActivity {
    private static final String TAG = "MainActivity";

    private ActivityMainBinding binding;
    private SchemeAdapter adapter;
    private final List<Scheme> schemeCache = new ArrayList<>();
    private long currentId = 0L;
    private Scheme currentScheme;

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
        observeRunnerState();
    }

    private void setupList() {
        adapter = new SchemeAdapter(new SchemeAdapter.Listener() {
            @Override
            public void onLoad(Scheme s) {
                if (s.id == TaskCenter.get(MainActivity.this).currentId()) {
                    toast(R.string.toast_already_current);
                    return;
                }
                TaskCenter.get(MainActivity.this).load(s.id);
            }

            @Override
            public void onDelete(Scheme s) {
                confirmDelete(s);
            }

            @Override
            public void onItemClick(Scheme s) {
                TaskCenter.get(MainActivity.this).load(s.id);
            }
        });
        binding.schemeList.setLayoutManager(new LinearLayoutManager(this));
        binding.schemeList.setAdapter(adapter);
    }

    private void setupListeners() {
        binding.floatSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (checked && !PermissionCenter.canDrawOverlays(MainActivity.this)) {
                btn.setChecked(false);
                snackbar(R.string.toast_please_grant_overlay);
                return;
            }
            TaskCenter.get(this).setFloatBallEnabled(checked);
        });

        binding.btnNew.setOnClickListener(v -> doNew());
        binding.btnSave.setOnClickListener(v -> doSave());
        binding.btnMinus.setOnClickListener(v -> changeLoop(-1));
        binding.btnPlus.setOnClickListener(v -> changeLoop(+1));
        binding.infiniteCheck.setOnCheckedChangeListener((cb, checked) -> {
            binding.btnMinus.setEnabled(!checked);
            binding.btnPlus.setEnabled(!checked);
        });
        binding.btnPick.setOnClickListener(v -> doPick());
        binding.btnRecord.setOnClickListener(v -> doRecord());
    }

    private void observePermission() {
        PermissionCenter.get(this).state().observe(this, this::renderPermBar);
    }

    private void observeSchemes() {
        SchemeRepository.get(this).observeSchemes().observe(this, list -> {
            schemeCache.clear();
            if (list != null) schemeCache.addAll(list);
            adapter.submitList(list);
            binding.emptyView.setVisibility(list == null || list.isEmpty() ? View.VISIBLE : View.GONE);
            renderCurrentTask();
        });
    }

    private void observeCurrentTask() {
        TaskCenter.get(this).currentIdLive().observe(this, id -> {
            currentId = id == null ? 0L : id;
            adapter.setCurrentId(currentId);
            renderCurrentTask();
        });
    }

    private void observeRunnerState() {
        SchemeExecutor.get().state().observe(this, this::renderRunnerState);
    }

    private void renderPermBar(PermissionState s) {
        binding.permBar.removeAllViews();
        boolean any = false;
        if (s == null) return;
        if (!s.accessibility || !s.serviceReady) {
            boolean starting = s.accessibility && !s.serviceReady;
            addPermRow(starting ? R.string.perm_a11y_starting : R.string.perm_accessibility_name,
                    v -> PermissionCenter.get(this).gotoAccessibilitySettings(this));
            any = true;
        }
        if (!s.overlay) {
            addPermRow(R.string.perm_overlay_name,
                    v -> PermissionCenter.get(this).gotoOverlaySettings(this));
            any = true;
        }
        if (!s.notification) {
            addPermRow(R.string.perm_notification_name,
                    v -> PermissionCenter.get(this).requestNotificationPermission(this, 100));
            any = true;
        }
        binding.permBar.setVisibility(any ? View.VISIBLE : View.GONE);
    }

    private void addPermRow(int textRes, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(8), dp(16), dp(8));

        TextView label = new TextView(this);
        label.setText(textRes);
        label.setTextColor(0xFF7A5200);
        label.setTextSize(14);

        TextView go = new TextView(this);
        go.setText(R.string.perm_go_enable);
        go.setTextColor(0xFF4F7CFF);
        go.setPadding(dp(12), 0, 0, 0);
        go.setOnClickListener(onClick);

        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(go, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        binding.permBar.addView(row);
    }

    private void renderCurrentTask() {
        Scheme s = findScheme(currentId);
        currentScheme = s;
        if (s == null) {
            binding.nameInput.setText("");
            binding.nameInput.setHint(R.string.scheme_edit_placeholder);
            binding.countText.setText("1");
            binding.infiniteCheck.setChecked(false);
            binding.btnMinus.setEnabled(true);
            binding.btnPlus.setEnabled(true);
            return;
        }
        binding.nameInput.setHint(R.string.scheme_name_hint);
        if (!binding.nameInput.hasFocus()) {
            binding.nameInput.setText(s.name);
        }
        binding.countText.setText(String.valueOf(s.repeatCount));
        boolean inf = s.repeatMode == RepeatMode.INFINITE;
        binding.infiniteCheck.setChecked(inf);
        binding.btnMinus.setEnabled(!inf);
        binding.btnPlus.setEnabled(!inf);
    }

    private void renderRunnerState(RunnerState s) {
        boolean running = s != null && s.running;
        binding.btnPick.setEnabled(!running);
        binding.btnRecord.setEnabled(!running);
    }

    private Scheme findScheme(long id) {
        for (Scheme s : schemeCache) {
            if (s.id == id) return s;
        }
        return null;
    }

    // ---------- 操作 ----------

    private void doNew() {
        String name = generateNewName();
        Executors.io().execute(() -> {
            long id = SchemeRepository.get(this).createScheme(name);
            Executors.main().post(() -> {
                TaskCenter.get(this).load(id);
                binding.nameInput.setText(name);
                binding.countText.setText("1");
                binding.infiniteCheck.setChecked(false);
            });
        });
    }

    private String generateNewName() {
        int n = schemeCache.size() + 1;
        return getString(R.string.scheme_unnamed, n);
    }

    private void doSave() {
        if (currentScheme == null) {
            toast(R.string.toast_please_load_scheme);
            return;
        }
        String name = binding.nameInput.getText() == null ? "" : binding.nameInput.getText().toString().trim();
        if (name.isEmpty()) {
            toast(R.string.toast_name_required);
            return;
        }
        int count = parseCount();
        RepeatMode mode = binding.infiniteCheck.isChecked() ? RepeatMode.INFINITE
                : (count <= 1 ? RepeatMode.ONCE : RepeatMode.COUNT);
        long id = currentScheme.id;
        Executors.io().execute(() -> {
            SchemeRepository repo = SchemeRepository.get(this);
            SchemeRepository.ScreenMatch m = repo.checkScreenMatch(id);
            if (m == SchemeRepository.ScreenMatch.MISMATCH_ORIENTATION
                    || m == SchemeRepository.ScreenMatch.MISMATCH_SIZE) {
                Executors.main().post(() -> toast(R.string.toast_screen_mismatch));
                return;
            }
            repo.renameScheme(id, name);
            repo.updateSchemeConfig(id, mode, count, 0f);
            Executors.main().post(() -> toast(R.string.toast_saved));
        });
    }

    private int parseCount() {
        try {
            return Integer.parseInt(binding.countText.getText().toString());
        } catch (Exception e) {
            return 1;
        }
    }

    private void changeLoop(int delta) {
        int cur = parseCount();
        int next = cur + delta;
        if (next < 1) next = 1;
        if (next > 9999) next = 9999;
        binding.countText.setText(String.valueOf(next));
    }

    private void doPick() {
        if (currentScheme == null) {
            toast(R.string.toast_please_load_scheme);
            return;
        }
        if (!PermissionCenter.canDrawOverlays(this)) {
            snackbar(R.string.toast_please_grant_overlay);
            return;
        }
        SchemeRepository.ScreenMatch m = SchemeRepository.get(this).checkScreenMatch(currentScheme.id);
        if (m == SchemeRepository.ScreenMatch.MISMATCH_ORIENTATION
                || m == SchemeRepository.ScreenMatch.MISMATCH_SIZE) {
            toast(R.string.toast_screen_mismatch);
            return;
        }
        moveTaskToBack(true);
        PointPicker.start(this, currentScheme.events, new PointPicker.PickerCallback() {
            @Override
            public void onPointCountChanged(int count) {
            }

            @Override
            public void onFinished(List<GestureEvent> events) {
                long id = TaskCenter.get(MainActivity.this).currentId();
                if (id == 0) return;
                Executors.io().execute(() -> SchemeRepository.get(MainActivity.this).saveEvents(id, events));
            }

            @Override
            public void onCancelled() {
                toast(R.string.toast_rotated_pick_cancelled);
            }
        });
    }

    private void doRecord() {
        long id = currentId;
        if (id == 0) {
            toast(R.string.toast_please_load_scheme);
            return;
        }
        if (!PermissionCenter.canDrawOverlays(this)) {
            snackbar(R.string.toast_please_grant_overlay);
            return;
        }
        TouchRecorder.get().start(this, new TouchRecorder.RecordCallback() {
            @Override
            public void onGestureCountChanged(int count) {
            }

            @Override
            public void onFinished(List<GestureEvent> events) {
                if (events == null || events.isEmpty()) {
                    toast(R.string.toast_rotated_rec_cancelled);
                    return;
                }
                long cid = TaskCenter.get(MainActivity.this).currentId();
                if (cid == 0) return;
                Executors.io().execute(() -> {
                    SchemeRepository repo = SchemeRepository.get(MainActivity.this);
                    SchemeRepository.ScreenMatch m = repo.checkScreenMatch(cid);
                    if (m == SchemeRepository.ScreenMatch.MISMATCH_ORIENTATION
                            || m == SchemeRepository.ScreenMatch.MISMATCH_SIZE) {
                        Executors.main().post(() -> toast(R.string.toast_screen_mismatch));
                        return;
                    }
                    repo.appendEvents(cid, events);
                });
            }
        });
    }

    private void confirmDelete(Scheme s) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.scheme_delete)
                .setMessage(getString(R.string.scheme_delete_confirm, s.name))
                .setPositiveButton(R.string.scheme_delete, (d, w) ->
                        Executors.io().execute(() -> SchemeRepository.get(this).deleteScheme(s.id)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---------- 生命周期 ----------

    @Override
    protected void onResume() {
        super.onResume();
        PermissionCenter.get(this).refresh();
        FloatWindowService.hide(this);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!App.isForeground() && TaskCenter.get(this).floatBallEnabled()) {
            FloatWindowService.show(this);
        }
    }

    private void toast(int resId) {
        Toast.makeText(this, resId, Toast.LENGTH_SHORT).show();
    }

    private void snackbar(int resId) {
        com.google.android.material.snackbar.Snackbar.make(binding.getRoot(), resId,
                com.google.android.material.snackbar.Snackbar.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
