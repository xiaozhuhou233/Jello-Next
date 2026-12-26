package io.github.sst.remake.command.impl;

import io.github.sst.remake.Client;
import io.github.sst.remake.command.Command;
import net.minecraft.client.gui.screen.ingame.ShulkerBoxScreen;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ShulkerBoxScreenHandler;
import net.minecraft.util.collection.DefaultedList;

public class PeekCommand extends Command {
    public PeekCommand() {
        super("peek", "Preview a shulker's content without opening it", "shulker", "peak");
    }

    @Override
    public void execute(String[] args) {
        ItemStack stack = client.player.getMainHandStack();
        Item item = stack.getItem();

        if (item instanceof BlockItem && ((BlockItem) item).getBlock() instanceof net.minecraft.block.ShulkerBoxBlock) {
            peekContainerItem(stack);
            addChatMessage("Now peeking into a shulker box");
        } else {
            addChatMessage("&cYou must hold a shulker box you want to peek into first!");
        }
    }

    public static void peekContainerItem(ItemStack stack) {
        var shulkerBoxContents = contents(stack);
        SimpleInventory inv = new SimpleInventory(shulkerBoxContents.toArray(new ItemStack[0]));
        Client.INSTANCE.executionProcessor.runLater(() -> {
            if (client.player != null) {
                client.setScreen(new ShulkerBoxScreen(new ShulkerBoxScreenHandler(-1, client.player.getInventory(), inv), client.player.getInventory(), stack.getName()));
            }
        });
    }

    public static DefaultedList<ItemStack> contents(ItemStack stack) {
        var contents = DefaultedList.ofSize(27, ItemStack.EMPTY);
        var container = stack.get(net.minecraft.component.DataComponentTypes.CONTAINER);
        if (container != null) container.copyTo(contents);
        return contents;
    }
}
