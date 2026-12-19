package com.ilmi.termon.action;

import android.content.ClipData;
import android.content.Context;
import com.ilmi.termon.Logger;

public class ClipboardManager {

    private static ClipboardManager instance;
    private Context appContext;

    public static ClipboardManager getInstance() {
        if (instance == null) {
            instance = new ClipboardManager();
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

    public void copyText(String text) {
        if (text == null || text.isEmpty()) return;
        Context ctx = resolveContext();
        if (ctx == null) return;
        android.content.ClipboardManager clipboard = (android.content.ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        ClipData clip = ClipData.newPlainText("Termon", text);
        clipboard.setPrimaryClip(clip);
        Logger.add("[ClipboardManager] Text copied (" + text.length() + " chars)");
    }

    public String pasteText() {
        Context ctx = resolveContext();
        if (ctx == null) return "";
        android.content.ClipboardManager clipboard = (android.content.ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return "";
        ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return "";
        CharSequence text = clip.getItemAt(0).getText();
        return text != null ? text.toString() : "";
    }

    public boolean hasClipboardText() {
        Context ctx = resolveContext();
        if (ctx == null) return false;
        android.content.ClipboardManager clipboard = (android.content.ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return false;
        ClipData clip = clipboard.getPrimaryClip();
        return clip != null && clip.getItemCount() > 0;
    }

    public void clearClipboard() {
        Context ctx = resolveContext();
        if (ctx == null) return;
        android.content.ClipboardManager clipboard = (android.content.ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        ClipData clip = ClipData.newPlainText("", "");
        clipboard.setPrimaryClip(clip);
        Logger.add("[ClipboardManager] Clipboard cleared");
    }

    public void copyUri(String uri) {
        if (uri == null || uri.isEmpty()) return;
        Context ctx = resolveContext();
        if (ctx == null) return;
        android.content.ClipboardManager clipboard = (android.content.ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        ClipData clip = ClipData.newRawUri("Termon", android.net.Uri.parse(uri));
        clipboard.setPrimaryClip(clip);
        Logger.add("[ClipboardManager] URI copied");
    }

    public String getClipboardType() {
        Context ctx = resolveContext();
        if (ctx == null) return "none";
        android.content.ClipboardManager clipboard = (android.content.ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return "none";
        ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return "none";
        String description = clip.getDescription().toString();
        if (description.contains("text")) return "text";
        if (description.contains("uri")) return "uri";
        if (description.contains("intent")) return "intent";
        return "unknown";
    }
}
