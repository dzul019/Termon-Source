package com.ilmi.termon.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import androidx.appcompat.app.AppCompatActivity;
import com.ilmi.termon.R;
import com.ilmi.termon.ui.fragment.AgentFragment;

public class AgentActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(R.style.Theme_Thermald);
        super.onCreate(savedInstanceState);
        getWindow().setBackgroundDrawableResource(R.color.bg);
        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                .replace(android.R.id.content, new AgentFragment())
                .commit();
        }
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.tab_enter_left, R.anim.tab_exit_right);
    }
}
