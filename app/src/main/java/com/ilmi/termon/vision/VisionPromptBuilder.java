package com.ilmi.termon.vision;

public class VisionPromptBuilder {

    private static final int MAX_UI_ELEMENTS = 20;
    private static final int MAX_TEXT_LINES = 15;

    public static String buildVisionPrompt(String goal, String uiHierarchy, String visibleText, String focusedApp, int[] screenSize) {
        return buildVisionPrompt(goal, uiHierarchy, visibleText, focusedApp, screenSize, "", "first_step");
    }

    public static String buildVisionPrompt(String goal, String uiHierarchy, String visibleText, String focusedApp, int[] screenSize, String prevAction, String verifyStatus) {
        StringBuilder sb = new StringBuilder();
        int sw = (screenSize != null && screenSize.length >= 2) ? screenSize[0] : 1080;
        int sh = (screenSize != null && screenSize.length >= 2) ? screenSize[1] : 2400;
        String safeGoal = goal != null ? goal : "";
        String safeApp = focusedApp != null ? focusedApp : "";
        String safeUi = uiHierarchy != null ? uiHierarchy : "";
        String safeTxt = visibleText != null ? visibleText : "";

        sb.append("SCREEN ANALYSIS TASK\n");
        sb.append("Goal: ").append(safeGoal).append("\n");
        if (prevAction != null && !prevAction.isEmpty()) {
            sb.append("PrevAction: ").append(prevAction).append(" | Status: ").append(verifyStatus != null ? verifyStatus : "unknown").append("\n");
        }
        sb.append("SCREEN: ").append(sw).append("x").append(sh).append("\n");
        sb.append("FOCUSED APP: ").append(safeApp).append("\n\n");

        sb.append("INDEXED UI ELEMENTS:\n");
        String[] uiLines = safeUi.split("\\r?\\n");
        int uiCount = 0;
        for (String line : uiLines) {
            if (uiCount >= 32) break;
            String tr = line.trim();
            if (!tr.isEmpty()) {
                uiCount++;
                sb.append("[").append(uiCount).append("] ").append(tr).append("\n");
            }
        }

        sb.append("\nVISIBLE TEXT:\n");
        String[] textLines = safeTxt.split("\\r?\\n");
        int textCount = 0;
        for (String line : textLines) {
            if (textCount >= MAX_TEXT_LINES) break;
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                sb.append(trimmed).append("\n");
                textCount++;
            }
        }

        sb.append("\nRESPONSE FORMAT:\n");
        sb.append("Return ONLY one JSON object:\n");
        sb.append("{\"verify\":\"prev_ok|prev_failed|first_step\",\"action\":\"tap|type|swipe|back|home|wait|done\",\"element_id\":1,\"x\":0,\"y\":0,\"x1\":0,\"y1\":0,\"x2\":0,\"y2\":0,\"duration\":300,\"text\":\"\",\"expect\":\"expected change\",\"reason\":\"short\"}\n");
        sb.append("Rules: Use exact coordinates from INDEXED UI ELEMENTS. For swipe provide x1,y1,x2,y2,duration. Never tap Pay/Transfer/Delete unless explicitly requested. If prev_failed, pick a different element or scroll/back. If goal achieved, use action \"done\".\n");

        return sb.toString();
    }

    public static String buildQuickPrompt(String goal, String focusedApp) {
        StringBuilder sb = new StringBuilder();
        sb.append("TASK: ").append(goal).append("\n");
        sb.append("APP: ").append(focusedApp).append("\n");
        sb.append("What should I tap? Return JSON: {\"action\":\"tap\",\"x\":number,\"y\":number,\"reason\":\"text\"}");
        return sb.toString();
    }

    public static String buildAnalysisPrompt(String uiHierarchy, String visibleText, String focusedApp, int[] screenSize) {
        StringBuilder sb = new StringBuilder();

        sb.append("SCREEN ANALYSIS\n\n");

        int sw = (screenSize != null && screenSize.length >= 2) ? screenSize[0] : 1080;
        int sh = (screenSize != null && screenSize.length >= 2) ? screenSize[1] : 2400;
        sb.append("SCREEN: ").append(sw).append("x").append(sh).append("\n");
        sb.append("FOCUSED APP: ").append(focusedApp != null ? focusedApp : "").append("\n\n");

        sb.append("UI ELEMENTS:\n");
        String[] uiLines = (uiHierarchy != null ? uiHierarchy : "").split("\\r?\\n");
        int uiCount = 0;
        for (String line : uiLines) {
            if (uiCount >= MAX_UI_ELEMENTS) break;
            if (!line.trim().isEmpty()) {
                sb.append(line.trim()).append("\n");
                uiCount++;
            }
        }

        sb.append("\nVISIBLE TEXT:\n");
        String[] textLines = (visibleText != null ? visibleText : "").split("\\r?\\n");
        int textCount = 0;
        for (String line : textLines) {
            if (textCount >= MAX_TEXT_LINES) break;
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                sb.append(trimmed).append("\n");
                textCount++;
            }
        }

        sb.append("\nDescribe what you see on this screen. What app is open? What UI elements are visible? What text is shown? Keep it concise.");

        return sb.toString();
    }
}
