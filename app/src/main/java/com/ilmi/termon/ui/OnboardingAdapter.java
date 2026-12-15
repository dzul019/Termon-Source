package com.ilmi.termon.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.ilmi.termon.R;

public class OnboardingAdapter extends RecyclerView.Adapter<OnboardingAdapter.Holder> {
    private final int[] icons;
    private final String[] titles;
    private final String[] descriptions;
    private final String[] notes;

    public OnboardingAdapter(Context context, int[] icons, String[] titles, String[] descriptions, String[] notes) {
        this.icons = icons;
        this.titles = titles;
        this.descriptions = descriptions;
        this.notes = notes;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_onboarding, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        if (holder.icon != null && position < icons.length) holder.icon.setImageResource(icons[position]);
        holder.title.setText(titles[position]);
        holder.desc.setText(descriptions[position]);
        if (holder.note != null && position < notes.length) holder.note.setText(notes[position]);
    }

    @Override
    public int getItemCount() {
        return titles.length;
    }

    static class Holder extends RecyclerView.ViewHolder {
        final ImageView icon;
        final TextView title, desc, note;
        Holder(@NonNull View itemView) {
            super(itemView);
            icon = itemView.findViewById(R.id.obIcon);
            title = itemView.findViewById(R.id.obTitle);
            desc = itemView.findViewById(R.id.obDesc);
            note = itemView.findViewById(R.id.obNote);
        }
    }
}
