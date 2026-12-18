package com.jarvis.assistant.ui.memory;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.jarvis.assistant.R;
import com.jarvis.assistant.data.entity.MemoryEntity;
import com.jarvis.assistant.databinding.ActivityMemoriesBinding;
import com.jarvis.assistant.di.ServiceLocator;
import com.jarvis.assistant.data.repo.MemoryRepository;

import java.util.List;

/**
 * Browse, search and delete the facts Jarvis remembers about its owner.
 * Everything here lives in the local Room {@code memories} table.
 */
public class MemoriesActivity extends AppCompatActivity {

    private ActivityMemoriesBinding binding;
    private MemoryAdapter adapter;
    private final MemoryRepository repository = ServiceLocator.get().memories();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMemoriesBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        adapter = new MemoryAdapter(this::confirmDelete);
        RecyclerView recycler = binding.recycler;
        recycler.setAdapter(adapter);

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

    private void showList(List<MemoryEntity> memories) {
        adapter.submit(memories);
        binding.txtEmpty.setVisibility(
                memories == null || memories.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void confirmDelete(final MemoryEntity memory) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.memories_delete_title)
                .setMessage(getString(R.string.memories_delete_message, memory.content))
                .setPositiveButton(R.string.btn_forget,
                        (d, w) -> repository.delete(memory.id, this::reload))
                .setNegativeButton(R.string.delete_all_cancel, null)
                .show();
    }

    private void confirmClearAll() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.memories_delete_all)
                .setMessage(R.string.delete_all_message)
                .setPositiveButton(R.string.delete_all_confirm,
                        (d, w) -> repository.deleteAll(this::reload))
                .setNegativeButton(R.string.delete_all_cancel, null)
                .show();
    }
}
