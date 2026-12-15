package com.ilmi.termon.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.ilmi.termon.R;
import com.ilmi.termon.model.Task;

import java.util.ArrayList;
import java.util.List;

public class TaskAdapter extends RecyclerView.Adapter<TaskAdapter.TaskViewHolder> {

    private List<Task> tasks = new ArrayList<>();

    public List<Task> getTasks() {
        return tasks;
    }

    public void setTasks(List<Task> tasks) {
        this.tasks = tasks != null ? tasks : new ArrayList<>();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public TaskViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_task, parent, false);
        return new TaskViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull TaskViewHolder holder, int position) {
        Task task = tasks.get(position);
        holder.txtTitle.setText(task.title);
        holder.txtDesc.setText(task.description != null ? task.description : "");
        holder.txtPriority.setText(task.priority.name());
        holder.txtRetry.setText("Retry: " + task.retryCount + "/" + task.maxRetries);

        long elapsed = System.currentTimeMillis() - task.created;
        holder.txtTime.setText(formatTime(elapsed));

        int dotColor;
        switch (task.status) {
            case PENDING:
                dotColor = holder.itemView.getContext().getResources().getColor(R.color.accent);
                break;
            case RUNNING:
                dotColor = holder.itemView.getContext().getResources().getColor(android.R.color.holo_orange_light);
                break;
            case COMPLETED:
                dotColor = holder.itemView.getContext().getResources().getColor(android.R.color.holo_green_light);
                break;
            case FAILED:
                dotColor = holder.itemView.getContext().getResources().getColor(android.R.color.holo_red_light);
                break;
            case CANCELLED:
                dotColor = holder.itemView.getContext().getResources().getColor(R.color.text_tertiary);
                break;
            default:
                dotColor = holder.itemView.getContext().getResources().getColor(R.color.text_secondary);
        }
        holder.statusDot.setBackgroundColor(dotColor);
    }

    @Override
    public int getItemCount() {
        return tasks.size();
    }

    private String formatTime(long ms) {
        long seconds = ms / 1000;
        long minutes = seconds / 60;
        long hours = minutes / 60;
        long days = hours / 24;

        if (days > 0) return days + "d ago";
        if (hours > 0) return hours + "h ago";
        if (minutes > 0) return minutes + "m ago";
        return "Just now";
    }

    static class TaskViewHolder extends RecyclerView.ViewHolder {
        TextView txtTitle, txtDesc, txtPriority, txtTime, txtRetry;
        View statusDot;

        TaskViewHolder(@NonNull View itemView) {
            super(itemView);
            txtTitle = itemView.findViewById(R.id.txtTaskTitle);
            txtDesc = itemView.findViewById(R.id.txtTaskDesc);
            txtPriority = itemView.findViewById(R.id.txtTaskPriority);
            txtTime = itemView.findViewById(R.id.txtTaskTime);
            txtRetry = itemView.findViewById(R.id.txtTaskRetry);
            statusDot = itemView.findViewById(R.id.taskStatusDot);
        }
    }
}
