package com.example.easytap.ui;

import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.example.easytap.R;
import com.example.easytap.core.EdgeToEdge;
import com.example.easytap.permission.PermissionCenter;

/** 无障碍设置回跳的极小值页：关于 / 帮助，不承载任何开关与配置项。 */
public final class SettingsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(24);
        root.setPadding(pad, dp(16), pad, pad);

        TextView title = new TextView(this);
        title.setText(R.string.settings_title);
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(ContextCompat.getColor(this, R.color.color_primary));

        root.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        root.addView(section(R.string.settings_section_about));
        root.addView(item(R.string.settings_about_app));
        root.addView(section(R.string.settings_section_help));
        root.addView(item(R.string.settings_help_a11y));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
        EdgeToEdge.apply(this, scroll);
    }

    private TextView section(int resId) {
        TextView tv = new TextView(this);
        tv.setText(resId);
        tv.setTextSize(13);
        tv.setTextColor(ContextCompat.getColor(this, R.color.color_primary));
        tv.setPadding(0, dp(24), 0, dp(4));
        return tv;
    }

    private TextView item(int resId) {
        TextView tv = new TextView(this);
        tv.setText(resId);
        tv.setTextSize(15);
        tv.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        tv.setLineSpacing(0f, 1.4f);
        return tv;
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
