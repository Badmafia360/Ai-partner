package com.jarvis.assistant.ui.history;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.jarvis.assistant.R;
import com.jarvis.assistant.data.entity.ChatEntity;
import com.jarvis.assistant.databinding.ActivityHistoryBinding;
import com.jarvis.assistant.di.ServiceLocator;
import com.jarvis.assistant.data.repo.ChatRepository;

import java.util.List;

/**
 * The locally stored transcript: view, search and delete individual messages
 * or wipe the whole history.
 */
public class HistoryActivity extends AppCompatActivity {

    private ActivityHistoryBinding binding;
    private HistoryAdapter adapter;
    private final ChatRepository repository = ServiceLocator.get().chats();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityHistoryBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        adapter = new HistoryAdapter(
                ServiceLocator.get().profile().getAssistantName(),
                this::confirmDelete);
        binding.recycler.setAdapter(adapter);

        binding.inputSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                reload();
            }
        });

        binding.btnClearAll.setOnClickListener(v -> confirmClearAll());
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    private void reload() {
        CharSequence query = binding.inputSearch.getText();
        repository.search(query == null ? "" : query.toString(), this::showList);
    }

    private void showList(List<ChatEntity> messages) {
        adapter.submit(messages);
        binding.txtEmpty.setVisibility(
                messages == null || messages.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void confirmDelete(final ChatEntity message) {
        new MaterialAlertDialogBuilder(this)
                .setMessage(message.content)
                .setPositiveButton(R.string.btn_delete,
                        (d, w) -> repository.delete(message.id, this::reload))
                .setNegativeButton(R.string.delete_all_cancel, null)
                .show();
    }

    private void confirmClearAll() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.history_clear_title)
                .setMessage(R.string.history_clear_message)
                .setPositiveButton(R.string.delete_all_confirm,
                        (d, w) -> repository.deleteAll(this::reload))
                .setNegativeButton(R.string.delete_all_cancel, null)
                .show();
    }
}
