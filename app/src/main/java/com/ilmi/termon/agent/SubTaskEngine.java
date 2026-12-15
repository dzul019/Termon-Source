package com.ilmi.termon.agent;

import com.ilmi.termon.Logger;
import com.ilmi.termon.model.Goal;
import com.ilmi.termon.model.SubTask;
import com.ilmi.termon.action.ActionExecutor;
import com.ilmi.termon.model.Action;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public class SubTaskEngine {

    private static SubTaskEngine instance;
    private ExecutorService executor;
    private Map<String, Future<?>> runningTasks = new HashMap<>();
    private List<SubTaskListener> listeners = new ArrayList<>();
    private boolean isRunning = false;

    public interface SubTaskListener {
        void onTaskStarted(SubTask task);
        void onTaskCompleted(SubTask task, String result);
        void onTaskFailed(SubTask task, String error);
        void onTaskBlocked(SubTask task, String reason);
    }

    public static SubTaskEngine getInstance() {
        if (instance == null) {
            instance = new SubTaskEngine();
        }
        return instance;
    }

    public SubTaskEngine() {
        executor = Executors.newCachedThreadPool();
    }

    public void addListener(SubTaskListener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(SubTaskListener listener) {
        listeners.remove(listener);
    }

    public void executeSubTask(final String goalId, final SubTask subTask) {
        if (isRunning) {
            Logger.add("[SubTaskEngine] Already executing, queuing: " + subTask.title);
        }

        Future<?> future = executor.submit(new Runnable() {
            @Override
            public void run() {
                try {
                    isRunning = true;
                    subTask.start();

                    for (SubTaskListener listener : listeners) {
                        listener.onTaskStarted(subTask);
                    }

                    Logger.add("[SubTaskEngine] Executing: " + subTask.title + " (" + subTask.type + ")");

                    String result = executeTaskType(subTask);

                    if (result != null) {
                        subTask.complete(result);
                        for (SubTaskListener listener : listeners) {
                            listener.onTaskCompleted(subTask, result);
                        }
                        GoalManager.getInstance().completeSubTask(goalId, subTask.id, result);
                        Logger.add("[SubTaskEngine] Completed: " + subTask.title);
                    } else {
                        subTask.fail("Execution returned null");
                        for (SubTaskListener listener : listeners) {
                            listener.onTaskFailed(subTask, "Execution returned null");
                        }
                        GoalManager.getInstance().failSubTask(goalId, subTask.id, "Execution returned null");
                    }
                } catch (Exception e) {
                    subTask.fail(e.getMessage());
                    for (SubTaskListener listener : listeners) {
                        listener.onTaskFailed(subTask, e.getMessage());
                    }
                    GoalManager.getInstance().failSubTask(goalId, subTask.id, e.getMessage());
                    Logger.add("[SubTaskEngine] Error: " + e.getMessage());
                } finally {
                    isRunning = false;
                    runningTasks.remove(subTask.id);
                }
            }
        });

        runningTasks.put(subTask.id, future);
    }

    public String executeTaskType(SubTask subTask) {
        switch (subTask.type) {
            case TAP:
                return executeTap(subTask);
            case SWIPE:
                return executeSwipe(subTask);
            case KEY:
                return executeKey(subTask);
            case TEXT:
                return executeText(subTask);
            case SHELL:
                return executeShell(subTask);
            case FILE_OP:
                return executeFileOp(subTask);
            case APP_OP:
                return executeAppOp(subTask);
            case NAVIGATE:
                return executeNavigate(subTask);
            case WAIT:
                return executeWait(subTask);
            case ANALYZE:
                return executeAnalyze(subTask);
            case CUSTOM:
                return executeCustom(subTask);
            default:
                return "Unknown task type: " + subTask.type;
        }
    }

    private String executeTap(SubTask subTask) {
        int x = subTask.parameters.optInt("x", -1);
        int y = subTask.parameters.optInt("y", -1);
        if (x < 0 || y < 0) return "Invalid coordinates";
        Action action = new Action(subTask.id, Action.Type.TAP);
        action.putParam("x", x).putParam("y", y);
        return ActionExecutor.getInstance().execute(action);
    }

    private String executeSwipe(SubTask subTask) {
        int x1 = subTask.parameters.optInt("x1", -1);
        int y1 = subTask.parameters.optInt("y1", -1);
        int x2 = subTask.parameters.optInt("x2", -1);
        int y2 = subTask.parameters.optInt("y2", -1);
        int duration = subTask.parameters.optInt("duration", 300);
        if (x1 < 0 || y1 < 0 || x2 < 0 || y2 < 0) return "Invalid coordinates";
        Action action = new Action(subTask.id, Action.Type.SWIPE);
        action.putParam("x1", x1).putParam("y1", y1).putParam("x2", x2).putParam("y2", y2).putParam("duration", duration);
        return ActionExecutor.getInstance().execute(action);
    }

    private String executeKey(SubTask subTask) {
        int keycode = subTask.parameters.optInt("keycode", -1);
        if (keycode < 0) return "Invalid keycode";
        Action action = new Action(subTask.id, Action.Type.KEY);
        action.putParam("keycode", keycode);
        return ActionExecutor.getInstance().execute(action);
    }

    private String executeText(SubTask subTask) {
        String text = subTask.parameters.optString("text", "");
        if (text.isEmpty()) return "No text to type";
        Action action = new Action(subTask.id, Action.Type.TEXT);
        action.putParam("text", text);
        return ActionExecutor.getInstance().execute(action);
    }

    private String executeShell(SubTask subTask) {
        String cmd = subTask.parameters.optString("command", "");
        if (cmd.isEmpty()) return "No command";
        Action action = new Action(subTask.id, Action.Type.SHELL);
        action.putParam("content", cmd);
        return ActionExecutor.getInstance().execute(action);
    }

    private String executeFileOp(SubTask subTask) {
        String operation = subTask.parameters.optString("operation", "");
        String path = subTask.parameters.optString("path", "");
        String content = subTask.parameters.optString("content", "");
        if (path.isEmpty()) return "No path";
        if (operation.equals("read")) {
            Action action = new Action(subTask.id, Action.Type.FILE_READ);
            action.putParam("path", path);
            return ActionExecutor.getInstance().execute(action);
        } else if (operation.equals("write")) {
            Action action = new Action(subTask.id, Action.Type.FILE_WRITE);
            action.putParam("path", path).putParam("content", content);
            return ActionExecutor.getInstance().execute(action);
        }
        return "Unknown file operation: " + operation;
    }

    private String executeAppOp(SubTask subTask) {
        String operation = subTask.parameters.optString("operation", "");
        String pkg = subTask.parameters.optString("package", "");
        if (pkg.isEmpty()) return "No package";
        if (operation.equals("open")) {
            Action action = new Action(subTask.id, Action.Type.APP_OPEN);
            action.putParam("package", pkg);
            return ActionExecutor.getInstance().execute(action);
        }
        return "Unknown app operation: " + operation;
    }

    private String executeNavigate(SubTask subTask) {
        String target = subTask.parameters.optString("target", "");
        if (target.equals("back")) {
            Action action = new Action(subTask.id, Action.Type.BACK);
            return ActionExecutor.getInstance().execute(action);
        } else if (target.equals("home")) {
            Action action = new Action(subTask.id, Action.Type.HOME);
            return ActionExecutor.getInstance().execute(action);
        }
        return "Unknown navigation target: " + target;
    }

    private String executeWait(SubTask subTask) {
        int duration = subTask.parameters.optInt("duration", 1000);
        Action action = new Action(subTask.id, Action.Type.WAIT);
        action.putParam("duration", duration);
        return ActionExecutor.getInstance().execute(action);
    }

    private String executeAnalyze(SubTask subTask) {
        return "Analysis completed for: " + subTask.parameters.optString("target", "unknown");
    }

    private String executeCustom(SubTask subTask) {
        return "Custom task executed: " + subTask.title;
    }

    public void cancelTask(String taskId) {
        Future<?> future = runningTasks.get(taskId);
        if (future != null) {
            future.cancel(true);
            runningTasks.remove(taskId);
            Logger.add("[SubTaskEngine] Cancelled task: " + taskId);
        }
    }

    public void cancelAllTasks() {
        for (Map.Entry<String, Future<?>> entry : runningTasks.entrySet()) {
            entry.getValue().cancel(true);
        }
        runningTasks.clear();
        Logger.add("[SubTaskEngine] Cancelled all tasks");
    }

    public boolean isExecuting() {
        return isRunning;
    }

    public int getRunningTaskCount() {
        return runningTasks.size();
    }

    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
