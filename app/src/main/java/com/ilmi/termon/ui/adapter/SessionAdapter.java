package com.ilmi.termon.ui.adapter;

import android.content.Context;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.ilmi.termon.R;
import com.ilmi.termon.agent.ChatSessionStore;
import com.ilmi.termon.utils.Lang;
import java.util.ArrayList;
import java.util.List;

public class SessionAdapter extends RecyclerView.Adapter<SessionAdapter.Holder> {
    public interface OnSessionClickListener {
        void onSessionClick(ChatSessionStore.Session session);
    }
    public interface OnSessionDeleteListener {
        void onSessionDelete(ChatSessionStore.Session session);
    }
    public interface OnSessionLongClickListener {
        void onSessionLongClick(ChatSessionStore.Session session);
    }

    private List<ChatSessionStore.Session> sessions = new ArrayList<>();
    private String activeSessionId = "";
    private OnSessionClickListener clickListener;
    private OnSessionDeleteListener deleteListener;
    private OnSessionLongClickListener longClickListener;

    public void setOnSessionLongClickListener(OnSessionLongClickListener l) { this.longClickListener = l; }
    public void setOnSessionClickListener(OnSessionClickListener l) { this.clickListener = l; }
    public void setOnSessionDeleteListener(OnSessionDeleteListener l) { this.deleteListener = l; }

    public void setActiveSessionId(String id) {
        this.activeSessionId = id != null ? id : "";
        notifyDataSetChanged();
    }

    public void setSessions(List<ChatSessionStore.Session> list) {
        this.sessions = list != null ? list : new ArrayList<>();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_session, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        ChatSessionStore.Session s = sessions.get(position);
        boolean isActive = s.id != null && s.id.equals(activeSessionId);
        holder.txtTitle.setText(s.title);
        Context ctx = holder.itemView.getContext();
        int msgCount = s.messages.size();
        String msgWord = msgCount == 1 ? Lang.t(ctx, "message", "pesan") : Lang.t(ctx, "messages", "pesan");
        holder.txtMeta.setText(msgCount + " " + msgWord + " · " + formatTime(ctx, System.currentTimeMillis() - s.updatedAt));
        if (holder.activeDot != null) {
            holder.activeDot.setVisibility(isActive ? View.VISIBLE : View.GONE);
        }
        if (holder.root != null) {
            if (isActive) {
                holder.root.setBackgroundResource(R.drawable.sidebar_item_active_bg);
            } else {
                TypedValue outVal = new TypedValue();
                holder.root.getContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackground, outVal, true);
                holder.root.setBackgroundResource(outVal.resourceId);
            }
        }
        holder.itemView.setOnClickListener(v -> {
            if (clickListener != null) clickListener.onSessionClick(s);
        });
        holder.itemView.setOnLongClickListener(v -> {
            if (longClickListener != null) { longClickListener.onSessionLongClick(s); return true; }
            return false;
        });
        holder.btnDelete.setOnClickListener(v -> {
            if (deleteListener != null) deleteListener.onSessionDelete(s);
        });
    }

    @Override
    public int getItemCount() { return sessions.size(); }

    private String formatTime(Context ctx, long ms) {
        long sec = Math.max(0, ms / 1000);
        long min = sec / 60;
        long hr = min / 60;
        long d = hr / 24;
        if (d > 0) return d + Lang.t(ctx, "d ago", "h lalu");
        if (hr > 0) return hr + Lang.t(ctx, "h ago", "j lalu");
        if (min > 0) return min + Lang.t(ctx, "m ago", "m lalu");
        return Lang.t(ctx, "Just now", "Baru saja");
    }

    static class Holder extends RecyclerView.ViewHolder {
        final View root, activeDot;
        final TextView txtTitle, txtMeta, btnDelete;
        Holder(@NonNull View itemView) {
            super(itemView);
            root = itemView.findViewById(R.id.sessionItemRoot);
            activeDot = itemView.findViewById(R.id.sessionActiveDot);
            txtTitle = itemView.findViewById(R.id.txtSessionTitle);
            txtMeta = itemView.findViewById(R.id.txtSessionMeta);
            btnDelete = itemView.findViewById(R.id.btnDeleteSession);
        }
    }
}
