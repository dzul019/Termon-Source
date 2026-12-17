package com.ilmi.termon.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.ilmi.termon.R;
import com.ilmi.termon.utils.HapticFeedback;
import com.ilmi.termon.agent.AgentBrain;
import com.ilmi.termon.agent.ChatSessionStore;
import com.ilmi.termon.agent.CortexMemory;
import com.ilmi.termon.agent.SmartMemory;
import com.ilmi.termon.agent.TokenUsageTracker;
import com.ilmi.termon.agent.UserPreferenceTracker;
import com.ilmi.termon.ai.WorkerAI;
import com.ilmi.termon.config.AIConfig;
import com.ilmi.termon.ui.adapter.ModelListAdapter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class AISettingsActivity extends AppCompatActivity {
    private static final String[] PROVIDER_IDS = {
        AIConfig.PROVIDER_GEMINI,
        AIConfig.PROVIDER_GROQ,
        AIConfig.PROVIDER_OPENROUTER,
        AIConfig.PROVIDER_OPENAI,
        AIConfig.PROVIDER_CLAUDE,
        AIConfig.PROVIDER_DEEPSEEK,
        AIConfig.PROVIDER_CUSTOM
    };
    private static final String[] PROVIDER_LABELS = {
        "Gemini",
        "Groq",
        "OpenRouter",
        "OpenAI",
        "Claude",
        "DeepSeek",
        "Custom"
    };

    private LinearLayout providerChipRow, promptPresetRow;
    private RecyclerView modelRecyclerView;
    private ModelListAdapter modelAdapter;
    private EditText apiKeyInput, baseUrlInput, customModelInput, githubTokenInput, modelSearchInput, systemPromptInput;
    private View apiKeySection, customBaseContainer, customModelLayout, modelFilterBar;
    private TextView tvDetectedProvider, tvVaultBadge, tvVaultHeroModel, tvVaultHeroSub, tvVaultUsageChip, tvModelCount, tvModelEmpty, txtTestResult, btnPasteApiKey, btnToggleApiVis, btnPasteGhToken, btnFetchLiveModels, btnFilterFree;
    private SwitchMaterial aiToggle, cortexToggle;
    private Button saveBtn, btnTestApi, clearMemBtn, clearPrefBtn;
    private View btnBack;

    private String selectedProvider = AIConfig.PROVIDER_GEMINI;
    private String selectedModel = "gemini-2.5-flash";
    private boolean apiKeyVisible = false;
    private boolean filterFreeOnly = false;
    private boolean loadingFields = false;
    private List<String> liveModels = new ArrayList<>();
    private final android.os.Handler debounceHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final java.util.concurrent.ExecutorService saveExecutor = java.util.concurrent.Executors.newSingleThreadExecutor();
    private Runnable pendingPromptSave;
    private Runnable pendingGithubSave;
    private Runnable pendingScreenSave;
    private Runnable pendingApiKeySave;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE, android.view.WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_ai_settings);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        View decorContent = findViewById(android.R.id.content);
        if (decorContent != null) {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(decorContent, (v, insets) -> {
                androidx.core.graphics.Insets bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() | androidx.core.view.WindowInsetsCompat.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }

        AIConfig.load(this);
        SmartMemory.init(this);
        CortexMemory.init(this);
        UserPreferenceTracker.init(this);

        View aiRoot = findViewById(R.id.aiSettingsRoot);
        TextView tabConn = findViewById(R.id.tabAiConn);
        TextView tabModel = findViewById(R.id.tabAiModel);
        TextView tabAdv = findViewById(R.id.tabAiAdv);
        View secConn = findViewById(R.id.secAiConn);
        View secModel = findViewById(R.id.secAiModel);
        View secAdv = findViewById(R.id.secAiAdv);
        TextView[] aiTabs = {tabConn, tabModel, tabAdv};
        View[] aiSecs = {secConn, secModel, secAdv};
        for (int ti = 0; ti < aiTabs.length; ti++) {
            final int selIdx = ti;
            if (aiTabs[ti] == null) continue;
            AnimationHelper.attachPressScale(aiTabs[ti]);
            aiTabs[ti].setOnClickListener(v -> {
                HapticFeedback.tap(v);
                for (int k = 0; k < aiTabs.length; k++) {
                    boolean active = (k == selIdx);
                    if (aiTabs[k] != null) {
                        int tc = ContextCompat.getColor(this, active ? R.color.bg : R.color.text_secondary);
                        aiTabs[k].setBackgroundResource(active ? R.drawable.active_pill_bg : R.drawable.badge_bg);
                        aiTabs[k].setTextColor(tc);
                        androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(aiTabs[k], android.content.res.ColorStateList.valueOf(tc));
                    }
                    if (aiSecs[k] != null) {
                        if (active) {
                            if (aiSecs[k].getVisibility() != View.VISIBLE) {
                                aiSecs[k].animate().cancel();
                                aiSecs[k].setAlpha(0f);
                                aiSecs[k].setVisibility(View.VISIBLE);
                                aiSecs[k].animate().alpha(1f).setDuration(150L).start();
                            }
                        } else {
                            aiSecs[k].animate().cancel();
                            aiSecs[k].setVisibility(View.GONE);
                            aiSecs[k].setAlpha(1f);
                        }
                    }
                }
            });
        }
        if (aiRoot instanceof android.view.ViewGroup) {
            AnimationHelper.animateCards((android.view.ViewGroup) aiRoot);
            AnimationHelper.attachInteractiveTree(aiRoot);
        }
        providerChipRow = findViewById(R.id.providerChipRow);
        promptPresetRow = findViewById(R.id.promptPresetRow);
        systemPromptInput = findViewById(R.id.systemPromptInput);
        tvVaultBadge = findViewById(R.id.tvVaultBadge);
        tvVaultHeroModel = findViewById(R.id.tvVaultHeroModel);
        tvVaultHeroSub = findViewById(R.id.tvVaultHeroSub);
        tvVaultUsageChip = findViewById(R.id.tvVaultUsageChip);
        modelRecyclerView = findViewById(R.id.modelRecyclerView);
        tvModelCount = findViewById(R.id.tvModelCount);
        tvModelEmpty = findViewById(R.id.tvModelEmpty);
        apiKeySection = findViewById(R.id.apiKeySection);
        apiKeyInput = findViewById(R.id.apiKeyInput);
        baseUrlInput = findViewById(R.id.baseUrlInput);
        customModelInput = findViewById(R.id.customModelInput);
        githubTokenInput = findViewById(R.id.githubTokenInput);
        customBaseContainer = findViewById(R.id.customBaseContainer);
        customModelLayout = findViewById(R.id.customModelLayout);
        tvDetectedProvider = findViewById(R.id.tvDetectedProvider);
        txtTestResult = findViewById(R.id.txtTestResult);
        btnPasteApiKey = findViewById(R.id.btnPasteApiKey);
        btnToggleApiVis = findViewById(R.id.btnToggleApiVis);
        btnPasteGhToken = findViewById(R.id.btnPasteGhToken);
        btnFetchLiveModels = findViewById(R.id.btnFetchLiveModels);
        btnFilterFree = findViewById(R.id.btnFilterFree);
        modelFilterBar = findViewById(R.id.modelFilterBar);
        modelSearchInput = findViewById(R.id.modelSearchInput);
        aiToggle = null;
        cortexToggle = findViewById(R.id.cortexToggle);
        saveBtn = findViewById(R.id.saveBtn);
        btnTestApi = findViewById(R.id.btnTestApi);
        clearMemBtn = findViewById(R.id.clearMemBtn);
        clearPrefBtn = findViewById(R.id.clearPrefBtn);
        btnBack = findViewById(R.id.btnBack);

        modelAdapter = new ModelListAdapter();
        modelAdapter.setOnModelSelectedListener(m -> {
            selectedModel = m;
            if (customModelInput != null) customModelInput.setText("");
            final String provSnap = selectedProvider;
            final String modelSnap = m;
            if (provSnap.equals(AIConfig.USER_PROVIDER) || !AIConfig.getKeyForProvider(this, provSnap).trim().isEmpty()) {
                AIConfig.USER_MODEL = modelSnap;
            }
            if (tvVaultHeroModel != null) tvVaultHeroModel.setText(AIConfig.getActiveModelLabel());
            saveExecutor.execute(() -> {
                android.content.Context appCtx = getApplicationContext();
                AIConfig.setModelForProvider(appCtx, provSnap, modelSnap);
                if (provSnap.equals(AIConfig.USER_PROVIDER)) {
                    AIConfig.USER_MODEL = modelSnap;
                    AIConfig.save(appCtx);
                }
            });
        });
        if (modelRecyclerView != null) {
            modelRecyclerView.setLayoutManager(new LinearLayoutManager(this));
            modelRecyclerView.setAdapter(modelAdapter);
        }

        selectedProvider = (AIConfig.USER_PROVIDER != null && !AIConfig.USER_PROVIDER.isEmpty() && !AIConfig.PROVIDER_FREE.equals(AIConfig.USER_PROVIDER))
            ? AIConfig.USER_PROVIDER
            : AIConfig.PROVIDER_GEMINI;
        selectedModel = (AIConfig.USER_MODEL != null && !AIConfig.USER_MODEL.isEmpty())
            ? AIConfig.USER_MODEL
            : AIConfig.getModelForProvider(this, selectedProvider);
        liveModels = AIConfig.getCachedModels(this, selectedProvider);

        if (btnBack != null) {
            AnimationHelper.attachPressScale(btnBack);
            btnBack.setOnClickListener(v -> finish());
        }
        AnimationHelper.attachPressScale(btnPasteApiKey);
        AnimationHelper.attachPressScale(btnToggleApiVis);
        AnimationHelper.attachPressScale(btnPasteGhToken);
        AnimationHelper.attachPressScale(btnFetchLiveModels);
        AnimationHelper.attachPressScale(btnFilterFree);

        if (aiToggle != null) aiToggle.setChecked(true);
        loadingFields = true;
        cortexToggle.setChecked(AIConfig.CORTEX_ENABLED);
        loadingFields = false;
        cortexToggle.setOnCheckedChangeListener((btn, isChecked) -> {
            if (loadingFields) return;
            AIConfig.CORTEX_ENABLED = isChecked;
            saveExecutor.execute(() -> {
                AIConfig.CORTEX_ENABLED = isChecked;
                AIConfig.save(getApplicationContext());
            });
        });
        loadingFields = true;
        apiKeyInput.setText(AIConfig.getKeyForProvider(this, selectedProvider));
        baseUrlInput.setText(AIConfig.getBaseUrlForProvider(this, selectedProvider));
        loadingFields = false;
        if (systemPromptInput != null) systemPromptInput.setText(AIConfig.USER_SYSTEM_PROMPT != null ? AIConfig.USER_SYSTEM_PROMPT : "");
        renderPromptPresets();

        if (systemPromptInput != null) {
            systemPromptInput.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    final String val = s != null ? s.toString().trim() : "";
                    AIConfig.USER_SYSTEM_PROMPT = val;
                    if (pendingPromptSave != null) debounceHandler.removeCallbacks(pendingPromptSave);
                    pendingPromptSave = () -> saveExecutor.execute(() -> {
                        AIConfig.USER_SYSTEM_PROMPT = val;
                        AIConfig.save(getApplicationContext());
                    });
                    debounceHandler.postDelayed(pendingPromptSave, 450L);
                }
                @Override public void afterTextChanged(Editable s) {}
            });
        }
        if (githubTokenInput != null) {
            githubTokenInput.setText(AIConfig.getGithubToken(this));
            githubTokenInput.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    final String val = s != null ? s.toString().trim() : "";
                    if (pendingGithubSave != null) debounceHandler.removeCallbacks(pendingGithubSave);
                    pendingGithubSave = () -> saveExecutor.execute(() -> AIConfig.setGithubToken(getApplicationContext(), val));
                    debounceHandler.postDelayed(pendingGithubSave, 450L);
                }
                @Override public void afterTextChanged(Editable s) {}
            });
        }
        final EditText screenKeyEt = findViewById(R.id.screenApiKeyInput);
        final EditText screenUrlEt = findViewById(R.id.screenBaseUrlInput);
        final EditText screenModelEt = findViewById(R.id.screenModelInput);
        if (screenKeyEt != null && screenUrlEt != null && screenModelEt != null) {
            screenKeyEt.setText(com.ilmi.termon.config.ScreenApiConfig.getApiKey(this));
            screenUrlEt.setText(com.ilmi.termon.config.ScreenApiConfig.getBaseUrl(this));
            screenModelEt.setText(com.ilmi.termon.config.ScreenApiConfig.getModel(this));
            TextWatcher screenTw = new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    final String sk = screenKeyEt.getText().toString();
                    final String su = screenUrlEt.getText().toString();
                    final String sm = screenModelEt.getText().toString();
                    if (pendingScreenSave != null) debounceHandler.removeCallbacks(pendingScreenSave);
                    pendingScreenSave = () -> saveExecutor.execute(() -> com.ilmi.termon.config.ScreenApiConfig.save(getApplicationContext(), sk, su, sm));
                    debounceHandler.postDelayed(pendingScreenSave, 450L);
                }
                @Override public void afterTextChanged(Editable s) {}
            };
            screenKeyEt.addTextChangedListener(screenTw);
            screenUrlEt.addTextChangedListener(screenTw);
            screenModelEt.addTextChangedListener(screenTw);

            View btnPasteScreen = findViewById(R.id.btnPasteScreenKey);
            if (btnPasteScreen != null) {
                AnimationHelper.attachPressScale(btnPasteScreen);
                btnPasteScreen.setOnClickListener(v -> pasteInto(screenKeyEt, "API Key pendamping ditempel"));
            }
            final TextView btnToggleScreenVis = findViewById(R.id.btnToggleScreenKeyVis);
            if (btnToggleScreenVis != null) {
                final boolean[] screenVis = {false};
                AnimationHelper.attachPressScale(btnToggleScreenVis);
                btnToggleScreenVis.setOnClickListener(v -> {
                    screenVis[0] = !screenVis[0];
                    screenKeyEt.setInputType(screenVis[0]
                        ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                        : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
                    screenKeyEt.setTypeface(Typeface.MONOSPACE);
                    screenKeyEt.setSelection(screenKeyEt.getText().length());
                    btnToggleScreenVis.setText(screenVis[0] ? "Tutup" : "Lihat");
                });
            }
            View btnTestScreen = findViewById(R.id.btnTestScreenApi);
            View btnClearScreen = findViewById(R.id.btnClearScreenApi);
            final TextView tvScreenStatusTop = findViewById(R.id.tvScreenModelStatus);
            final View hsvScreenTop = findViewById(R.id.hsvScreenModels);
            if (btnTestScreen != null) {
                btnTestScreen.setOnClickListener(v -> {
                    String k = screenKeyEt.getText().toString().trim();
                    String u = screenUrlEt.getText().toString().trim();
                    String m = screenModelEt.getText().toString().trim();
                    if (k.isEmpty() || u.isEmpty() || m.isEmpty()) {
                        Toast.makeText(AISettingsActivity.this, "Isi API Key, URL Endpoint, dan Model dulu", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (tvScreenStatusTop != null) {
                        tvScreenStatusTop.setVisibility(View.VISIBLE);
                        tvScreenStatusTop.setText("Mengetes koneksi Model Pendamping...");
                    }
                    btnTestScreen.setEnabled(false);
                    new Thread(() -> {
                        String res = new WorkerAI(AISettingsActivity.this).testConnection("custom", k, m, u);
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            btnTestScreen.setEnabled(true);
                            if (tvScreenStatusTop != null) {
                                tvScreenStatusTop.setVisibility(View.VISIBLE);
                                tvScreenStatusTop.setText(res);
                            }
                        });
                    }).start();
                });
            }
            if (btnClearScreen != null) {
                btnClearScreen.setOnClickListener(v -> {
                    BottomSheetHelper.showConfirm(
                        AISettingsActivity.this,
                        "Hapus Model Pendamping?",
                        "API Key, URL Endpoint, dan Model Pendamping di tab Lanjutan akan dihapus. API Key utama tetap aman.",
                        "Hapus Pendamping",
                        true,
                        () -> {
                            com.ilmi.termon.config.ScreenApiConfig.clear(AISettingsActivity.this);
                            screenKeyEt.setText("");
                            screenUrlEt.setText("");
                            screenModelEt.setText("");
                            if (tvScreenStatusTop != null) tvScreenStatusTop.setVisibility(View.GONE);
                            if (hsvScreenTop != null) hsvScreenTop.setVisibility(View.GONE);
                            Toast.makeText(AISettingsActivity.this, "Model Pendamping dihapus", Toast.LENGTH_SHORT).show();
                        }
                    );
                });
            }
            View btnFetchScreen = findViewById(R.id.btnFetchScreenModels);
            final TextView tvScreenStatus = findViewById(R.id.tvScreenModelStatus);
            final View hsvScreenModels = findViewById(R.id.hsvScreenModels);
            final LinearLayout llScreenChips = findViewById(R.id.llScreenModelChips);
            if (btnFetchScreen != null) {
                btnFetchScreen.setOnClickListener(v -> {
                    String key = screenKeyEt.getText().toString().trim();
                    String base = screenUrlEt.getText().toString().trim();
                    if (base.isEmpty()) {
                        Toast.makeText(AISettingsActivity.this, "Isi URL Endpoint terlebih dulu", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (tvScreenStatus != null) {
                        tvScreenStatus.setVisibility(View.VISIBLE);
                        tvScreenStatus.setText("Mengambil daftar model...");
                    }
                    new Thread(() -> {
                        java.util.List<String> models = new java.util.ArrayList<>();
                        String errMsg = null;
                        java.net.HttpURLConnection conn = null;
                        try {
                            String cleanBase = base.replaceAll("/+$", "");
                            if (cleanBase.endsWith("/chat/completions")) {
                                cleanBase = cleanBase.substring(0, cleanBase.length() - "/chat/completions".length());
                            }
                            String modelsUrl = cleanBase.endsWith("/models") ? cleanBase : (cleanBase + "/models");
                            java.net.URL u = new java.net.URL(modelsUrl);
                            conn = (java.net.HttpURLConnection) u.openConnection();
                            conn.setRequestMethod("GET");
                            conn.setConnectTimeout(10000);
                            conn.setReadTimeout(12000);
                            if (!key.isEmpty()) {
                                conn.setRequestProperty("Authorization", "Bearer " + key);
                            }
                            conn.setRequestProperty("Accept", "application/json");
                            int code = conn.getResponseCode();
                            if (code >= 200 && code < 300) {
                                java.io.InputStream is = conn.getInputStream();
                                if (is != null) {
                                    try (android.util.JsonReader reader = new android.util.JsonReader(
                                            new java.io.InputStreamReader(is, java.nio.charset.StandardCharsets.UTF_8))) {
                                        reader.setLenient(true);
                                        if (reader.peek() == android.util.JsonToken.BEGIN_OBJECT) {
                                            reader.beginObject();
                                            while (reader.hasNext() && models.size() < 60) {
                                                String field = reader.nextName();
                                                if (("data".equals(field) || "models".equals(field))
                                                        && reader.peek() == android.util.JsonToken.BEGIN_ARRAY) {
                                                    reader.beginArray();
                                                    while (reader.hasNext() && models.size() < 60) {
                                                        if (reader.peek() == android.util.JsonToken.BEGIN_OBJECT) {
                                                            reader.beginObject();
                                                            String mId = "";
                                                            String mName = "";
                                                            while (reader.hasNext()) {
                                                                String k = reader.nextName();
                                                                if ("id".equals(k) && reader.peek() == android.util.JsonToken.STRING) {
                                                                    mId = reader.nextString().trim();
                                                                } else if ("name".equals(k) && reader.peek() == android.util.JsonToken.STRING) {
                                                                    mName = reader.nextString().trim();
                                                                } else {
                                                                    reader.skipValue();
                                                                }
                                                            }
                                                            reader.endObject();
                                                            String chosen = !mId.isEmpty() ? mId : mName;
                                                            if (!chosen.isEmpty()) models.add(chosen);
                                                        } else {
                                                            reader.skipValue();
                                                        }
                                                    }
                                                    while (reader.hasNext()) reader.skipValue();
                                                    reader.endArray();
                                                } else {
                                                    reader.skipValue();
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                errMsg = "HTTP " + code;
                            }
                        } catch (Exception ex) {
                            errMsg = ex.getMessage();
                        } finally {
                            if (conn != null) conn.disconnect();
                        }
                        final String finalErr = errMsg;
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            if (models.isEmpty()) {
                                if (tvScreenStatus != null) {
                                    tvScreenStatus.setVisibility(View.VISIBLE);
                                    tvScreenStatus.setText("Gagal mengambil model" + (finalErr != null ? (" (" + finalErr + ")") : "") + ".");
                                }
                                if (hsvScreenModels != null) hsvScreenModels.setVisibility(View.GONE);
                                return;
                            }
                            if (tvScreenStatus != null) {
                                tvScreenStatus.setVisibility(View.VISIBLE);
                                tvScreenStatus.setText("Ditemukan " + models.size() + " model. Ketuk untuk memilih:");
                            }
                            if (hsvScreenModels != null) hsvScreenModels.setVisibility(View.VISIBLE);
                            if (llScreenChips != null) {
                                llScreenChips.removeAllViews();
                                float d = getResources().getDisplayMetrics().density;
                                String cur = screenModelEt.getText().toString().trim();
                                for (final String mId : models) {
                                    TextView chip = new TextView(AISettingsActivity.this);
                                    chip.setText(mId);
                                    chip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11.5f);
                                    boolean sel = mId.equals(cur);
                                    chip.setTypeface(null, sel ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                                    chip.setPadding(Math.round(11 * d), Math.round(6 * d), Math.round(11 * d), Math.round(6 * d));
                                    chip.setBackgroundResource(sel ? R.drawable.active_pill_bg : R.drawable.input_field_bg);
                                    chip.setTextColor(androidx.core.content.ContextCompat.getColor(AISettingsActivity.this, sel ? R.color.bg : R.color.text));
                                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                                    lp.setMarginEnd(Math.round(6 * d));
                                    chip.setLayoutParams(lp);
                                    AnimationHelper.attachPressScale(chip);
                                    chip.setOnClickListener(cv -> {
                                        screenModelEt.setText(mId);
                                        for (int ci = 0; ci < llScreenChips.getChildCount(); ci++) {
                                            View child = llScreenChips.getChildAt(ci);
                                            if (child instanceof TextView) {
                                                TextView tvChip = (TextView) child;
                                                boolean isSelChip = mId.equals(tvChip.getText().toString());
                                                tvChip.setTypeface(null, isSelChip ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                                                tvChip.setBackgroundResource(isSelChip ? R.drawable.active_pill_bg : R.drawable.input_field_bg);
                                                tvChip.setTextColor(androidx.core.content.ContextCompat.getColor(AISettingsActivity.this, isSelChip ? R.color.bg : R.color.text));
                                            }
                                        }
                                        Toast.makeText(AISettingsActivity.this, "Model pendamping: " + mId, Toast.LENGTH_SHORT).show();
                                    });
                                    llScreenChips.addView(chip);
                                }
                            }
                        });
                    }).start();
                });
            }
        }

        View btnGetKey = findViewById(R.id.btnGetApiKey);
        if (btnGetKey != null) {
            AnimationHelper.attachPressScale(btnGetKey);
            btnGetKey.setOnClickListener(v -> openProviderKeyPage());
        }
        if (btnPasteApiKey != null) {
            btnPasteApiKey.setOnClickListener(v -> pasteInto(apiKeyInput, "API Key ditempel"));
        }
        if (btnPasteGhToken != null) {
            btnPasteGhToken.setOnClickListener(v -> pasteInto(githubTokenInput, "GitHub Token ditempel"));
        }
        if (btnToggleApiVis != null) {
            btnToggleApiVis.setOnClickListener(v -> {
                apiKeyVisible = !apiKeyVisible;
                apiKeyInput.setInputType(apiKeyVisible
                    ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                    : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
                apiKeyInput.setTypeface(Typeface.MONOSPACE);
                apiKeyInput.setSelection(apiKeyInput.getText().length());
                btnToggleApiVis.setText(apiKeyVisible ? "Tutup" : "Lihat");
            });
        }

        apiKeyInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (loadingFields) return;
                String k = s.toString().trim();
                String detected = null;
                if (k.startsWith("AIza") && k.length() >= 20) detected = AIConfig.PROVIDER_GEMINI;
                else if (k.startsWith("gsk_") && k.length() >= 20) detected = AIConfig.PROVIDER_GROQ;
                else if (k.startsWith("sk-ant-") && k.length() >= 20) detected = AIConfig.PROVIDER_CLAUDE;
                else if (k.startsWith("sk-or-") && k.length() >= 20) detected = AIConfig.PROVIDER_OPENROUTER;
                if (detected != null && !detected.equals(selectedProvider) && !AIConfig.PROVIDER_CUSTOM.equals(selectedProvider)) {
                    final String detectedProv = detected;
                    selectedProvider = detected;
                    if (pendingApiKeySave != null) debounceHandler.removeCallbacks(pendingApiKeySave);
                    pendingApiKeySave = () -> saveExecutor.execute(() -> AIConfig.setKeyForProvider(getApplicationContext(), detectedProv, k));
                    debounceHandler.postDelayed(pendingApiKeySave, 450L);
                    renderProviders();
                    renderModels();
                    Toast.makeText(AISettingsActivity.this, "Provider otomatis terdeteksi: " + detected.toUpperCase(), Toast.LENGTH_SHORT).show();
                    return;
                }
                final String provSnap = selectedProvider;
                if (pendingApiKeySave != null) debounceHandler.removeCallbacks(pendingApiKeySave);
                pendingApiKeySave = () -> saveExecutor.execute(() -> AIConfig.setKeyForProvider(getApplicationContext(), provSnap, k));
                debounceHandler.postDelayed(pendingApiKeySave, 450L);
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        if (btnFetchLiveModels != null) {
            btnFetchLiveModels.setOnClickListener(v -> fetchLiveModelsAsync());
        }
        if (btnFilterFree != null) {
            btnFilterFree.setOnClickListener(v -> {
                filterFreeOnly = !filterFreeOnly;
                int fc = ContextCompat.getColor(this, filterFreeOnly ? R.color.bg : R.color.text_secondary);
                btnFilterFree.setBackgroundResource(filterFreeOnly ? R.drawable.active_pill_bg : R.drawable.badge_bg);
                btnFilterFree.setTextColor(fc);
                androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(btnFilterFree, android.content.res.ColorStateList.valueOf(fc));
                renderModels();
            });
        }
        if (modelSearchInput != null) {
            modelSearchInput.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) { renderModels(); }
                @Override public void afterTextChanged(Editable s) {}
            });
        }
        renderProviders();
        renderModels();
        fetchLiveModelsAsync();

        btnTestApi.setOnClickListener(v -> {
            String key = apiKeyInput.getText().toString().trim();
            if (key.isEmpty()) {
                txtTestResult.setVisibility(View.VISIBLE);
                txtTestResult.setText("Tempel API Key untuk " + selectedProvider.toUpperCase() + " dulu ya.");
                return;
            }
            String customM = customModelInput.getText().toString().trim();
            String model = !customM.isEmpty() ? customM : selectedModel;
            String base = baseUrlInput.getText().toString().trim();

            txtTestResult.setVisibility(View.VISIBLE);
            txtTestResult.setText("Mengetes koneksi ke " + selectedProvider.toUpperCase() + "...");
            btnTestApi.setEnabled(false);

            new Thread(() -> {
                WorkerAI w = new WorkerAI(this);
                String testModel = model;
                if (AIConfig.PROVIDER_CUSTOM.equals(selectedProvider)
                        && (testModel == null || testModel.trim().isEmpty() || "openrouter/free".equals(testModel))) {
                    List<String> autoModels = w.fetchAvailableModels(selectedProvider, key, base);
                    if (autoModels != null && !autoModels.isEmpty()) {
                        testModel = autoModels.get(0);
                        final String picked = testModel;
                        AIConfig.saveCachedModels(this, selectedProvider, autoModels);
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            liveModels = autoModels;
                            selectedModel = picked;
                            if (customModelInput != null && customModelInput.getText().toString().trim().isEmpty()) {
                                customModelInput.setText(picked);
                            }
                            renderModels();
                            txtTestResult.setText("Menemukan " + autoModels.size() + " model, mengetes " + picked + "...");
                        });
                    }
                }
                String res = w.testConnection(selectedProvider, key, testModel, base);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    btnTestApi.setEnabled(true);
                    txtTestResult.setText(res);
                });
            }).start();
        });

        saveBtn.setOnClickListener(v -> {
            AIConfig.AI_ENABLED = true;
            AIConfig.CORTEX_ENABLED = cortexToggle.isChecked();
            String key = apiKeyInput.getText().toString().trim();
            if (key.isEmpty()) {
                Toast.makeText(this, "Tempel API Key untuk " + selectedProvider.toUpperCase() + " dulu ya", Toast.LENGTH_SHORT).show();
                return;
            }
            debounceHandler.removeCallbacksAndMessages(null);
            final String prov = selectedProvider;
            final String baseUrl = baseUrlInput.getText().toString().trim();
            String customM = customModelInput.getText().toString().trim();
            final String model = !customM.isEmpty() ? customM : selectedModel;
            final String sysPrompt = systemPromptInput != null ? systemPromptInput.getText().toString().trim() : AIConfig.USER_SYSTEM_PROMPT;
            final String ghToken = githubTokenInput != null ? githubTokenInput.getText().toString().trim() : null;
            AIConfig.USER_PROVIDER = prov;
            AIConfig.USER_API_KEY = key;
            AIConfig.USER_BASE_URL = baseUrl;
            AIConfig.USER_MODEL = model;
            AIConfig.USER_SYSTEM_PROMPT = sysPrompt;
            saveBtn.setEnabled(false);
            saveExecutor.execute(() -> {
                android.content.Context appCtx = getApplicationContext();
                AIConfig.setKeyForProvider(appCtx, prov, key);
                AIConfig.setModelForProvider(appCtx, prov, model);
                AIConfig.setBaseUrlForProvider(appCtx, prov, baseUrl);
                AIConfig.save(appCtx);
                if (ghToken != null) {
                    AIConfig.setGithubToken(appCtx, ghToken);
                }
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(AISettingsActivity.this, "Pengaturan AI tersimpan", Toast.LENGTH_SHORT).show();
                    finish();
                });
            });
        });

        clearMemBtn.setOnClickListener(v -> {
            BottomSheetHelper.showConfirm(
                this,
                "Hapus Semua Riwayat Chat?",
                "Semua sesi obrolan dan memori percakapan akan dibersihkan.",
                "Hapus",
                true,
                () -> {
                    new Thread(() -> {
                        new ChatSessionStore(this).clearAll();
                        AgentBrain.clearChatHistory();
                        com.ilmi.termon.agent.AISandboxTerminal.clearAllSessionSandboxes(this);
                        getSharedPreferences("smart_memory", MODE_PRIVATE).edit().clear().apply();
                        getSharedPreferences("cortex_memory", MODE_PRIVATE).edit().clear().apply();
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed()) {
                                Toast.makeText(this, "Semua riwayat chat dihapus", Toast.LENGTH_SHORT).show();
                            }
                        });
                    }).start();
                }
            );
        });

        clearPrefBtn.setOnClickListener(v -> {
            String[] opts = {
                "Hapus Kunci Utama (" + selectedProvider.toUpperCase() + ")",
                "Hapus Model Pendamping (Lanjutan)",
                "Hapus Token GitHub"
            };
            BottomSheetHelper.showOptions(this, "Pilih Kunci yang Dihapus", "Hanya kunci yang kamu pilih yang akan dihapus.", opts, -1, idx -> {
                if (idx == 0) {
                    AIConfig.setKeyForProvider(this, selectedProvider, "");
                    if (selectedProvider.equals(AIConfig.USER_PROVIDER)) {
                        AIConfig.USER_API_KEY = "";
                        AIConfig.USER_PROVIDER = "";
                        AIConfig.save(this);
                    }
                    loadingFields = true;
                    apiKeyInput.setText("");
                    baseUrlInput.setText("");
                    customModelInput.setText("");
                    loadingFields = false;
                    txtTestResult.setVisibility(View.GONE);
                    renderProviders();
                    renderModels();
                    Toast.makeText(this, "API Key " + selectedProvider.toUpperCase() + " dihapus", Toast.LENGTH_SHORT).show();
                } else if (idx == 1) {
                    com.ilmi.termon.config.ScreenApiConfig.clear(this);
                    EditText sk = findViewById(R.id.screenApiKeyInput);
                    EditText su = findViewById(R.id.screenBaseUrlInput);
                    EditText sm = findViewById(R.id.screenModelInput);
                    if (sk != null) sk.setText("");
                    if (su != null) su.setText("");
                    if (sm != null) sm.setText("");
                    View hsv = findViewById(R.id.hsvScreenModels);
                    View stv = findViewById(R.id.tvScreenModelStatus);
                    if (hsv != null) hsv.setVisibility(View.GONE);
                    if (stv != null) stv.setVisibility(View.GONE);
                    Toast.makeText(this, "API Key Model Pendamping dihapus", Toast.LENGTH_SHORT).show();
                } else if (idx == 2) {
                    AIConfig.setGithubToken(this, "");
                    if (githubTokenInput != null) githubTokenInput.setText("");
                    Toast.makeText(this, "Token GitHub dihapus", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void pasteInto(EditText target, String toastMsg) {
        if (target == null) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
            ClipData.Item item = cm.getPrimaryClip().getItemAt(0);
            CharSequence txt = item.coerceToText(this);
            if (txt != null && txt.length() > 0) {
                target.setText(txt.toString().trim());
                target.setSelection(target.getText().length());
                Toast.makeText(this, toastMsg, Toast.LENGTH_SHORT).show();
                return;
            }
        }
        Toast.makeText(this, "Clipboard kosong", Toast.LENGTH_SHORT).show();
    }

    private void renderProviders() {
        providerChipRow.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        int padH = Math.round(14 * d);
        int hPx = Math.round(36 * d);
        int gap = Math.round(8 * d);

        for (int i = 0; i < PROVIDER_IDS.length; i++) {
            final String pid = PROVIDER_IDS[i];
            boolean active = pid.equals(selectedProvider);
            TextView tv = new TextView(this);
            boolean hasSavedKey = !AIConfig.getKeyForProvider(this, pid).trim().isEmpty();
            tv.setText(hasSavedKey ? (PROVIDER_LABELS[i] + " ●") : PROVIDER_LABELS[i]);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            tv.setTypeface(null, Typeface.BOLD);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(padH, 0, padH, 0);
            tv.setBackgroundResource(active ? R.drawable.active_pill_bg : R.drawable.badge_bg);
            tv.setTextColor(ContextCompat.getColor(this, active ? R.color.bg : R.color.text_secondary));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, hPx);
            lp.setMarginEnd(gap);
            tv.setLayoutParams(lp);
            tv.setOnClickListener(v -> {
                AIConfig.setKeyForProvider(this, selectedProvider, apiKeyInput.getText().toString().trim());
                AIConfig.setBaseUrlForProvider(this, selectedProvider, baseUrlInput.getText().toString().trim());
                String cm = customModelInput.getText().toString().trim();
                AIConfig.setModelForProvider(this, selectedProvider, !cm.isEmpty() ? cm : selectedModel);
                selectedProvider = pid;
                loadingFields = true;
                apiKeyInput.setText(AIConfig.getKeyForProvider(this, pid));
                baseUrlInput.setText(AIConfig.getBaseUrlForProvider(this, pid));
                selectedModel = AIConfig.getModelForProvider(this, pid);
                customModelInput.setText("");
                loadingFields = false;
                liveModels = AIConfig.getCachedModels(this, pid);
                renderProviders();
                renderModels();
                fetchLiveModelsAsync();
            });
            AnimationHelper.attachPressScale(tv);
            providerChipRow.addView(tv);
        }
    }

    private void fetchLiveModelsAsync() {
        final String prov = selectedProvider;
        if (AIConfig.PROVIDER_CLAUDE.equals(prov)) return;
        final String key = apiKeyInput != null ? apiKeyInput.getText().toString().trim() : "";
        final String base = baseUrlInput != null ? baseUrlInput.getText().toString().trim() : "";
        if (key.isEmpty() && !AIConfig.PROVIDER_OPENROUTER.equals(prov)) return;
        if (btnFetchLiveModels != null) btnFetchLiveModels.setText("Memuat...");
        if (tvModelCount != null) tvModelCount.setText("Mengambil daftar model...");
        new Thread(() -> {
            List<String> fetched = new WorkerAI(this).fetchAvailableModels(prov, key, base);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (btnFetchLiveModels != null) btnFetchLiveModels.setText("Muat");
                if (!prov.equals(selectedProvider)) return;
                if (fetched != null && !fetched.isEmpty()) {
                    liveModels = fetched;
                    AIConfig.saveCachedModels(this, prov, fetched);
                    renderModels();
                    Toast.makeText(this, "Semua " + fetched.size() + " model berhasil dimuat", Toast.LENGTH_SHORT).show();
                } else {
                    renderModels();
                }
            });
        }).start();
    }

    private void renderModels() {
        if (apiKeySection != null) apiKeySection.setVisibility(View.VISIBLE);
        if (modelFilterBar != null) modelFilterBar.setVisibility(View.VISIBLE);
        if (btnFetchLiveModels != null) btnFetchLiveModels.setVisibility(View.VISIBLE);

        boolean hasKey = !AIConfig.getKeyForProvider(this, selectedProvider).trim().isEmpty();
        tvDetectedProvider.setText(selectedProvider.toUpperCase() + (hasKey ? " · Kunci tersimpan" : " · Belum ada kunci"));
        if (tvVaultHeroModel != null) tvVaultHeroModel.setText(AIConfig.getActiveModelLabel());
        if (tvVaultHeroSub != null) {
            String eff = AIConfig.getEffectiveProvider();
            tvVaultHeroSub.setText(eff.isEmpty() ? "Masukkan API key pribadi di bawah" : ("Provider aktif: " + eff.toUpperCase() + " · Terenkripsi lokal"));
        }
        if (tvVaultUsageChip != null) tvVaultUsageChip.setText(TokenUsageTracker.getCompactSummary(this));
        customBaseContainer.setVisibility(AIConfig.PROVIDER_CUSTOM.equals(selectedProvider) ? View.VISIBLE : View.GONE);
        customModelLayout.setVisibility(View.VISIBLE);

        List<String> source = new ArrayList<>();
        if (!liveModels.isEmpty()) {
            source.addAll(liveModels);
        } else if (AIConfig.PROVIDER_CUSTOM.equals(selectedProvider)) {
            String savedCustomModel = AIConfig.getModelForProvider(this, AIConfig.PROVIDER_CUSTOM);
            String savedCustomKey = AIConfig.getKeyForProvider(this, AIConfig.PROVIDER_CUSTOM);
            if (!savedCustomKey.isEmpty() && !savedCustomModel.isEmpty() && !savedCustomModel.equals("openrouter/free")) {
                source.add(savedCustomModel);
            }
        } else {
            source.addAll(Arrays.asList(AIConfig.getModelsForProvider(selectedProvider)));
        }
        String query = modelSearchInput != null ? modelSearchInput.getText().toString().trim().toLowerCase() : "";

        List<String> filtered = new ArrayList<>();
        for (String m : source) {
            String low = m.toLowerCase();
            if (!query.isEmpty() && !low.contains(query)) continue;
            boolean looksFree = low.endsWith(":free") || low.equals("openrouter/free") || AIConfig.PROVIDER_GROQ.equals(selectedProvider);
            if (filterFreeOnly && !looksFree) continue;
            filtered.add(m);
        }

        if (modelAdapter != null) {
            modelAdapter.submitList(filtered, selectedModel, AIConfig.PROVIDER_GROQ.equals(selectedProvider));
        }
        if (tvModelCount != null) {
            String suffix = filterFreeOnly ? " model gratis" : " model";
            tvModelCount.setText("Menampilkan " + filtered.size() + " dari " + source.size() + suffix);
        }
        if (tvModelEmpty != null && modelRecyclerView != null) {
            boolean isEmpty = filtered.isEmpty();
            if (isEmpty && AIConfig.PROVIDER_CUSTOM.equals(selectedProvider)) {
                tvModelEmpty.setText("Belum ada model Custom. Isi Base URL & API Key di tab Koneksi lalu ketuk Muat, atau ketik ID model manual di bawah.");
            } else if (isEmpty) {
                tvModelEmpty.setText("Tidak ada model yang cocok.");
            }
            tvModelEmpty.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
            modelRecyclerView.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
        }
    }

    private void renderPromptPresets() {
        if (promptPresetRow == null) return;
        promptPresetRow.removeAllViews();
        String[] labels = {"Standar", "Ringkas", "Koding", "Santai"};
        String[] prompts = {
            "",
            "Jawab singkat, langsung ke intinya, gunakan poin bila perlu, tanpa basa-basi.",
            "Fokus pada jawaban teknis yang presisi, kode bersih siap pakai, dan langkah debugging konkret.",
            "Gunakan gaya obrolan akrab, santai, tetap jujur dan jelas seperti teman ngoding."
        };
        float d = getResources().getDisplayMetrics().density;
        String current = systemPromptInput != null ? systemPromptInput.getText().toString().trim() : "";
        for (int i = 0; i < labels.length; i++) {
            final String val = prompts[i];
            boolean sel = current.equals(val);
            TextView chip = new TextView(this);
            chip.setText(labels[i]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            chip.setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
            chip.setPadding(Math.round(14 * d), Math.round(8 * d), Math.round(14 * d), Math.round(8 * d));
            chip.setBackgroundResource(sel ? R.drawable.active_pill_bg : R.drawable.badge_bg);
            chip.setTextColor(ContextCompat.getColor(this, sel ? R.color.bg : R.color.text_secondary));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(Math.round(8 * d));
            chip.setLayoutParams(lp);
            AnimationHelper.attachPressScale(chip);
            chip.setOnClickListener(v -> {
                if (systemPromptInput != null) systemPromptInput.setText(val);
                renderPromptPresets();
            });
            promptPresetRow.addView(chip);
        }
    }

    private void openProviderKeyPage() {
        String url;
        if (AIConfig.PROVIDER_GEMINI.equals(selectedProvider)) url = "https://aistudio.google.com/apikey";
        else if (AIConfig.PROVIDER_GROQ.equals(selectedProvider)) url = "https://console.groq.com/keys";
        else if (AIConfig.PROVIDER_OPENROUTER.equals(selectedProvider)) url = "https://openrouter.ai/keys";
        else if (AIConfig.PROVIDER_OPENAI.equals(selectedProvider)) url = "https://platform.openai.com/api-keys";
        else if (AIConfig.PROVIDER_CLAUDE.equals(selectedProvider)) url = "https://console.anthropic.com/settings/keys";
        else if (AIConfig.PROVIDER_DEEPSEEK.equals(selectedProvider)) url = "https://platform.deepseek.com/api_keys";
        else url = "https://aistudio.google.com/apikey";
        try {
            startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, "Buka di browser: " + url, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onDestroy() {
        debounceHandler.removeCallbacksAndMessages(null);
        saveExecutor.shutdown();
        super.onDestroy();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }
}
