package com.phoneaioverlay.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Builds crisp S19 dark-gold HUD widgets programmatically:
 * - Stage pill (Stage 2/3/4/5) + Route + Headline + Economy tip
 * - Horizontal row of official Riot item icons
 * - Horizontal row of real S19 champion portrait tiles (cost-colored borders + Lock badge)
 * - Horizontal row of Target Final Comp portraits
 */
public final class HudRenderer {
    public static final int BG_CARD = 0xEC0D1020;
    public static final int BG_INNER = 0xFF171C33;
    public static final int COL_GOLD = 0xFFF5C451;
    public static final int COL_TEXT = 0xFFF4F7FF;
    public static final int COL_MUTED = 0xFFA6B2D8;
    public static final int COL_LOCK_BG = 0xFF6B152C;
    public static final int COL_LOCK_FG = 0xFFFF5E7E;

    private HudRenderer() {}

    public static int dp(Context ctx, float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable roundRect(int fillColor, int strokeColor, int strokePx, float radiusPx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(radiusPx);
        if (strokePx > 0) {
            gd.setStroke(strokePx, strokeColor);
        }
        return gd;
    }

    public static int costColor(int cost) {
        switch (cost) {
            case 1: return 0xFF8D99AE;
            case 2: return 0xFF2EC4B6;
            case 3: return 0xFF4EA8DE;
            case 4: return 0xFFC77DFF;
            case 5: return 0xFFF5C451;
            default: return 0xFF5AA9FF;
        }
    }

    public static int stageColor(int tier) {
        switch (tier) {
            case 2: return 0xFF2EC4B6;
            case 3: return 0xFF4EA8DE;
            case 4: return 0xFFC77DFF;
            case 5: return 0xFFF5C451;
            default: return 0xFF5AA9FF;
        }
    }

    public static void populateAdviceBody(
            Context ctx,
            LinearLayout compactBox,
            LinearLayout detailBox,
            JSONObject responseJson) {
        compactBox.removeAllViews();
        detailBox.removeAllViews();
        JSONObject advice = responseJson.optJSONObject("advice");
        if (advice == null) advice = responseJson;

        String mode = advice.optString("mode", "stage");
        boolean isAugment = "augment".equalsIgnoreCase(mode) || !advice.optString("augment_pick", "").isEmpty();
        int tier = advice.optInt("stage_tier", 3);
        String stage = advice.optString("stage", tier + "-?");
        String stageLabel = advice.optString("stage_label", isAugment ? "海克斯3选1" : (tier + "阶段"));
        String userHeard = advice.optString("user_heard", "");
        String augPick = advice.optString("augment_pick", "");
        JSONArray augRank = advice.optJSONArray("augment_rank");
        String route = advice.optString("route", "");
        String headline = advice.optString("headline", "");
        String economyTip = advice.optString("economy_tip", "");
        String warning = advice.optString("warning", "");
        int latencyMs = responseJson.optInt("latency_ms", 0);
        int turn = responseJson.optInt("turn", 0);

        // ===== COMPACT TIPS SECTION (ALWAYS VISIBLE EVEN WHEN COLLAPSED!) =====
        // 1. Stage / Augment pill + Route + Latency row
        LinearLayout metaRow = new LinearLayout(ctx);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);

        int sCol = isAugment ? 0xFFF5C451 : stageColor(tier);
        TextView stagePill = new TextView(ctx);
        stagePill.setText(isAugment ? (" ✦ " + stage + " 海克斯3选1 ") : (" " + stage + " · " + stageLabel + " "));
        stagePill.setTextColor(0xFF0B0E1A);
        stagePill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.2f);
        stagePill.setTypeface(null, Typeface.BOLD);
        stagePill.setPadding(dp(ctx, 6), dp(ctx, 2), dp(ctx, 6), dp(ctx, 2));
        stagePill.setBackground(roundRect(sCol, 0, 0, dp(ctx, 6)));
        metaRow.addView(stagePill);

        if (!route.isEmpty()) {
            TextView routeTv = new TextView(ctx);
            routeTv.setText(route);
            routeTv.setTextColor(COL_GOLD);
            routeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
            routeTv.setTypeface(null, Typeface.BOLD);
            routeTv.setSingleLine(true);
            routeTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = dp(ctx, 7);
            metaRow.addView(routeTv, lp);
        }

        if (latencyMs > 0) {
            TextView latTv = new TextView(ctx);
            latTv.setText(String.format("T%d · %.1fs", Math.max(1, turn), latencyMs / 1000.0));
            latTv.setTextColor(COL_MUTED);
            latTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(ctx, 6);
            metaRow.addView(latTv, lp);
        }
        compactBox.addView(metaRow);

        // 2. Voice confirmation + One-line Core Tips (or Augment 首选 Banner)
        if (!userHeard.isEmpty()) {
            TextView uhTv = new TextView(ctx);
            uhTv.setText("🎤 " + userHeard);
            uhTv.setTextColor(0xFF7CE0FF);
            uhTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            uhTv.setSingleLine(true);
            uhTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(ctx, 3);
            compactBox.addView(uhTv, lp);
        }
        if (isAugment && !augPick.isEmpty()) {
            TextView augTv = new TextView(ctx);
            augTv.setText("★ 必选【" + augPick + "】" + (headline.isEmpty() ? "" : (" · " + headline)));
            augTv.setTextColor(0xFFFFE58F);
            augTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
            augTv.setTypeface(null, Typeface.BOLD);
            augTv.setPadding(dp(ctx, 7), dp(ctx, 4), dp(ctx, 7), dp(ctx, 4));
            augTv.setBackground(roundRect(0x44F5C451, COL_GOLD, dp(ctx, 1), dp(ctx, 6)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(ctx, 4);
            compactBox.addView(augTv, lp);
        } else if (!headline.isEmpty()) {
            TextView hlTv = new TextView(ctx);
            hlTv.setText("▸ " + headline);
            hlTv.setTextColor(COL_TEXT);
            hlTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
            hlTv.setTypeface(null, Typeface.BOLD);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(ctx, 4);
            compactBox.addView(hlTv, lp);
        }

        // ===== EXPANDABLE DETAIL SECTION (TOGGLED BY 展开 / 折叠) =====
        if (isAugment && augRank != null && augRank.length() > 0) {
            LinearLayout rankBox = new LinearLayout(ctx);
            rankBox.setOrientation(LinearLayout.VERTICAL);
            rankBox.setPadding(dp(ctx, 7), dp(ctx, 5), dp(ctx, 7), dp(ctx, 5));
            rankBox.setBackground(roundRect(0xFF1A1E38, COL_GOLD, dp(ctx, 1), dp(ctx, 7)));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(ctx, 5);
            for (int i = 0; i < augRank.length(); i++) {
                String line = augRank.optString(i, "").trim();
                if (line.isEmpty()) continue;
                TextView rt = new TextView(ctx);
                rt.setText(line);
                rt.setTextColor(i == 0 ? 0xFFFFE58F : COL_TEXT);
                rt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
                if (i == 0) rt.setTypeface(null, Typeface.BOLD);
                rankBox.addView(rt);
            }
            detailBox.addView(rankBox, rlp);
        }

        if (!economyTip.isEmpty()) {
            TextView tipTv = new TextView(ctx);
            tipTv.setText("💰 " + economyTip);
            tipTv.setTextColor(0xFF9BD5FF);
            tipTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.2f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(ctx, 4);
            detailBox.addView(tipTv, lp);
        }

        // 3. Slam Items + Current Stage Recommend Units (Visual Portrait Strip!)
        JSONArray items = advice.optJSONArray("slam_items");
        JSONArray recUnits = advice.optJSONArray("recommend_units");
        if ((items != null && items.length() > 0) || (recUnits != null && recUnits.length() > 0)) {
            LinearLayout stripBox = new LinearLayout(ctx);
            stripBox.setOrientation(LinearLayout.VERTICAL);
            stripBox.setPadding(dp(ctx, 7), dp(ctx, 6), dp(ctx, 7), dp(ctx, 6));
            stripBox.setBackground(roundRect(BG_INNER, 0xFF303A66, dp(ctx, 1), dp(ctx, 8)));
            LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            boxLp.topMargin = dp(ctx, 5);

            TextView lbl = new TextView(ctx);
            lbl.setText("当前阶段推荐：合装 + 优先拿牌");
            lbl.setTextColor(sCol);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            lbl.setTypeface(null, Typeface.BOLD);
            stripBox.addView(lbl);

            HorizontalScrollView hsv = new HorizontalScrollView(ctx);
            hsv.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(ctx, 4), 0, 0);

            if (items != null) {
                for (int i = 0; i < items.length(); i++) {
                    JSONObject it = items.optJSONObject(i);
                    if (it == null) continue;
                    row.addView(buildItemTile(ctx, it));
                }
            }
            if (items != null && items.length() > 0 && recUnits != null && recUnits.length() > 0) {
                View sep = new View(ctx);
                sep.setBackgroundColor(0xFF3D4B7A);
                LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(dp(ctx, 1), dp(ctx, 42));
                sepLp.leftMargin = dp(ctx, 5);
                sepLp.rightMargin = dp(ctx, 7);
                row.addView(sep, sepLp);
            }
            if (recUnits != null) {
                for (int i = 0; i < recUnits.length(); i++) {
                    JSONObject u = recUnits.optJSONObject(i);
                    if (u == null) continue;
                    row.addView(buildChampTile(ctx, u, 44, true));
                }
            }

            hsv.addView(row);
            stripBox.addView(hsv);
            detailBox.addView(stripBox, boxLp);
        }

        // 4. Target Final Comp Portrait Strip
        JSONArray finalComp = advice.optJSONArray("final_comp");
        if (finalComp != null && finalComp.length() > 0) {
            LinearLayout compBox = new LinearLayout(ctx);
            compBox.setOrientation(LinearLayout.VERTICAL);
            compBox.setPadding(dp(ctx, 7), dp(ctx, 5), dp(ctx, 7), dp(ctx, 5));
            compBox.setBackground(roundRect(0xFF13182E, 0xFF42366E, dp(ctx, 1), dp(ctx, 8)));
            LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            boxLp.topMargin = dp(ctx, 5);

            TextView lbl = new TextView(ctx);
            lbl.setText("目标最终阵容（成型参考）");
            lbl.setTextColor(0xFFD6A8FF);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.8f);
            lbl.setTypeface(null, Typeface.BOLD);
            compBox.addView(lbl);

            HorizontalScrollView hsv = new HorizontalScrollView(ctx);
            hsv.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(ctx, 3), 0, 0);
            for (int i = 0; i < finalComp.length(); i++) {
                JSONObject u = finalComp.optJSONObject(i);
                if (u == null) continue;
                row.addView(buildChampTile(ctx, u, 36, false));
            }
            hsv.addView(row);
            compBox.addView(hsv);
            detailBox.addView(compBox, boxLp);
        }

        // 5. Optional Warning Pill
        if (!warning.isEmpty()) {
            TextView warnTv = new TextView(ctx);
            warnTv.setText("⚠ " + warning);
            warnTv.setTextColor(0xFFFFC2D0);
            warnTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            warnTv.setTypeface(null, Typeface.BOLD);
            warnTv.setPadding(dp(ctx, 7), dp(ctx, 4), dp(ctx, 7), dp(ctx, 4));
            warnTv.setBackground(roundRect(0x556B152C, COL_LOCK_FG, dp(ctx, 1), dp(ctx, 6)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(ctx, 5);
            detailBox.addView(warnTv, lp);
        }
    }

    private static View buildItemTile(Context ctx, JSONObject it) {
        String id = it.optString("id", "");
        String name = it.optString("name", id);
        String tag = it.optString("tag", "");

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        colLp.rightMargin = dp(ctx, 6);
        col.setLayoutParams(colLp);

        int sz = dp(ctx, 36);
        FrameLayout frame = new FrameLayout(ctx);
        frame.setBackground(roundRect(0xFF0E1326, COL_GOLD, dp(ctx, 1.5f), dp(ctx, 6)));
        frame.setPadding(dp(ctx, 2), dp(ctx, 2), dp(ctx, 2), dp(ctx, 2));

        Bitmap bmp = IconLoader.loadItem(ctx, id);
        if (bmp != null) {
            ImageView iv = new ImageView(ctx);
            iv.setImageBitmap(bmp);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            frame.addView(iv, new FrameLayout.LayoutParams(sz, sz));
        } else {
            TextView fb = new TextView(ctx);
            fb.setText(name.length() > 2 ? name.substring(0, 2) : name);
            fb.setTextColor(COL_GOLD);
            fb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            fb.setGravity(Gravity.CENTER);
            frame.addView(fb, new FrameLayout.LayoutParams(sz, sz));
        }
        col.addView(frame);

        TextView nmTv = new TextView(ctx);
        nmTv.setText(name.length() > 4 ? name.substring(0, 4) : name);
        nmTv.setTextColor(COL_GOLD);
        nmTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
        nmTv.setTypeface(null, Typeface.BOLD);
        nmTv.setSingleLine(true);
        col.addView(nmTv);

        if (!tag.isEmpty()) {
            TextView tgTv = new TextView(ctx);
            tgTv.setText(tag);
            tgTv.setTextColor(COL_MUTED);
            tgTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8f);
            tgTv.setSingleLine(true);
            col.addView(tgTv);
        }
        return col;
    }

    private static View buildChampTile(Context ctx, JSONObject u, int imgDp, boolean showRole) {
        String name = u.optString("name", "?");
        String shortName = name.startsWith("烈娜塔") ? "烈娜塔" : name;
        int cost = u.optInt("cost", 3);
        String role = u.optString("role", "");
        boolean locked = u.optBoolean("locked", false);
        int borderCol = locked ? COL_LOCK_FG : costColor(cost);

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        colLp.rightMargin = dp(ctx, 6);
        col.setLayoutParams(colLp);

        int sz = dp(ctx, imgDp);
        FrameLayout frame = new FrameLayout(ctx);
        frame.setBackground(roundRect(0xFF0E1326, borderCol, dp(ctx, 1.5f), dp(ctx, 6)));
        frame.setPadding(dp(ctx, 2), dp(ctx, 2), dp(ctx, 2), dp(ctx, 2));

        Bitmap bmp = IconLoader.loadChampion(ctx, name);
        if (bmp != null) {
            ImageView iv = new ImageView(ctx);
            iv.setImageBitmap(bmp);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            frame.addView(iv, new FrameLayout.LayoutParams(sz, sz));
        } else {
            TextView fb = new TextView(ctx);
            fb.setText(shortName.length() > 2 ? shortName.substring(0, 2) : shortName);
            fb.setTextColor(borderCol);
            fb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            fb.setTypeface(null, Typeface.BOLD);
            fb.setGravity(Gravity.CENTER);
            frame.addView(fb, new FrameLayout.LayoutParams(sz, sz));
        }

        // Top-right badge: "锁" if locked, else cost number
        TextView badge = new TextView(ctx);
        badge.setText(locked ? "锁" : (cost + "费"));
        badge.setTextColor(locked ? 0xFFFFE3EA : borderCol);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 7.5f);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setPadding(dp(ctx, 3), 0, dp(ctx, 3), 0);
        badge.setBackground(roundRect(locked ? COL_LOCK_BG : 0xCC0A0E1C, borderCol, dp(ctx, 0.8f), dp(ctx, 3)));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.TOP | Gravity.END;
        frame.addView(badge, blp);

        col.addView(frame);

        TextView nmTv = new TextView(ctx);
        nmTv.setText(shortName);
        nmTv.setTextColor(COL_TEXT);
        nmTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
        nmTv.setTypeface(null, Typeface.BOLD);
        nmTv.setSingleLine(true);
        col.addView(nmTv);

        if (showRole && !role.isEmpty()) {
            TextView rlTv = new TextView(ctx);
            rlTv.setText(role);
            rlTv.setTextColor(borderCol);
            rlTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8f);
            rlTv.setSingleLine(true);
            col.addView(rlTv);
        }
        return col;
    }
}
