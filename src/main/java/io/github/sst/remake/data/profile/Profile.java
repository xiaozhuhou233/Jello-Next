package io.github.sst.remake.data.profile;

import com.google.gson.JsonObject;
import io.github.sst.remake.util.system.io.GsonUtils;
import lombok.AllArgsConstructor;

@AllArgsConstructor
public class Profile {
    public String name;
    public JsonObject content;

    public Profile(String name, Profile base) {
        this(name, GsonUtils.GSON.fromJson(base.content, JsonObject.class));
    }

    public Profile clone(String name) {
        return new Profile(name, GsonUtils.GSON.fromJson(this.content, JsonObject.class));
    }
}
