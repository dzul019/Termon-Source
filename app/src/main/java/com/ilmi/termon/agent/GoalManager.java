package com.ilmi.termon.agent;

import android.content.Context;
import com.ilmi.termon.Logger;
import com.ilmi.termon.model.Goal;
import com.ilmi.termon.model.SubTask;
import com.ilmi.termon.storage.EventLogger;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class GoalManager {

    private static GoalManager instance;
    private Context appContext;
    private ConcurrentHashMap<String, Goal> goals = new ConcurrentHashMap<>();
    private ConcurrentHashMap<String, List<SubTask>> goalTasks = new ConcurrentHashMap<>();
    private List<GoalListener> listeners = new ArrayList<>();
    private int maxActiveGoals = 5;
    private int completedCount = 0;
    private int failedCount = 0;

    public interface GoalListener {
        void onGoalCreated(Goal goal);
        void onGoalUpdated(Goal goal);
        void onGoalCompleted(Goal goal);
        void onGoalFailed(Goal goal);
        void onGoalPaused(Goal goal);
    }

    public static GoalManager getInstance() {
        if (instance == null) {
            instance = new GoalManager();
        }
        return instance;
    }

    public void init(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public void addListener(GoalListener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(GoalListener listener) {
        listeners.remove(listener);
    }

    public Goal createGoal(String title, String description, Goal.Priority priority, Goal.Category category) {
        String id = "goal_" + System.currentTimeMillis();
        Goal goal = new Goal(id, title, description);
        goal.priority = priority;
        goal.category = category;
        goals.put(id, goal);
        goalTasks.put(id, new ArrayList<>());

        for (GoalListener listener : listeners) {
            listener.onGoalCreated(goal);
        }

        EventLogger.getInstance(appContext).logEvent("GOAL_CREATED", "GoalManager", title, goal.toJson(), 2, true);
        Logger.add("[GoalManager] Created goal: " + title);
        return goal;
    }

    public Goal createGoal(String title, String description) {
        return createGoal(title, description, Goal.Priority.MEDIUM, Goal.Category.TASK);
    }

    public boolean addSubTask(String goalId, SubTask subTask) {
        Goal goal = goals.get(goalId);
        if (goal == null) return false;

        List<SubTask> tasks = goalTasks.get(goalId);
        if (tasks == null) {
            tasks = new ArrayList<>();
            goalTasks.put(goalId, tasks);
        }

        subTask.setOrder(tasks.size());
        tasks.add(subTask);
        goal.addSubTask(subTask.id);

        EventLogger.getInstance(appContext).logEvent("SUBTASK_ADDED", "GoalManager", subTask.title, subTask.toJson(), 1, false);
        return true;
    }

    public SubTask getNextSubTask(String goalId) {
        List<SubTask> tasks = goalTasks.get(goalId);
        if (tasks == null) return null;

        for (SubTask task : tasks) {
            if (task.isReady()) {
                if (task.dependsOn == null || isSubTaskCompleted(goalId, task.dependsOn)) {
                    return task;
                }
            }
        }
        return null;
    }

    public boolean isSubTaskCompleted(String goalId, String subTaskId) {
        List<SubTask> tasks = goalTasks.get(goalId);
        if (tasks == null) return false;
        for (SubTask task : tasks) {
            if (task.id.equals(subTaskId) && task.status == SubTask.Status.COMPLETED) {
                return true;
            }
        }
        return false;
    }

    public void completeSubTask(String goalId, String subTaskId, String result) {
        List<SubTask> tasks = goalTasks.get(goalId);
        if (tasks == null) return;

        for (SubTask task : tasks) {
            if (task.id.equals(subTaskId)) {
                task.complete(result);
                updateGoalProgress(goalId);
                break;
            }
        }
    }

    public void failSubTask(String goalId, String subTaskId, String error) {
        List<SubTask> tasks = goalTasks.get(goalId);
        if (tasks == null) return;

        for (SubTask task : tasks) {
            if (task.id.equals(subTaskId)) {
                task.fail(error);
                updateGoalProgress(goalId);
                break;
            }
        }
    }

    private void updateGoalProgress(String goalId) {
        Goal goal = goals.get(goalId);
        if (goal == null) return;

        List<SubTask> tasks = goalTasks.get(goalId);
        if (tasks == null || tasks.isEmpty()) return;

        int completed = 0;
        int failed = 0;
        for (SubTask task : tasks) {
            if (task.status == SubTask.Status.COMPLETED) completed++;
            if (task.status == SubTask.Status.FAILED) failed++;
        }

        double progress = (completed * 100.0) / tasks.size();
        goal.updateProgress(progress);

        if (goal.status == Goal.Status.COMPLETED) {
            completedCount++;
            for (GoalListener listener : listeners) {
                listener.onGoalCompleted(goal);
            }
            EventLogger.getInstance(appContext).logEvent("GOAL_COMPLETED", "GoalManager", goal.title, goal.toJson(), 3, true);
            Logger.add("[GoalManager] Goal completed: " + goal.title);
        } else if (failed == tasks.size()) {
            goal.markFailed("All subtasks failed");
            failedCount++;
            for (GoalListener listener : listeners) {
                listener.onGoalFailed(goal);
            }
            EventLogger.getInstance(appContext).logEvent("GOAL_FAILED", "GoalManager", goal.title, goal.toJson(), 3, true);
        } else {
            for (GoalListener listener : listeners) {
                listener.onGoalUpdated(goal);
            }
        }
    }

    public Goal getGoal(String id) {
        return goals.get(id);
    }

    public List<Goal> getActiveGoals() {
        List<Goal> active = new ArrayList<>();
        for (Goal goal : goals.values()) {
            if (goal.status == Goal.Status.ACTIVE) {
                active.add(goal);
            }
        }
        return active;
    }

    public List<Goal> getCompletedGoals() {
        List<Goal> completed = new ArrayList<>();
        for (Goal goal : goals.values()) {
            if (goal.status == Goal.Status.COMPLETED) {
                completed.add(goal);
            }
        }
        return completed;
    }

    public List<Goal> getGoalsByCategory(Goal.Category category) {
        List<Goal> result = new ArrayList<>();
        for (Goal goal : goals.values()) {
            if (goal.category == category) {
                result.add(goal);
            }
        }
        return result;
    }

    public List<SubTask> getSubTasks(String goalId) {
        return goalTasks.getOrDefault(goalId, new ArrayList<>());
    }

    public boolean canCreateGoal() {
        return getActiveGoals().size() < maxActiveGoals;
    }

    public void pauseGoal(String goalId) {
        Goal goal = goals.get(goalId);
        if (goal != null) {
            goal.pause();
            for (GoalListener listener : listeners) {
                listener.onGoalPaused(goal);
            }
        }
    }

    public void resumeGoal(String goalId) {
        Goal goal = goals.get(goalId);
        if (goal != null) {
            goal.resume();
            for (GoalListener listener : listeners) {
                listener.onGoalUpdated(goal);
            }
        }
    }

    public void cancelGoal(String goalId) {
        goals.remove(goalId);
        goalTasks.remove(goalId);
        Logger.add("[GoalManager] Cancelled goal: " + goalId);
    }

    public void archiveCompletedGoals() {
        List<String> toArchive = new ArrayList<>();
        for (Goal goal : goals.values()) {
            if (goal.status == Goal.Status.COMPLETED) {
                toArchive.add(goal.id);
            }
        }
        for (String id : toArchive) {
            goals.get(id).archive();
        }
    }

    public void cleanupExpiredGoals() {
        List<String> toRemove = new ArrayList<>();
        for (Goal goal : goals.values()) {
            if (goal.isExpired() && goal.status == Goal.Status.ACTIVE) {
                goal.markFailed("Expired");
                toRemove.add(goal.id);
            }
        }
        for (String id : toRemove) {
            goals.remove(id);
            goalTasks.remove(id);
        }
    }

    public int getActiveGoalCount() {
        return getActiveGoals().size();
    }

    public int getCompletedCount() {
        return completedCount;
    }

    public int getFailedCount() {
        return failedCount;
    }

    public String getStats() {
        StringBuilder sb = new StringBuilder();
        sb.append("=== Goal Manager Stats ===\n\n");
        sb.append("Total Goals: ").append(goals.size()).append("\n");
        sb.append("Active: ").append(getActiveGoalCount()).append("\n");
        sb.append("Completed: ").append(completedCount).append("\n");
        sb.append("Failed: ").append(failedCount).append("\n");
        sb.append("Max Active: ").append(maxActiveGoals).append("\n");
        return sb.toString();
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            JSONArray goalsArray = new JSONArray();
            for (Goal goal : goals.values()) {
                goalsArray.put(goal.toJson());
            }
            obj.put("goals", goalsArray);
            obj.put("activeCount", getActiveGoalCount());
            obj.put("completedCount", completedCount);
            obj.put("failedCount", failedCount);
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public void setMaxActiveGoals(int max) {
        this.maxActiveGoals = Math.max(1, max);
    }
}
