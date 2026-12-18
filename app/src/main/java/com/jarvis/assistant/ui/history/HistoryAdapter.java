package com.jarvis.assistant.ui.history;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.jarvis.assistant.R;
import com.jarvis.assistant.data.entity.ChatEntity;
import com.jarvis.assistant.databinding.ItemHistoryBinding;

import java.util.ArrayList;
import java.util.List;

/** Renders stored chat messages with a delete button per row. */
public class HistoryAdapter extends RecyclerView.Adapter<HistoryAdapter.Holder> {

    public interface OnDeleteListener {
        void onDelete(ChatEntity message);
    }

    private final List<ChatEntity> items = new ArrayList<>();
    private final String assistantName;
    private final OnDeleteListener deleteListener;

    public HistoryAdapter(String assistantName, OnDeleteListener deleteListener) {
        this.assistantName = assistantName;
        this.deleteListener = deleteListener;
    }

    public void submit(List<ChatEntity> next) {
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
        ItemHistoryBinding binding = ItemHistoryBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new Holder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        ChatEntity message = items.get(position);
        boolean mine = "user".equals(message.role);
        holder.binding.txtRole.setText(mine
                ? holder.itemView.getContext().getString(R.string.chat_you)
                : assistantName);
        holder.binding.txtContent.setText(message.content);
        holder.binding.btnDelete.setOnClickListener(v -> {
            if (deleteListener != null) {
                deleteListener.onDelete(message);
            }
        });
    }

    static class Holder extends RecyclerView.ViewHolder {
        final ItemHistoryBinding binding;

        Holder(ItemHistoryBinding b) {
            super(b.getRoot());
            this.binding = b;
        }
    }
}
