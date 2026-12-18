package com.jarvis.assistant.ui.chat;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.jarvis.assistant.databinding.ItemMessageAssistantBinding;
import com.jarvis.assistant.databinding.ItemMessageUserBinding;

import java.util.ArrayList;
import java.util.List;

/**
 * Renders the transcript. Two view types — user bubbles are aligned right,
 * Jarvis bubbles left — each with its own XML layout and generated
 * ViewBinding class.
 */
public class ChatAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private final List<ChatItem> items = new ArrayList<>();

    /** Replaces the whole transcript (the list is small by design). */
    public void submit(List<ChatItem> next) {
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

    @Override
    public int getItemViewType(int position) {
        return items.get(position).type;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == ChatItem.TYPE_USER) {
            return new UserHolder(ItemMessageUserBinding.inflate(inflater, parent, false));
        }
        return new AssistantHolder(ItemMessageAssistantBinding.inflate(inflater, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        ChatItem item = items.get(position);
        if (holder instanceof UserHolder) {
            ((UserHolder) holder).binding.txtMessage.setText(item.text);
        } else if (holder instanceof AssistantHolder) {
            ((AssistantHolder) holder).binding.txtMessage.setText(item.text);
        }
    }

    private static class UserHolder extends RecyclerView.ViewHolder {
        final ItemMessageUserBinding binding;

        UserHolder(ItemMessageUserBinding b) {
            super(b.getRoot());
            this.binding = b;
        }
    }

    private static class AssistantHolder extends RecyclerView.ViewHolder {
        final ItemMessageAssistantBinding binding;

        AssistantHolder(ItemMessageAssistantBinding b) {
            super(b.getRoot());
            this.binding = b;
        }
    }
}
