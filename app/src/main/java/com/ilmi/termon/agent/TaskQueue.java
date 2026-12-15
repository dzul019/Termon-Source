package com.ilmi.termon.agent;
import com.ilmi.termon.model.Event;

import com.ilmi.termon.Logger;
import com.ilmi.termon.model.Task;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

public class TaskQueue {

    private static TaskQueue instance;
    private final PriorityBlockingQueue<Task> queue = new PriorityBlockingQueue<>(32, (a, b) -> {
        if (a.priority == b.priority) {
            return Long.compare(a.createdAt, b.createdAt);
        }
        return b.priority.ordinal() - a.priority.ordinal();
    });
    private final Map<String, Task> allTasks = new ConcurrentHashMap<>();
    private File queueDir;
    private static final String QUEUE_FILE = "tasks.json";
    private final AtomicBoolean processing = new AtomicBoolean(false);
    private Task currentTask = null;
    private volatile boolean running = false;

    public static TaskQueue getInstance() {
        if (instance == null) {
            instance = new TaskQueue();
        }
        return instance;
    }

    public void init(android.content.Context context) {
        queueDir = new File(context.getFilesDir(), "agent_queue");
        if (!queueDir.exists()) {
            queueDir.mkdirs();
        }
        load();
        running = true;
        startProcessing();
    }

    public Task enqueue(String goal, Task.Priority priority) {
        String id = UUID.randomUUID().toString().substring(0, 8);
        Task task = new Task(id, goal, priority);
        queue.add(task);
        allTasks.put(id, task);
        save();
        Logger.add("[TaskQueue] Enqueued: " + id + " [" + priority + "] " + goal);
        EventBus.getInstance().publish(
            new Event("task_" + id, Event.Type.TASK_STARTED)
                .put("goal", goal)
                .put("priority", priority.name())
        );
        return task;
    }

    public Task enqueue(String goal) {
        return enqueue(goal, Task.Priority.NORMAL);
    }

    public Task enqueueHigh(String goal) {
        return enqueue(goal, Task.Priority.HIGH);
    }

    public Task enqueueCritical(String goal) {
        return enqueue(goal, Task.Priority.CRITICAL);
    }

    public Task peek() {
        return queue.peek();
    }

    public Task poll() {
        return queue.poll();
    }

    public Task getById(String id) {
        return allTasks.get(id);
    }

    public List<Task> getAll() {
        return new ArrayList<>(allTasks.values());
    }

    public List<Task> getPending() {
        List<Task> result = new ArrayList<>();
        for (Task t : allTasks.values()) {
            if (t.status == Task.Status.PENDING) result.add(t);
        }
        return result;
    }

    public List<Task> getRunning() {
        List<Task> result = new ArrayList<>();
        for (Task t : allTasks.values()) {
            if (t.status == Task.Status.RUNNING) result.add(t);
        }
        return result;
    }

    public List<Task> getCompleted() {
        List<Task> result = new ArrayList<>();
        for (Task t : allTasks.values()) {
            if (t.status == Task.Status.COMPLETED) result.add(t);
        }
        return result;
    }

    public List<Task> getFailed() {
        List<Task> result = new ArrayList<>();
        for (Task t : allTasks.values()) {
            if (t.status == Task.Status.FAILED) result.add(t);
        }
        return result;
    }

    public void complete(String taskId, String result) {
        Task task = allTasks.get(taskId);
        if (task != null) {
            task.complete(result);
            Logger.add("[TaskQueue] Completed: " + taskId);
            EventBus.getInstance().publish(
                new Event("task_done_" + taskId, Event.Type.TASK_COMPLETED)
                    .put("id", taskId)
                    .put("result", result)
            );
            save();
        }
    }

    public void fail(String taskId, String error) {
        Task task = allTasks.get(taskId);
        if (task != null) {
            task.fail(error);
            Logger.add("[TaskQueue] Failed: " + taskId + " - " + error);
            EventBus.getInstance().publish(
                new Event("task_fail_" + taskId, Event.Type.TASK_FAILED)
                    .put("id", taskId)
                    .put("error", error)
            );
            save();
        }
    }

    public void cancel(String taskId) {
        Task task = allTasks.get(taskId);
        if (task != null) {
            task.cancel();
            queue.remove(task);
            Logger.add("[TaskQueue] Cancelled: " + taskId);
            EventBus.getInstance().publish(
                new Event("task_cancel_" + taskId, Event.Type.TASK_CANCELLED).put("id", taskId)
            );
            save();
        }
    }

    public void pause(String taskId) {
        Task task = allTasks.get(taskId);
        if (task != null) {
            task.pause();
            queue.remove(task);
            Logger.add("[TaskQueue] Paused: " + taskId);
            EventBus.getInstance().publish(
                new Event("task_pause_" + taskId, Event.Type.TASK_PAUSED).put("id", taskId)
            );
            save();
        }
    }

    public void resume(String taskId) {
        Task task = allTasks.get(taskId);
        if (task != null) {
            task.resume();
            queue.add(task);
            Logger.add("[TaskQueue] Resumed: " + taskId);
            save();
        }
    }

    public void retry(String taskId) {
        Task task = allTasks.get(taskId);
        if (task != null && task.canRetry()) {
            task.incrementRetry();
            queue.add(task);
            Logger.add("[TaskQueue] Retry: " + taskId + " (attempt " + task.retries + ")");
            save();
        }
    }

    public void clear() {
        queue.clear();
        allTasks.clear();
        save();
    }

    public void clearCompleted() {
        List<String> toRemove = new ArrayList<>();
        for (Map.Entry<String, Task> entry : allTasks.entrySet()) {
            if (entry.getValue().isTerminal()) {
                toRemove.add(entry.getKey());
            }
        }
        for (String id : toRemove) {
            allTasks.remove(id);
        }
        save();
    }

    public int size() {
        return queue.size();
    }

    public int totalSize() {
        return allTasks.size();
    }

    public Task getCurrentTask() {
        return currentTask;
    }

    public boolean isProcessing() {
        return processing.get();
    }

    public void stop() {
        running = false;
    }

    private void startProcessing() {
        new Thread(() -> {
            while (running) {
                try {
                    Task task = queue.poll();
                    if (task != null) {
                        currentTask = task;
                        task.start();
                        processing.set(true);
                        Logger.add("[TaskQueue] Processing: " + task.id + " - " + task.goal);

                        Thread.sleep(100);

                        processing.set(false);
                        currentTask = null;
                    } else {
                        Thread.sleep(1000);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    Logger.add("[TaskQueue] Processing error: " + e.getMessage());
                    processing.set(false);
                }
            }
        }, "TaskQueueProcessor").start();
    }

    private void save() {
        if (queueDir == null) return;
        try {
            File file = new File(queueDir, QUEUE_FILE);
            JSONArray array = new JSONArray();
            for (Task t : allTasks.values()) {
                array.put(new JSONObject(t.toJson()));
            }
            FileWriter writer = new FileWriter(file);
            writer.write(array.toString(2));
            writer.close();
        } catch (Exception e) {
            Logger.add("[TaskQueue] Save error: " + e.getMessage());
        }
    }

    private void load() {
        if (queueDir == null) return;
        try {
            File file = new File(queueDir, QUEUE_FILE);
            if (!file.exists()) return;
            BufferedReader reader = new BufferedReader(new FileReader(file));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            reader.close();
            JSONArray array = new JSONArray(sb.toString());
            for (int i = 0; i < array.length(); i++) {
                Task t = Task.fromJson(array.getJSONObject(i).toString());
                if (t != null && !t.isTerminal()) {
                    t.status = Task.Status.PENDING;
                    allTasks.put(t.id, t);
                    queue.add(t);
                }
            }
            Logger.add("[TaskQueue] Loaded " + queue.size() + " pending tasks");
        } catch (Exception e) {
            Logger.add("[TaskQueue] Load error: " + e.getMessage());
        }
    }

    public void reset() {
        running = false;
        queue.clear();
        allTasks.clear();
        currentTask = null;
        processing.set(false);
        if (queueDir != null) {
            File file = new File(queueDir, QUEUE_FILE);
            if (file.exists()) file.delete();
        }
    }
}
