package com.ilmi.termon.ui.adapter;

import android.annotation.SuppressLint;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import com.ilmi.termon.R;
import java.util.ArrayList;
import java.util.List;

@SuppressLint("NotifyDataSetChanged")
public class StatsAdapter extends RecyclerView.Adapter<StatsAdapter.Holder> {
    private final List<StatItem> stats = new ArrayList<>();

    public static class StatItem {
        public String name;
        public String value;
        public int iconRes;

        public StatItem(String name, String value) {
            this(name, value, R.drawable.ic_tel_cpu);
        }

        public StatItem(String name, String value, int iconRes) {
            this.name = name;
            this.value = value;
            this.iconRes = iconRes;
        }
    }

    @Override
    public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_stats, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(Holder holder, int position) {
        StatItem item = stats.get(position);
        holder.statsName.setText(item.name);
        holder.statsValue.setText(item.value);
        if (holder.statsIcon != null && item.iconRes != 0) {
            holder.statsIcon.setImageResource(item.iconRes);
        }
    }

    @Override
    public int getItemCount() {
        return stats.size();
    }

    public void setStats(List<StatItem> newStats) {
        stats.clear();
        stats.addAll(newStats);
        notifyDataSetChanged();
    }

    public void updateStat(int position, String value) {
        if (position >= 0 && position < stats.size()) {
            StatItem item = stats.get(position);
            String next = value != null ? value : "";
            if (!next.equals(item.value)) {
                item.value = next;
                notifyItemChanged(position);
            }
        }
    }

    public static class Holder extends RecyclerView.ViewHolder {
        final ImageView statsIcon;
        final TextView statsName, statsValue;

        public Holder(View itemView) {
            super(itemView);
            statsIcon = itemView.findViewById(R.id.statsIcon);
            statsName = itemView.findViewById(R.id.statsName);
            statsValue = itemView.findViewById(R.id.statsValue);
        }
    }
}
