package com.jarvis.assistant.ui.notes;

import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.jarvis.assistant.R;
import com.jarvis.assistant.data.entity.NoteEntity;
import com.jarvis.assistant.databinding.ActivityNotesBinding;
import com.jarvis.assistant.di.ServiceLocator;
import com.jarvis.assistant.data.repo.NoteRepository;

import java.util.List;

/**
 * Everything Jarvis has noted down: browse, tick off to-dos, delete one or
 * wipe them all. Backed by the local Room {@code notes} table only.
 */
public class NotesActivity extends AppCompatActivity {

    private ActivityNotesBinding binding;
    private NotesAdapter adapter;
    private final NoteRepository repository = ServiceLocator.get().notes();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityNotesBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        adapter = new NotesAdapter(new NotesAdapter.Listener() {
            @Override
            public void onToggle(NoteEntity note, boolean done) {
                repository.setDone(note.id, done, NotesActivity.this::reload);
            }

            @Override
            public void onDelete(NoteEntity note) {
                confirmDelete(note);
            }
        });
        binding.recycler.setAdapter(adapter);

        binding.btnClearAll.setOnClickListener(v -> confirmClearAll());
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    private void reload() {
        repository.all(this::showList);
    }

    private void showList(List<NoteEntity> notes) {
        adapter.submit(notes);
        binding.txtEmpty.setVisibility(
                notes == null || notes.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void confirmDelete(final NoteEntity note) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.notes_delete_title)
                .setMessage(getString(R.string.notes_delete_message, note.title))
                .setPositiveButton(R.string.btn_delete,
                        (d, w) -> repository.delete(note.id, this::reload))
                .setNegativeButton(R.string.delete_all_cancel, null)
                .show();
    }

    private void confirmClearAll() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.notes_delete_all)
                .setMessage(R.string.delete_all_message)
                .setPositiveButton(R.string.delete_all_confirm,
                        (d, w) -> repository.deleteAll(this::reload))
                .setNegativeButton(R.string.delete_all_cancel, null)
                .show();
    }
}
