package com.example.easytap.ui;

import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.example.easytap.R;
import com.example.easytap.core.EdgeToEdge;
import com.example.easytap.permission.PermissionCenter;

/** 无障碍设置回跳的极小值页：展示关于/帮助/说明，不承载任何开关与可配置项。 */
public final class SettingsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(24);
        root.setPadding(pad, dp(48), pad, pad);

        TextView title = new TextView(this);
        title.setText(R.string.settings_about_title);
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(0xFF4F7CFF);

        TextView desc = new TextView(this);
        desc.setText(R.string.settings_about_desc);
        desc.setTextSize(15);
        desc.setLineSpacing(0f, 1.3f);
        desc.setPadding(0, dp(16), 0, 0);

        root.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(desc, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        EdgeToEdge.apply(this, root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        PermissionCenter.get(this).refresh();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
