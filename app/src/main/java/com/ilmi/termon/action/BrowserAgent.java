package com.ilmi.termon.action;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import com.ilmi.termon.Logger;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.vision.ScreenCapture;
import com.ilmi.termon.vision.VisionAgent;

public class BrowserAgent {

    private static BrowserAgent instance;
    private Context appContext;
    private String currentUrl = "";
    private boolean isBrowserOpen = false;
    private static final String DEFAULT_BROWSER = "com.android.chrome";

    public static BrowserAgent getInstance() {
        if (instance == null) {
            instance = new BrowserAgent();
        }
        return instance;
    }

    public void init(Context context) {
        if (context != null) {
            this.appContext = context.getApplicationContext();
        }
    }

    private Context resolveContext() {
        if (appContext != null) return appContext;
        return com.ilmi.termon.App.getAppContext();
    }

    public boolean openUrl(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        Context ctx = resolveContext();
        if (ctx == null) return false;
        try {
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                url = "https://" + url;
            }
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            currentUrl = url;
            isBrowserOpen = true;
            Logger.add("[BrowserAgent] Opened: " + url);
            return true;
        } catch (Exception e) {
            Logger.add("[BrowserAgent] Open error: " + e.getMessage());
            return false;
        }
    }

    public String extractPageText() {
        if (!isBrowserOpen) return "Error: No browser open";

        try {
            Thread.sleep(2000);
            String hierarchy = ScreenCapture.getUIHierarchy();
            String text = ScreenCapture.getVisibleText();

            StringBuilder sb = new StringBuilder();
            sb.append("URL: ").append(currentUrl).append("\n\n");
            sb.append("Page Text:\n").append(text).append("\n\n");
            sb.append("UI Elements:\n").append(hierarchy);
            return sb.toString();
        } catch (Exception e) {
            return "Error extracting text: " + e.getMessage();
        }
    }

    public boolean clickByText(String text) {
        if (!isBrowserOpen) return false;
        Context ctx = resolveContext();
        if (ctx == null) return false;

        try {
            String hierarchy = ScreenCapture.getUIHierarchy();
            if (hierarchy.contains(text)) {
                VisionAgent agent = VisionAgent.getInstance();
                agent.executeGoal(ctx, "Tap on element with text: " + text);
                return true;
            }
            return false;
        } catch (Exception e) {
            Logger.add("[BrowserAgent] Click error: " + e.getMessage());
            return false;
        }
    }

    public boolean fillForm(String fieldName, String value) {
        if (!isBrowserOpen) return false;
        Context ctx = resolveContext();
        if (ctx == null) return false;

        try {
            VisionAgent agent = VisionAgent.getInstance();
            agent.executeGoal(ctx, "Tap on input field labeled: " + fieldName);
            Thread.sleep(500);
            if (value != null && !value.isEmpty()) {
                ActionExecutor.injectText(value);
            }
            Logger.add("[BrowserAgent] Filled " + fieldName + " (" + (value != null ? value.length() : 0) + " chars)");
            return true;
        } catch (Exception e) {
            Logger.add("[BrowserAgent] Fill form error: " + e.getMessage());
            return false;
        }
    }

    public boolean submitForm() {
        if (!isBrowserOpen) return false;
        Context ctx = resolveContext();
        if (ctx == null) return false;

        try {
            VisionAgent agent = VisionAgent.getInstance();
            agent.executeGoal(ctx, "Tap the submit button");
            return true;
        } catch (Exception e) {
            Logger.add("[BrowserAgent] Submit error: " + e.getMessage());
            return false;
        }
    }

    public boolean scrollPage(boolean down) {
        if (!isBrowserOpen) return false;

        try {
            int[] size = ScreenCapture.getScreenSize();
            int centerX = size[0] / 2;
            int startY = down ? (int)(size[1] * 0.7) : (int)(size[1] * 0.3);
            int endY = down ? (int)(size[1] * 0.3) : (int)(size[1] * 0.7);
            ActionExecutor.injectSwipe(centerX, startY, centerX, endY, 300);
            Logger.add("[BrowserAgent] Scrolled " + (down ? "down" : "up"));
            return true;
        } catch (Exception e) {
            Logger.add("[BrowserAgent] Scroll error: " + e.getMessage());
            return false;
        }
    }

    public boolean goBack() {
        if (!isBrowserOpen) return false;
        try {
            ActionExecutor.injectKey(4);
            Logger.add("[BrowserAgent] Back pressed");
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public boolean goForward() {
        if (!isBrowserOpen) return false;
        Context ctx = resolveContext();
        if (ctx == null) return false;
        try {
            VisionAgent agent = VisionAgent.getInstance();
            agent.executeGoal(ctx, "Tap the forward button in browser");
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public boolean refresh() {
        if (!isBrowserOpen) return false;
        Context ctx = resolveContext();
        if (ctx == null) return false;
        try {
            VisionAgent agent = VisionAgent.getInstance();
            agent.executeGoal(ctx, "Tap the refresh button in browser");
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public void close() {
        if (!isBrowserOpen) return;
        try {
            ActionExecutor.injectKey(3);
            isBrowserOpen = false;
            currentUrl = "";
            Logger.add("[BrowserAgent] Browser closed");
        } catch (Exception e) {
            Logger.add("[BrowserAgent] Close error: " + e.getMessage());
        }
    }

    public String getCurrentUrl() {
        return currentUrl;
    }

    public boolean isBrowserOpen() {
        return isBrowserOpen;
    }

    public void reset() {
        isBrowserOpen = false;
        currentUrl = "";
    }
}
