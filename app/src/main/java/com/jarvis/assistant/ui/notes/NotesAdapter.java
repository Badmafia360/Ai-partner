package com.jarvis.assistant.ui.notes;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.jarvis.assistant.data.entity.NoteEntity;
import com.jarvis.assistant.databinding.ItemNoteBinding;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Notes and to-dos. To-do rows get a checkbox that ticks the row off in the
 * local Room table; every row can be deleted.
 */
public class NotesAdapter extends RecyclerView.Adapter<NotesAdapter.Holder> {

    public interface Listener {
        void onToggle(NoteEntity note, boolean done);

        void onDelete(NoteEntity note);
    }

    private final List<NoteEntity> items = new ArrayList<>();
    private final Listener listener;
    private final SimpleDateFormat date =
            new SimpleDateFormat("d MMM", Locale.getDefault());

    public NotesAdapter(Listener listener) {
        this.listener = listener;
        setHasStableIds(true);
    }

    public void submit(List<NoteEntity> next) {
        items.clear();
        if (next != null) {
            items.addAll(next);
        }
        notifyDataSetChanged();
    }

    @Override
    public long getItemId(int position) {
        return items.get(position).id;
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemNoteBinding binding = ItemNoteBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new Holder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        NoteEntity note = items.get(position);
        boolean todo = "todo".equals(note.kind);

        holder.binding.txtTitle.setText(note.title);
        holder.binding.txtMeta.setText((todo ? "to-do" : "note")
                + " · " + date.format(new Date(note.createdAt)));

        // Only to-dos are tickable.
        holder.binding.checkDone.setVisibility(todo ? View.VISIBLE : View.GONE);
        holder.binding.checkDone.setOnCheckedChangeListener(null);
        holder.binding.checkDone.setChecked(note.done == 1);
        if (todo) {
            holder.binding.checkDone.setOnCheckedChangeListener((button, checked) -> {
                if (listener != null) {
                    listener.onToggle(note, checked);
                }
            });
        }

        // A finished to-do reads as struck-through.
        holder.binding.txtTitle.setAlpha(note.done == 1 ? 0.5f : 1f);
        holder.binding.txtTitle.setPaintFlags(note.done == 1
                ? holder.binding.txtTitle.getPaintFlags()
                | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
                : holder.binding.txtTitle.getPaintFlags()
                & ~android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);

        holder.binding.btnDelete.setOnClickListener(v -> {
            if (listener != null) {
                listener.onDelete(note);
            }
        });
    }

    static class Holder extends RecyclerView.ViewHolder {
        final ItemNoteBinding binding;

        Holder(ItemNoteBinding b) {
            super(b.getRoot());
            this.binding = b;
        }
    }
}
