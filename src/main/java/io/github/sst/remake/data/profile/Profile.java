package io.github.sst.remake.data.profile;

import com.google.gson.JsonObject;
import io.github.sst.remake.module.ClientPlayMode;
import io.github.sst.remake.util.system.io.GsonUtils;

public class Profile {
    public String name;
    public JsonObject content;
    public ClientPlayMode mode;

    public Profile(String name, JsonObject content) {
        this(name, content, ClientPlayMode.HVH);
    }

    public Profile(String name, JsonObject content, ClientPlayMode mode) {
        this.name = name;
        this.content = content != null ? content : new JsonObject();
        this.mode = mode != null ? mode : ClientPlayMode.HVH;
    }

    public Profile(String name, Profile base) {
        this(name, GsonUtils.GSON.fromJson(base.content, JsonObject.class), base.mode);
    }

    public Profile clone(String name) {
        return new Profile(name, GsonUtils.GSON.fromJson(this.content, JsonObject.class), this.mode);
    }
}
