package com.ilmi.termon.ui.adapter;

import android.annotation.SuppressLint;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.ilmi.termon.R;
import java.util.ArrayList;
import java.util.List;

@SuppressLint("NotifyDataSetChanged")
public class ProfileAdapter extends RecyclerView.Adapter<ProfileAdapter.Holder> {
    private final List<ProfileItem> profiles = new ArrayList<>();
    private OnProfileChangedListener listener;

    public interface OnProfileChangedListener {
        void onProfileChanged(String packageName, boolean enabled);
    }

    public static class ProfileItem {
        public String name;
        public String desc;
        public boolean enabled;

        public ProfileItem(String name, String desc, boolean enabled) {
            this.name = name;
            this.desc = desc;
            this.enabled = enabled;
        }
    }

    @Override
    public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_profile, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(Holder holder, int position) {
        ProfileItem item = profiles.get(position);
        holder.profileName.setText(item.desc != null && !item.desc.isEmpty() ? item.desc : item.name);
        holder.profileDesc.setText(item.name);
        holder.profileToggle.setOnCheckedChangeListener(null);
        holder.profileToggle.setChecked(item.enabled);
        holder.profileToggle.setOnCheckedChangeListener((v, checked) -> {
            item.enabled = checked;
            if (listener != null) {
                listener.onProfileChanged(item.name, checked);
            }
        });
        holder.itemView.setOnClickListener(v -> holder.profileToggle.setChecked(!holder.profileToggle.isChecked()));
    }

    @Override
    public int getItemCount() {
        return profiles.size();
    }

    public void setProfiles(List<ProfileItem> newProfiles) {
        profiles.clear();
        profiles.addAll(newProfiles);
        notifyDataSetChanged();
    }

    public void setOnProfileChangedListener(OnProfileChangedListener listener) {
        this.listener = listener;
    }

    public static class Holder extends RecyclerView.ViewHolder {
        final TextView profileName, profileDesc;
        final SwitchMaterial profileToggle;

        public Holder(View itemView) {
            super(itemView);
            profileName = itemView.findViewById(R.id.profileName);
            profileDesc = itemView.findViewById(R.id.profileDesc);
            profileToggle = itemView.findViewById(R.id.profileToggle);
        }
    }
}
