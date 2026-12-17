package com.ilmi.termon.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.ilmi.termon.R;
import com.ilmi.termon.model.Memory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MemoryAdapter extends RecyclerView.Adapter<MemoryAdapter.MemoryViewHolder> {

    public interface OnMemoryClickListener {
        void onMemoryClick(Memory memory);
    }

    public interface OnMemoryDeleteListener {
        void onMemoryDelete(Memory memory);
    }

    private List<Memory> memories = new ArrayList<>();
    private OnMemoryClickListener listener;
    private OnMemoryDeleteListener deleteListener;

    public void setOnMemoryClickListener(OnMemoryClickListener listener) {
        this.listener = listener;
    }

    public void setOnMemoryDeleteListener(OnMemoryDeleteListener deleteListener) {
        this.deleteListener = deleteListener;
    }

    public void setMemories(List<Memory> memories) {
        this.memories = memories != null ? memories : new ArrayList<>();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public MemoryViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_memory, parent, false);
        return new MemoryViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull MemoryViewHolder holder, int position) {
        Memory memory = memories.get(position);
        holder.txtType.setText(memory.type != null ? memory.type.name() : "MEMORI");
        holder.txtContent.setText(memory.content != null ? memory.content : "");
        holder.txtImportance.setText("Prioritas: " + String.format(Locale.US, "%.2f", memory.importance));
        holder.txtAccess.setText("Diakses: " + memory.accessCount + " kali");

        long elapsed = System.currentTimeMillis() - memory.timestamp;
        holder.txtTime.setText(formatTime(elapsed));

        holder.itemView.setClickable(true);
        holder.itemView.setFocusable(true);
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) listener.onMemoryClick(memory);
        });

        if (holder.btnDelete != null) {
            holder.btnDelete.setOnClickListener(v -> {
                if (deleteListener != null) deleteListener.onMemoryDelete(memory);
            });
        }
    }

    @Override
    public int getItemCount() {
        return memories.size();
    }

    private String formatTime(long ms) {
        long seconds = Math.max(0L, ms / 1000L);
        long minutes = seconds / 60L;
        long hours = minutes / 60L;
        long days = hours / 24L;

        if (days > 0) return days + " hari lalu";
        if (hours > 0) return hours + " jam lalu";
        if (minutes > 0) return minutes + " mnt lalu";
        return "Baru saja";
    }

    static class MemoryViewHolder extends RecyclerView.ViewHolder {
        TextView txtType, txtContent, txtImportance, txtTime, txtAccess, btnDelete;

        MemoryViewHolder(@NonNull View itemView) {
            super(itemView);
            txtType = itemView.findViewById(R.id.txtMemoryType);
            txtContent = itemView.findViewById(R.id.txtMemoryContent);
            txtImportance = itemView.findViewById(R.id.txtMemoryImportance);
            txtTime = itemView.findViewById(R.id.txtMemoryTime);
            txtAccess = itemView.findViewById(R.id.txtMemoryAccess);
            btnDelete = itemView.findViewById(R.id.btnDeleteMemory);
        }
    }
}
