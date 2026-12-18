package com.jarvis.assistant.ui.memory;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.jarvis.assistant.data.entity.MemoryEntity;
import com.jarvis.assistant.databinding.ItemMemoryBinding;

import java.util.ArrayList;
import java.util.List;

/** Lists long-term memories with a per-row delete button. */
public class MemoryAdapter extends RecyclerView.Adapter<MemoryAdapter.Holder> {

    public interface OnDeleteListener {
        void onDelete(MemoryEntity memory);
    }

    private final List<MemoryEntity> items = new ArrayList<>();
    private final OnDeleteListener deleteListener;

    public MemoryAdapter(OnDeleteListener deleteListener) {
        this.deleteListener = deleteListener;
    }

    public void submit(List<MemoryEntity> next) {
        items.clear();
        if (next != null) {
            items.addAll(next);
        }
        notifyDataSetChanged();
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemMemoryBinding binding = ItemMemoryBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new Holder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        MemoryEntity memory = items.get(position);
        holder.binding.txtContent.setText(memory.content);
        holder.binding.btnDelete.setOnClickListener(v -> {
            if (deleteListener != null) {
                deleteListener.onDelete(memory);
            }
        });
    }

    static class Holder extends RecyclerView.ViewHolder {
        final ItemMemoryBinding binding;

        Holder(ItemMemoryBinding b) {
            super(b.getRoot());
            this.binding = b;
        }
    }
}
