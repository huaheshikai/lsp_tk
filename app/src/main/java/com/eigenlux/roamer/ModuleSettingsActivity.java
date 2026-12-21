package com.eigenlux.roamer;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.golda.patchertiktok.TiktokPatchBridge;

/**
 * Module's own Chinese UI, accessible exclusively from LSPosed Manager's module settings button
 * (no desktop launcher icon). Provides status overview and a shortcut into TikTok's embedded menu.
 */
public final class ModuleSettingsActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        int bgColor = dark ? Color.parseColor("#111318") : Color.parseColor("#F4F6FA");
        int cardColor = dark ? Color.parseColor("#1C1F26") : Color.WHITE;
        int textPrimary = dark ? Color.parseColor("#F1F3F6") : Color.parseColor("#14171F");
        int textSecondary = dark ? Color.parseColor("#9AA3B2") : Color.parseColor("#5C6475");
        int accent = Color.parseColor("#FE2C55");
        int badgeBg = dark ? Color.parseColor("#1F3329") : Color.parseColor("#E6F6EC");
        int badgeFg = dark ? Color.parseColor("#5AD890") : Color.parseColor("#177A44");
        int warnBg = dark ? Color.parseColor("#382818") : Color.parseColor("#FFF4E5");
        int warnFg = dark ? Color.parseColor("#FFB74D") : Color.parseColor("#B25E00");

        if (getWindow() != null) {
            getWindow().setStatusBarColor(bgColor);
            getWindow().setNavigationBarColor(bgColor);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(bgColor);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, dp(28), pad, dp(32));
        scroll.addView(root);

        // Header
        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextColor(textPrimary);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("v" + BuildConfig.VERSION_NAME + " · libxposed API 102 · " + Build.MANUFACTURER + " " + Build.MODEL + " (Android " + Build.VERSION.RELEASE + ")");
        subtitle.setTextColor(textSecondary);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        subtitle.setPadding(0, dp(4), 0, dp(20));
        root.addView(subtitle);

        // Status Card
        boolean installed = TiktokPatchBridge.isTikTokInstalled(this);
        LinearLayout statusCard = card(cardColor);
        root.addView(statusCard, lpMargin(dp(14)));

        TextView statusBadge = new TextView(this);
        statusBadge.setText(installed ? "已检测到 TikTok · 就绪" : "未检测到已安装的 TikTok");
        statusBadge.setTextColor(installed ? badgeFg : warnFg);
        statusBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        statusBadge.setTypeface(Typeface.DEFAULT_BOLD);
        statusBadge.setBackground(pill(installed ? badgeBg : warnBg, dp(10)));
        statusBadge.setPadding(dp(12), dp(6), dp(12), dp(6));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        statusCard.addView(statusBadge, badgeLp);

        TextView statusDesc = new TextView(this);
        statusDesc.setText("本模块无桌面图标，仅通过 LSPosed 模块设置进入此页。\n请在 LSPosed 中启用本模块并勾选 TikTok 作用域后重启 TikTok。");
        statusDesc.setTextColor(textSecondary);
        statusDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        statusDesc.setLineSpacing(dp(4), 1f);
        statusDesc.setPadding(0, dp(12), 0, 0);
        statusCard.addView(statusDesc);

        // Action Card: Open TikTok Embedded Menu
        LinearLayout actionCard = card(cardColor);
        root.addView(actionCard, lpMargin(dp(14)));

        TextView actionTitle = new TextView(this);
        actionTitle.setText("TikTok 增强设置");
        actionTitle.setTextColor(textPrimary);
        actionTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        actionTitle.setTypeface(Typeface.DEFAULT_BOLD);
        actionCard.addView(actionTitle);

        TextView actionDesc = new TextView(this);
        actionDesc.setText("点击下方按钮直接进入 TikTok 内嵌的全中文增强菜单，配置地区/SIM 伪装、去广告、无水印下载、评论翻译、自动滚动、幽灵模式、直播录制与隐私保护。");
        actionDesc.setTextColor(textSecondary);
        actionDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        actionDesc.setLineSpacing(dp(4), 1f);
        actionDesc.setPadding(0, dp(8), 0, dp(16));
        actionCard.addView(actionDesc);

        TextView openBtn = new TextView(this);
        openBtn.setText("打开 TikTok 增强设置");
        openBtn.setTextColor(Color.WHITE);
        openBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        openBtn.setTypeface(Typeface.DEFAULT_BOLD);
        openBtn.setGravity(Gravity.CENTER);
        openBtn.setBackground(pill(accent, dp(12)));
        openBtn.setPadding(dp(16), dp(14), dp(16), dp(14));
        openBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!TiktokPatchBridge.openSettings(ModuleSettingsActivity.this)) {
                    Toast.makeText(ModuleSettingsActivity.this, R.string.tiktok_not_installed, Toast.LENGTH_SHORT).show();
                }
            }
        });
        actionCard.addView(openBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Feature Summary Card
        LinearLayout featureCard = card(cardColor);
        root.addView(featureCard, lpMargin(0));

        TextView featTitle = new TextView(this);
        featTitle.setText("已集成能力");
        featTitle.setTextColor(textPrimary);
        featTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        featTitle.setTypeface(Typeface.DEFAULT_BOLD);
        featureCard.addView(featTitle);

        TextView featList = new TextView(this);
        featList.setText(
                "• 地区伪装：SIM / MCC-MNC / 运营商 / 在网信息 / Configuration / 时区 / TikTok 请求参数与推荐流地区分离\n" +
                "• 隐私隐匿：屏蔽定位与基站信息、隐藏 VPN、隐藏 Root 检测、伪造 Android ID\n" +
                "• 媒体增强：去广告、无水印原画下载、直播录制、评论翻译、自动滚动、幽灵模式、保留撤回消息"
        );
        featList.setTextColor(textSecondary);
        featList.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        featList.setLineSpacing(dp(5), 1f);
        featList.setPadding(0, dp(10), 0, 0);
        featureCard.addView(featList);

        setContentView(scroll);
    }

    private LinearLayout card(int bgColor) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackground(pill(bgColor, dp(18)));
        int p = dp(18);
        layout.setPadding(p, p, p, p);
        return layout;
    }

    private GradientDrawable pill(int color, int radiusPx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(radiusPx);
        return gd;
    }

    private LinearLayout.LayoutParams lpMargin(int bottomPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = bottomPx;
        return lp;
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }
}
