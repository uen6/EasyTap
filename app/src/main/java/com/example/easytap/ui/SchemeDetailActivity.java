package com.example.easytap.ui;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.easytap.R;
import com.example.easytap.core.App;
import com.example.easytap.core.EdgeToEdge;
import com.example.easytap.core.Executors;
import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.data.model.GestureType;
import com.example.easytap.data.model.RunnerState;
import com.example.easytap.data.model.Scheme;
import com.example.easytap.data.repo.SchemeRepository;
import com.example.easytap.data.repo.TaskCenter;
import com.example.easytap.databinding.ActivitySchemeDetailBinding;
import com.example.easytap.engine.SchemeExecutor;
import com.example.easytap.permission.PermissionCenter;
import com.example.easytap.record.PointPicker;
import com.example.easytap.service.FloatWindowService;
import com.example.easytap.ui.adapter.EventAdapter;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 方案详情页：标题编辑、事件列表（右滑删除 + 长按换位）、等待事件、循环次数、全屏取点。 */
public final class SchemeDetailActivity extends AppCompatActivity {
    private static final String TAG = "SchemeDetailActivity";
    public static final String EXTRA_SCHEME_ID = "extra_scheme_id";

    private ActivitySchemeDetailBinding binding;
    private EventAdapter adapter;
    private long schemeId = 0L;
    private Scheme current;
    private boolean readonly = false;
    private boolean reorderPending = false;
    private boolean editing = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        schemeId = getIntent().getLongExtra(EXTRA_SCHEME_ID, 0L);
        if (schemeId == 0L) {
            toast(R.string.scheme_not_found);
            finish();
            return;
        }
        binding = ActivitySchemeDetailBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        EdgeToEdge.apply(this, binding.getRoot());

        TaskCenter.get(this).load(schemeId);
        setupList();
        setupListeners();
        observeSchemes();
        observeRunnerState();
    }

    private void setupList() {
        adapter = new EventAdapter(event -> {
            toast(readonly ? R.string.scheme_running_readonly : R.string.event_tip_actions);
        });
        binding.eventList.setLayoutManager(new LinearLayoutManager(this));
        binding.eventList.setAdapter(adapter);

        ItemTouchHelper.SimpleCallback callback = new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN, ItemTouchHelper.LEFT) {
            @Override
            public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh,
                                  @NonNull RecyclerView.ViewHolder target) {
                int from = vh.getAdapterPosition();
                int to = target.getAdapterPosition();
                Collections.swap(adapter.getItems(), from, to);
                adapter.notifyItemMoved(from, to);
                reorderPending = true;
                return true;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder vh, int direction) {
                int pos = vh.getAdapterPosition();
                GestureEvent removed = adapter.getItems().remove(pos);
                adapter.notifyItemRemoved(pos);
                saveEvents();
                showUndo(pos, removed);
            }

            @Override
            public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                if (reorderPending) {
                    reorderPending = false;
                    saveEvents();
                }
            }

            @Override
            public boolean isItemViewSwipeEnabled() {
                return !readonly;
            }

            @Override
            public boolean isLongPressDragEnabled() {
                return !readonly;
            }
        };
        new ItemTouchHelper(callback).attachToRecyclerView(binding.eventList);
    }

    private void setupListeners() {
        binding.btnBack.setOnClickListener(v -> finish());
        binding.btnMore.setOnClickListener(v -> openMenu());
        binding.titleText.setOnClickListener(v -> {
            if (readonly) {
                toast(R.string.scheme_running_readonly);
                return;
            }
            enterEditMode();
        });
        binding.titleEdit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(15)});
        binding.titleEdit.setOnEditorActionListener((v, actionId, event) -> {
            boolean done = actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER);
            if (done) {
                commitTitle();
                return true;
            }
            return false;
        });
        binding.titleEdit.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus && editing) {
                commitTitle();
            }
        });
        binding.titleEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                binding.nameCounter.setText(getString(R.string.scheme_name_counter, s.length()));
            }
        });

        binding.btnPick.setOnClickListener(v -> startPick());
        binding.btnAddWait.setOnClickListener(v -> addWaitEvent());
        binding.loopStepper.setOnValueChanged(this::onLoopChanged);
    }

    private void observeSchemes() {
        SchemeRepository.get(this).observeSchemes().observe(this, list -> {
            Scheme s = find(list, schemeId);
            if (s == null) {
                toast(R.string.scheme_not_found);
                finish();
                return;
            }
            current = s;
            render(s);
        });
    }

    private void observeRunnerState() {
        SchemeExecutor.get().state().observe(this, s -> {
            boolean running = s != null && s.running && s.runningSchemeId == schemeId;
            renderRunning(running);
        });
    }

    private void render(Scheme s) {
        if (!binding.titleEdit.hasFocus()) {
            binding.titleText.setText(s.name);
        }
        adapter.submitList(new ArrayList<>(s.events));
        binding.eventSectionTitle.setText(getString(R.string.event_section_title, s.events.size()));
        binding.eventEmpty.setVisibility(s.events.isEmpty() ? View.VISIBLE : View.GONE);
        binding.loopStepper.setValue(s.repeatCount);
    }

    private void renderRunning(boolean running) {
        readonly = running;
        binding.readonlyBanner.setVisibility(running ? View.VISIBLE : View.GONE);
        binding.btnPick.setEnabled(!running);
        binding.btnAddWait.setEnabled(!running);
        binding.loopStepper.setEnabled(!running);
        if (running) {
            exitEditMode();
        }
    }

    // ---------- 标题编辑 ----------

    private void enterEditMode() {
        editing = true;
        // 用 INVISIBLE 保留原文本占位，避免顶部高度随编辑态变化而抖动
        binding.titleText.setVisibility(View.INVISIBLE);
        binding.titleEdit.setVisibility(View.VISIBLE);
        binding.nameCounter.setVisibility(View.VISIBLE);
        binding.titleEdit.setText(binding.titleText.getText());
        binding.titleEdit.setSelection(binding.titleEdit.getText().length());
        binding.titleEdit.requestFocus();
        showKeyboard();
    }

    private void commitTitle() {
        if (!editing) return;
        String name = binding.titleEdit.getText() == null ? "" : binding.titleEdit.getText().toString().trim();
        if (name.isEmpty()) {
            toast(R.string.scheme_name_empty);
            exitEditMode();
            return;
        }
        if (current != null && !name.equals(current.name)) {
            Executors.io().execute(() -> SchemeRepository.get(this).renameScheme(schemeId, name));
        }
        exitEditMode();
    }

    private void exitEditMode() {
        editing = false;
        hideKeyboard();
        binding.titleEdit.clearFocus();
        binding.titleText.setVisibility(View.VISIBLE);
        binding.titleEdit.setVisibility(View.GONE);
        binding.nameCounter.setVisibility(View.GONE);
    }

    private void showKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm == null) return;
        binding.titleEdit.post(() -> imm.showSoftInput(binding.titleEdit, InputMethodManager.SHOW_IMPLICIT));
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm == null) return;
        imm.hideSoftInputFromWindow(binding.getRoot().getWindowToken(), 0);
    }

    /** 编辑标题时点击输入框以外的空白区域：自动保存并收起键盘。 */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && editing
                && !isTouchInside(binding.titleEdit, ev)) {
            commitTitle();
        }
        return super.dispatchTouchEvent(ev);
    }

    private boolean isTouchInside(View view, MotionEvent ev) {
        int[] loc = new int[2];
        view.getLocationOnScreen(loc);
        float x = ev.getRawX();
        float y = ev.getRawY();
        return x >= loc[0] && x <= loc[0] + view.getWidth()
                && y >= loc[1] && y <= loc[1] + view.getHeight();
    }

    // ---------- 事件操作 ----------

    private void addWaitEvent() {
        if (adapter.getItems().size() >= 50) {
            toast(R.string.event_limit_reached);
            return;
        }
        showWaitDialog();
    }

    private void showWaitDialog() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setFilters(new InputFilter[]{new DecimalFilter()});
        input.setText("0.5");
        input.setSelectAllOnFocus(true);
        input.setHint(R.string.event_wait_dialog_hint);

        android.widget.TextView range = new android.widget.TextView(this);
        range.setText(R.string.event_wait_range_hint);
        range.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.text_secondary));
        range.setTextSize(12);
        range.setPadding(0, dp(4), 0, 0);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        container.setPadding(pad, dp(8), pad, 0);
        container.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        container.addView(range, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setTitle(R.string.event_wait_dialog_title);
        builder.setView(container);
        builder.setNegativeButton(R.string.common_cancel, null);
        builder.setPositiveButton(R.string.common_ok, null);
        final AlertDialog dialog = builder.create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (commitWait(input)) dialog.dismiss();
        });
        input.requestFocus();
    }

    private boolean commitWait(EditText input) {
        String raw = input.getText() == null ? "" : input.getText().toString().trim();
        float sec;
        try {
            sec = Float.parseFloat(raw);
        } catch (NumberFormatException e) {
            toast(R.string.event_wait_invalid);
            return false;
        }
        if (sec < 0.1f) {
            toast(R.string.event_wait_min);
            return false;
        }
        if (sec > 99.9f) {
            toast(R.string.event_wait_max);
            return false;
        }
        GestureEvent ev = new GestureEvent(0L, schemeId, adapter.getItems().size(),
                GestureType.WAIT, Collections.emptyList(), Math.round(sec * 1000), 0f);
        adapter.getItems().add(ev);
        adapter.notifyItemInserted(adapter.getItems().size() - 1);
        saveEvents();
        return true;
    }

    private void showUndo(int pos, GestureEvent removed) {
        Snackbar.make(binding.getRoot(), R.string.common_deleted, Snackbar.LENGTH_LONG)
                .setAction(R.string.common_undo, v -> {
                    List<GestureEvent> items = adapter.getItems();
                    int index = Math.min(pos, items.size());
                    items.add(index, removed);
                    adapter.notifyItemInserted(index);
                    saveEvents();
                })
                .show();
    }

    private void saveEvents() {
        List<GestureEvent> evs = new ArrayList<>(adapter.getItems());
        Executors.io().execute(() -> SchemeRepository.get(this).saveEvents(schemeId, evs));
    }

    private void onLoopChanged(int count) {
        Executors.io().execute(() -> SchemeRepository.get(this).updateSchemeCount(schemeId, count));
    }

    // ---------- 全屏取点 ----------

    private void startPick() {
        if (!PermissionCenter.canDrawOverlays(this)) {
            Snackbar.make(binding.getRoot(), R.string.perm_overlay_missing, Snackbar.LENGTH_LONG)
                    .setAction(R.string.perm_action_grant,
                            v -> PermissionCenter.get(this).gotoOverlaySettings(this))
                    .show();
            return;
        }
        if (SchemeExecutor.get().isRunning()) {
            toast(R.string.float_running_block_pick);
            return;
        }
        SchemeRepository.ScreenMatch m = SchemeRepository.get(this).checkScreenMatch(schemeId);
        if (m == SchemeRepository.ScreenMatch.MISMATCH_ORIENTATION
                || m == SchemeRepository.ScreenMatch.MISMATCH_SIZE) {
            toast(R.string.pick_screen_mismatch);
            return;
        }
        FloatWindowService.hide(this);
        List<GestureEvent> existing = current == null ? Collections.emptyList() : current.events;
        boolean started = PointPicker.start(this, schemeId, existing, new PointPicker.PickerCallback() {
            @Override
            public void onPointCountChanged(int count) {
            }

            @Override
            public void onFinished(List<GestureEvent> events) {
                onPickFinished(events);
            }

            @Override
            public void onCancelled() {
                restoreFloat();
            }
        });
        if (!started) {
            Snackbar.make(binding.getRoot(), R.string.perm_overlay_missing, Snackbar.LENGTH_LONG)
                    .setAction(R.string.perm_action_grant,
                            v -> PermissionCenter.get(this).gotoOverlaySettings(this))
                    .show();
            return;
        }
        moveTaskToBack(true);
    }

    private void onPickFinished(List<GestureEvent> events) {
        // 同步拉起详情页：此刻取点遮罩仍可见，可规避 Android 12+ 后台启动 Activity 的限制
        returnToDetail();
        Executors.io().execute(() -> {
            try {
                SchemeRepository.get(this).saveEvents(schemeId, events);
                Executors.main().post(() -> toast(R.string.pick_saved));
            } catch (Exception e) {
                Executors.main().post(() -> toast(R.string.pick_screen_mismatch));
            }
        });
    }

    private void returnToDetail() {
        Intent it = new Intent(this, SchemeDetailActivity.class);
        it.putExtra(EXTRA_SCHEME_ID, schemeId);
        it.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(it);
    }

    private void restoreFloat() {
        if (TaskCenter.get(this).floatBallEnabled()) {
            FloatWindowService.show(this);
        }
    }

    // ---------- 菜单 ----------

    private void openMenu() {
        new MaterialAlertDialogBuilder(this)
                .setItems(new CharSequence[]{getString(R.string.scheme_action_delete)},
                        (d, which) -> confirmDelete())
                .show();
    }

    private void confirmDelete() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.scheme_delete_title)
                .setMessage(getString(R.string.scheme_delete_message,
                        current == null ? "" : current.name))
                .setPositiveButton(R.string.common_delete, (d, w) -> {
                    Executors.io().execute(() -> SchemeRepository.get(this).deleteScheme(schemeId));
                    finish();
                })
                .setNegativeButton(R.string.common_cancel, null)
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
        if (PointPicker.isPicking()) return;
        if (!App.isForeground() && TaskCenter.get(this).floatBallEnabled()
                && PermissionCenter.canDrawOverlays(this)) {
            FloatWindowService.show(this);
        }
    }

    // ---------- 工具 ----------

    private Scheme find(List<Scheme> list, long id) {
        if (list == null) return null;
        for (Scheme s : list) {
            if (s.id == id) return s;
        }
        return null;
    }

    private void toast(int resId) {
        Toast.makeText(this, resId, Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    /** 等待时长输入过滤：数字 + 一个小数点 + 最多 1 位小数。 */
    private static final class DecimalFilter implements InputFilter {
        @Override
        public CharSequence filter(CharSequence source, int start, int end,
                                   android.text.Spanned dest, int dstart, int dend) {
            StringBuilder sb = new StringBuilder(dest);
            sb.replace(dstart, dend, source.subSequence(start, end).toString());
            String s = sb.toString();
            if (s.isEmpty()) return null;
            if (s.length() == 1 && s.charAt(0) == '.') return null;
            if (!s.matches("\\d*(\\.\\d?)?")) return "";
            return null;
        }
    }

    private abstract static class SimpleTextWatcher implements TextWatcher {
        @Override
        public void beforeTextChanged(CharSequence s, int a, int b, int c) {
        }

        @Override
        public void afterTextChanged(android.text.Editable e) {
        }
    }
}
