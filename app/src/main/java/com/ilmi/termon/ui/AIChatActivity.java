package com.ilmi.termon.ui;

import android.os.Bundle;
import android.view.View;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.ilmi.termon.R;
import com.ilmi.termon.agent.AgentBrain;
import com.ilmi.termon.ui.adapter.ChatAdapter;
import com.ilmi.termon.utils.HapticFeedback;

public class AIChatActivity extends AppCompatActivity {
    private RecyclerView chatList;
    private ChatAdapter chatAdapter;
    private TextInputEditText chatInput;
    private MaterialButton btnSend;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ai_chat);
        AnimationHelper.attachInteractiveTree(findViewById(android.R.id.content));

        chatList = findViewById(R.id.chatList);
        chatInput = findViewById(R.id.chatInput);
        btnSend = findViewById(R.id.btnSend);

        chatAdapter = new ChatAdapter();
        chatList.setLayoutManager(new LinearLayoutManager(this));
        chatList.setAdapter(chatAdapter);

        btnSend.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            sendMessage();
        });

        chatInput.setOnEditorActionListener((v, actionId, event) -> {
            sendMessage();
            return true;
        });
    }

    private void sendMessage() {
        String msg = chatInput.getText().toString().trim();
        if (msg.isEmpty()) return;

        chatAdapter.addMessage(msg, true);
        chatInput.setText("");
        chatList.smoothScrollToPosition(chatAdapter.getItemCount() - 1);

        AgentBrain.processUserMessage(msg, response -> {
            if (response != null && !response.isEmpty()) {
                runOnUiThread(() -> {
                    chatAdapter.addMessage(response, false);
                    chatList.smoothScrollToPosition(chatAdapter.getItemCount() - 1);
                });
            }
        });
    }
}
