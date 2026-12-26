package io.github.sst.remake.setting.impl;

import com.google.gson.JsonObject;
import io.github.sst.remake.setting.Setting;
import io.github.sst.remake.setting.SettingType;
import io.github.sst.remake.util.system.io.GsonUtils;

/** Action row in the module settings (renders as a button). */
public class ButtonSetting extends Setting<String> {
    public final String label;
    private final Runnable action;

    public ButtonSetting(String name, String description, String label, Runnable action) {
        super(name, description, SettingType.BUTTON, "");
        this.label = label;
        this.action = action;
    }

    public void run() {
        if (this.action != null) this.action.run();
    }

    @Override
    public JsonObject asJson(JsonObject jsonObject) {
        this.value = GsonUtils.getStringOrDefault(jsonObject, "value", this.defaultValue);
        return jsonObject;
    }
}
