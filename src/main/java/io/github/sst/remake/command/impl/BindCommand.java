package io.github.sst.remake.command.impl;

import io.github.sst.remake.Client;
import io.github.sst.remake.command.Command;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.util.client.BindUtils;
import io.github.sst.remake.util.client.bind.Keys;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public class BindCommand extends Command {
    public BindCommand() {
        super("bind", "Bind modules to keys.");
    }

    @Override
    public void execute(String[] args) {
        if (args.length == 0) {
            addChatMessage("&cUsage: .bind <module> <key> &7(example bind killAura r)");
            addChatMessage("&cTo clear .bind <module> none");
            return;
        }

        String moduleName = args[0];
        Module module = Client.INSTANCE.moduleManager.getModule(moduleName);

        if (module == null) {
            addChatMessage("&cModule did not get &e" + moduleName + " &c found");
            return;
        }

        if (args.length == 1) {
            String currentKey = module.keycode == 0 ? "NONE" : BindUtils.getKeyName(module.keycode);
            addChatMessage("&6" + module.name + " &7is currently bound to: &b" + currentKey);
            return;
        }

        String keyInput = args[1].trim();
        int keycode = BindUtils.parseKeycode(keyInput);

        if (keycode == -1) {
            addChatMessage("&cKey '&e" + keyInput + "' &cnot recognized!");
            return;
        }

        module.setKeycode(keycode);
        Client.INSTANCE.configManager.saveClientConfig();

        if (keycode == 0) {
            addChatMessage("&aSuccessfully unbound &6" + module.name + "&a.");
        } else {
            addChatMessage("&aSuccessfully bound &6" + module.name + " &ato &b" + BindUtils.getKeyName(keycode));
        }
    }

    @Override
    public List<String> tab(String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            return Client.INSTANCE.moduleManager.modules.stream()
                    .map(m -> m.name)
                    .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .collect(Collectors.toList());
        }

        if (args.length == 2) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            List<String> keySuggestions = new ArrayList<>();
            keySuggestions.add("none");

            for (Keys k : Keys.values()) {
                keySuggestions.add(k.name().toLowerCase(Locale.ROOT));
                keySuggestions.add(k.name.toLowerCase(Locale.ROOT));
            }

            return keySuggestions.stream()
                    .distinct()
                    .filter(suggestion -> suggestion.startsWith(prefix))
                    .collect(Collectors.toList());
        }

        return super.tab(args);
    }
}