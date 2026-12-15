package com.ilmi.termon.ui.adapter;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import com.ilmi.termon.R;
import com.ilmi.termon.ui.AnimationHelper;
import com.ilmi.termon.utils.HapticFeedback;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class InteractiveCardRenderer {
    private static final Pattern BLOCK_PATTERN = Pattern.compile(
        "\\[\\[(UI_FORM|UI_QUIZ|UI_CHECKLIST)\\]\\]([\\s\\S]*?)\\[\\[/\\1\\]\\]"
    );

    public static String stripBlocks(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        if (!raw.contains("[[UI_")) return raw;
        return BLOCK_PATTERN.matcher(raw).replaceAll("").replaceAll("\\n{3,}", "\n\n").trim();
    }

    public static boolean hasBlocks(String raw) {
        return raw != null && raw.contains("[[UI_");
    }

    public static void render(Context ctx, LinearLayout container, String rawText, Consumer<String> onSubmit) {
        if (ctx == null || container == null || rawText == null || !rawText.contains("[[UI_")) return;
        Matcher m = BLOCK_PATTERN.matcher(rawText);
        while (m.find()) {
            String type = m.group(1);
            String jsonBody = m.group(2) != null ? m.group(2).trim() : "";
            try {
                JSONObject obj = new JSONObject(jsonBody);
                View card = null;
                if ("UI_FORM".equals(type)) {
                    card = buildFormCard(ctx, obj, onSubmit);
                } else if ("UI_QUIZ".equals(type)) {
                    card = buildQuizCard(ctx, obj);
                } else if ("UI_CHECKLIST".equals(type)) {
                    card = buildChecklistCard(ctx, obj);
                }
                if (card != null) {
                    container.setVisibility(View.VISIBLE);
                    container.addView(card);
                }
            } catch (Throwable ignored) {}
        }
    }

    private static LinearLayout createCardShell(Context ctx) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ContextCompat.getColor(ctx, R.color.card));
        bg.setCornerRadius(16f * d);
        bg.setStroke(Math.max(1, Math.round(1f * d)), ContextCompat.getColor(ctx, R.color.stroke));
        card.setBackground(bg);
        int pad = Math.round(16 * d);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(8 * d);
        lp.bottomMargin = Math.round(6 * d);
        card.setLayoutParams(lp);
        return card;
    }

    private static View buildFormCard(Context ctx, JSONObject obj, Consumer<String> onSubmit) {
        JSONArray questions = obj.optJSONArray("questions");
        if (questions == null || questions.length() == 0) return null;
        float d = ctx.getResources().getDisplayMetrics().density;
        int colText = ContextCompat.getColor(ctx, R.color.text);
        int colSec = ContextCompat.getColor(ctx, R.color.text_secondary);
        int colStroke = ContextCompat.getColor(ctx, R.color.stroke);
        int colBg = ContextCompat.getColor(ctx, R.color.bg);

        LinearLayout card = createCardShell(ctx);

        String title = obj.optString("title", "").trim();
        if (!title.isEmpty()) {
            TextView tvTitle = new TextView(ctx);
            tvTitle.setText(title);
            tvTitle.setTextColor(colText);
            tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            tvTitle.setTypeface(null, Typeface.BOLD);
            tvTitle.setPadding(0, 0, 0, Math.round(4 * d));
            card.addView(tvTitle);
        }

        String subtitle = obj.optString("subtitle", "").trim();
        if (!subtitle.isEmpty()) {
            TextView tvSub = new TextView(ctx);
            tvSub.setText(subtitle);
            tvSub.setTextColor(colSec);
            tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            tvSub.setPadding(0, 0, 0, Math.round(10 * d));
            card.addView(tvSub);
        }

        final int qCount = questions.length();
        final String[] qTitles = new String[qCount];
        final String[] selectedValues = new String[qCount];

        for (int qi = 0; qi < qCount; qi++) {
            JSONObject qObj = questions.optJSONObject(qi);
            if (qObj == null) continue;
            String qText = qObj.optString("q", qObj.optString("question", "")).trim();
            JSONArray opts = qObj.optJSONArray("options");
            if (qText.isEmpty() || opts == null || opts.length() == 0) continue;
            qTitles[qi] = qText;

            if (qi > 0) {
                View divider = new View(ctx);
                divider.setBackgroundColor(colStroke);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(1f * d)));
                dlp.topMargin = Math.round(10 * d);
                dlp.bottomMargin = Math.round(12 * d);
                divider.setLayoutParams(dlp);
                card.addView(divider);
            }

            TextView tvQ = new TextView(ctx);
            tvQ.setText(qText);
            tvQ.setTextColor(colText);
            tvQ.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            tvQ.setTypeface(null, Typeface.BOLD);
            tvQ.setPadding(0, 0, 0, Math.round(8 * d));
            card.addView(tvQ);

            final List<View> radioDots = new ArrayList<>();
            final int qIndex = qi;
            for (int oi = 0; oi < opts.length(); oi++) {
                final String optText = opts.optString(oi, "").trim();
                if (optText.isEmpty()) continue;
                if (selectedValues[qIndex] == null) {
                    selectedValues[qIndex] = optText;
                }
                final boolean initSelected = optText.equals(selectedValues[qIndex]);

                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Math.round(4 * d), Math.round(8 * d), Math.round(4 * d), Math.round(8 * d));

                View radio = new View(ctx);
                int rSize = Math.round(20 * d);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(rSize, rSize);
                rlp.setMarginEnd(Math.round(12 * d));
                radio.setLayoutParams(rlp);
                applyRadioStyle(radio, initSelected, colText, colStroke, colBg, d);
                radioDots.add(radio);

                TextView tvOpt = new TextView(ctx);
                tvOpt.setText(optText);
                tvOpt.setTextColor(colText);
                tvOpt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                tvOpt.setLineSpacing(0f, 1.25f);
                tvOpt.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                row.addView(radio);
                row.addView(tvOpt);
                final int myIdx = radioDots.size() - 1;
                row.setOnClickListener(v -> {
                    HapticFeedback.tap(v);
                    selectedValues[qIndex] = optText;
                    for (int k = 0; k < radioDots.size(); k++) {
                        applyRadioStyle(radioDots.get(k), k == myIdx, colText, colStroke, colBg, d);
                    }
                    AnimationHelper.popView(radio);
                });
                card.addView(row);
            }
        }

        String submitLabel = obj.optString("submit", "Kirim pilihan").trim();
        if (submitLabel.isEmpty()) submitLabel = "Kirim pilihan";
        TextView btnSubmit = new TextView(ctx);
        btnSubmit.setText(submitLabel);
        btnSubmit.setGravity(Gravity.CENTER);
        btnSubmit.setTextColor(colBg);
        btnSubmit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        btnSubmit.setTypeface(null, Typeface.BOLD);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(colText);
        btnBg.setCornerRadius(24f * d);
        btnSubmit.setBackground(btnBg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, Math.round(44 * d));
        blp.topMargin = Math.round(14 * d);
        btnSubmit.setLayoutParams(blp);
        AnimationHelper.attachPressScale(btnSubmit);

        final boolean[] sent = {false};
        btnSubmit.setOnClickListener(v -> {
            if (sent[0]) return;
            sent[0] = true;
            HapticFeedback.success(v);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < qCount; i++) {
                if (qTitles[i] != null && selectedValues[i] != null) {
                    if (sb.length() > 0) sb.append("\n");
                    sb.append(qTitles[i]).append(": ").append(selectedValues[i]);
                }
            }
            btnSubmit.setText("Pilihan terkirim");
            btnSubmit.setAlpha(0.55f);
            if (onSubmit != null && sb.length() > 0) {
                onSubmit.accept(sb.toString());
            }
        });
        card.addView(btnSubmit);
        return card;
    }

    private static void applyRadioStyle(View radio, boolean selected, int colText, int colStroke, int colBg, float d) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        if (selected) {
            gd.setColor(colBg);
            gd.setStroke(Math.round(6f * d), colText);
        } else {
            gd.setColor(0x00000000);
            gd.setStroke(Math.max(1, Math.round(1.6f * d)), colStroke);
        }
        radio.setBackground(gd);
    }

    private static View buildQuizCard(Context ctx, JSONObject obj) {
        String question = obj.optString("question", "").trim();
        JSONArray opts = obj.optJSONArray("options");
        if (question.isEmpty() || opts == null || opts.length() == 0) return null;
        final int answerIdx = obj.optInt("answer", 0);
        final String explanation = obj.optString("explanation", "").trim();
        float d = ctx.getResources().getDisplayMetrics().density;
        int colText = ContextCompat.getColor(ctx, R.color.text);
        int colSec = ContextCompat.getColor(ctx, R.color.text_secondary);
        int colStroke = ContextCompat.getColor(ctx, R.color.stroke);
        int colCard2 = ContextCompat.getColor(ctx, R.color.card2);

        LinearLayout card = createCardShell(ctx);

        TextView badge = new TextView(ctx);
        badge.setText(obj.optString("title", "LATIHAN SOAL").toUpperCase());
        badge.setTextColor(colSec);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setLetterSpacing(0.08f);
        badge.setPadding(0, 0, 0, Math.round(6 * d));
        card.addView(badge);

        TextView tvQ = new TextView(ctx);
        tvQ.setText(question);
        tvQ.setTextColor(colText);
        tvQ.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tvQ.setTypeface(null, Typeface.BOLD);
        tvQ.setLineSpacing(0f, 1.28f);
        tvQ.setPadding(0, 0, 0, Math.round(10 * d));
        card.addView(tvQ);

        final TextView tvExplain = new TextView(ctx);
        tvExplain.setTextColor(colText);
        tvExplain.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tvExplain.setLineSpacing(0f, 1.3f);
        tvExplain.setVisibility(View.GONE);
        GradientDrawable expBg = new GradientDrawable();
        expBg.setColor(colCard2);
        expBg.setCornerRadius(12f * d);
        tvExplain.setBackground(expBg);
        int ep = Math.round(12 * d);
        tvExplain.setPadding(ep, ep, ep, ep);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        elp.topMargin = Math.round(10 * d);
        tvExplain.setLayoutParams(elp);

        final List<TextView> optViews = new ArrayList<>();
        final boolean[] answered = {false};

        for (int i = 0; i < opts.length(); i++) {
            final int idx = i;
            String optText = opts.optString(i, "").trim();
            if (optText.isEmpty()) continue;

            TextView tvOpt = new TextView(ctx);
            char letter = (char) ('A' + Math.min(idx, 25));
            tvOpt.setText(letter + ".  " + optText);
            tvOpt.setTextColor(colText);
            tvOpt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            tvOpt.setLineSpacing(0f, 1.24f);
            GradientDrawable optBg = new GradientDrawable();
            optBg.setColor(colCard2);
            optBg.setCornerRadius(12f * d);
            optBg.setStroke(Math.max(1, Math.round(1f * d)), colStroke);
            tvOpt.setBackground(optBg);
            tvOpt.setPadding(Math.round(12 * d), Math.round(10 * d), Math.round(12 * d), Math.round(10 * d));
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            olp.bottomMargin = Math.round(7 * d);
            tvOpt.setLayoutParams(olp);
            AnimationHelper.attachPressScale(tvOpt);
            optViews.add(tvOpt);

            tvOpt.setOnClickListener(v -> {
                if (answered[0]) return;
                answered[0] = true;
                boolean correct = (idx == answerIdx);
                if (correct) HapticFeedback.success(v);
                else HapticFeedback.tap(v);

                for (int k = 0; k < optViews.size(); k++) {
                    TextView ov = optViews.get(k);
                    GradientDrawable gd = new GradientDrawable();
                    gd.setCornerRadius(12f * d);
                    if (k == answerIdx) {
                        gd.setColor(0x2222C55E);
                        gd.setStroke(Math.round(1.5f * d), 0xFF22C55E);
                    } else if (k == idx && !correct) {
                        gd.setColor(0x22EF4444);
                        gd.setStroke(Math.round(1.5f * d), 0xFFEF4444);
                    } else {
                        gd.setColor(colCard2);
                        gd.setStroke(Math.max(1, Math.round(1f * d)), colStroke);
                        ov.setAlpha(0.55f);
                    }
                    ov.setBackground(gd);
                }

                String prefix = correct ? "Benar. " : "Kurang tepat. ";
                tvExplain.setText(prefix + (explanation.isEmpty() ? "Jawaban yang tepat adalah opsi " + ((char) ('A' + answerIdx)) + "." : explanation));
                tvExplain.setVisibility(View.VISIBLE);
                AnimationHelper.popView(tvExplain);
            });
            card.addView(tvOpt);
        }

        card.addView(tvExplain);
        return card;
    }

    private static View buildChecklistCard(Context ctx, JSONObject obj) {
        JSONArray items = obj.optJSONArray("items");
        if (items == null || items.length() == 0) return null;
        float d = ctx.getResources().getDisplayMetrics().density;
        int colText = ContextCompat.getColor(ctx, R.color.text);
        int colSec = ContextCompat.getColor(ctx, R.color.text_secondary);
        int colStroke = ContextCompat.getColor(ctx, R.color.stroke);
        int colBg = ContextCompat.getColor(ctx, R.color.bg);

        LinearLayout card = createCardShell(ctx);

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(0, 0, 0, Math.round(8 * d));

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(obj.optString("title", "Checklist Langkah").trim());
        tvTitle.setTextColor(colText);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        final int total = items.length();
        final TextView tvCount = new TextView(ctx);
        tvCount.setText("0/" + total);
        tvCount.setTextColor(colSec);
        tvCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tvCount.setTypeface(null, Typeface.BOLD);
        hdr.addView(tvTitle);
        hdr.addView(tvCount);
        card.addView(hdr);

        final ProgressBar pb = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(0);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, Math.round(5 * d));
        pblp.bottomMargin = Math.round(10 * d);
        pb.setLayoutParams(pblp);
        card.addView(pb);

        final boolean[] checked = new boolean[total];
        for (int i = 0; i < total; i++) {
            final int idx = i;
            String itemText = items.optString(i, "").trim();
            if (itemText.isEmpty()) continue;

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Math.round(2 * d), Math.round(7 * d), Math.round(2 * d), Math.round(7 * d));

            TextView box = new TextView(ctx);
            int bSize = Math.round(20 * d);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(bSize, bSize);
            blp.setMarginEnd(Math.round(11 * d));
            box.setLayoutParams(blp);
            box.setGravity(Gravity.CENTER);
            box.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            box.setTypeface(null, Typeface.BOLD);
            applyCheckStyle(box, false, colText, colStroke, colBg, d);

            TextView tvItem = new TextView(ctx);
            tvItem.setText(itemText);
            tvItem.setTextColor(colText);
            tvItem.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            tvItem.setLineSpacing(0f, 1.24f);
            tvItem.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            row.addView(box);
            row.addView(tvItem);

            row.setOnClickListener(v -> {
                checked[idx] = !checked[idx];
                if (checked[idx]) HapticFeedback.success(v);
                else HapticFeedback.tap(v);
                applyCheckStyle(box, checked[idx], colText, colStroke, colBg, d);
                if (checked[idx]) {
                    tvItem.setPaintFlags(tvItem.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
                    tvItem.setAlpha(0.55f);
                } else {
                    tvItem.setPaintFlags(tvItem.getPaintFlags() & (~Paint.STRIKE_THRU_TEXT_FLAG));
                    tvItem.setAlpha(1f);
                }
                int done = 0;
                for (boolean b : checked) if (b) done++;
                tvCount.setText(done + "/" + total);
                AnimationHelper.animateProgress(pb, Math.round((done * 100f) / total));
                AnimationHelper.popView(box);
            });
            card.addView(row);
        }
        return card;
    }

    private static void applyCheckStyle(TextView box, boolean done, int colText, int colStroke, int colBg, float d) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(6f * d);
        if (done) {
            gd.setColor(colText);
            box.setText("✓");
            box.setTextColor(colBg);
        } else {
            gd.setColor(0x00000000);
            gd.setStroke(Math.max(1, Math.round(1.5f * d)), colStroke);
            box.setText("");
        }
        box.setBackground(gd);
    }
}
