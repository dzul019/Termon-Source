package com.ilmi.termon.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.annotation.SuppressLint;
import androidx.recyclerview.widget.RecyclerView;
import com.ilmi.termon.R;
import java.util.ArrayList;
import java.util.List;

@SuppressLint("NotifyDataSetChanged")
public class LogAdapter extends RecyclerView.Adapter<LogAdapter.Holder> {
    private final List<String> logs = new ArrayList<>();

    @Override
    public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_log, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(Holder holder, int position) {
        String log = logs.get(position);
        int spaceIndex = log.indexOf(' ');
        if (spaceIndex > 0 && log.length() > spaceIndex + 1) {
            holder.timestamp.setText(log.substring(0, spaceIndex));
            holder.logText.setText(log.substring(spaceIndex + 1));
        } else {
            holder.logText.setText(log);
            holder.timestamp.setText("");
        }
    }

    @Override
    public int getItemCount() {
        return logs.size();
    }

    public void setLogs(List<String> newLogs) {
        logs.clear();
        logs.addAll(newLogs);
        notifyDataSetChanged();
    }

    public void addLog(String log) {
        logs.add(log);
        notifyItemInserted(logs.size() - 1);
    }

    public static class Holder extends RecyclerView.ViewHolder {
        final TextView timestamp, logText;

        public Holder(View itemView) {
            super(itemView);
            timestamp = itemView.findViewById(R.id.logTimestamp);
            logText = itemView.findViewById(R.id.logText);
        }
    }
}
