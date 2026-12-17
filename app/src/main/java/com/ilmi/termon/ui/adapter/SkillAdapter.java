package com.ilmi.termon.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.ilmi.termon.R;
import com.ilmi.termon.model.Skill;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SkillAdapter extends RecyclerView.Adapter<SkillAdapter.SkillViewHolder> {

    private List<Skill> skills = new ArrayList<>();

    private static final Map<Skill.Category, String> CATEGORY_ICONS = new HashMap<>();
    static {
        CATEGORY_ICONS.put(Skill.Category.SYSTEM, "SYS");
        CATEGORY_ICONS.put(Skill.Category.APP, "APP");
        CATEGORY_ICONS.put(Skill.Category.FILE, "FS");
        CATEGORY_ICONS.put(Skill.Category.COMMUNICATION, "MSG");
        CATEGORY_ICONS.put(Skill.Category.VISION, "VIS");
        CATEGORY_ICONS.put(Skill.Category.NETWORK, "NET");
        CATEGORY_ICONS.put(Skill.Category.CUSTOM, "USR");
    }

    public void setSkills(List<Skill> skills) {
        this.skills = skills != null ? skills : new ArrayList<>();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public SkillViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_skill, parent, false);
        return new SkillViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull SkillViewHolder holder, int position) {
        Skill skill = skills.get(position);
        holder.txtName.setText(skill.name != null ? skill.name : "");
        holder.txtDesc.setText(skill.description != null ? skill.description : "");
        holder.txtCategory.setText(skill.category != null ? skill.category.name() : "UMUM");
        holder.txtLevel.setText("Lv." + skill.level);

        String icon = skill.category != null ? CATEGORY_ICONS.getOrDefault(skill.category, "RUN") : "RUN";
        holder.txtIcon.setText(icon);
    }

    @Override
    public int getItemCount() {
        return skills.size();
    }

    static class SkillViewHolder extends RecyclerView.ViewHolder {
        TextView txtName, txtDesc, txtCategory, txtLevel, txtIcon;

        SkillViewHolder(@NonNull View itemView) {
            super(itemView);
            txtName = itemView.findViewById(R.id.txtSkillName);
            txtDesc = itemView.findViewById(R.id.txtSkillDesc);
            txtCategory = itemView.findViewById(R.id.txtSkillCategory);
            txtLevel = itemView.findViewById(R.id.txtSkillLevel);
            txtIcon = itemView.findViewById(R.id.txtSkillIcon);
        }
    }
}
