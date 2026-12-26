package io.github.sst.remake.util.cosmetics;

import com.google.gson.JsonObject;
import net.minecraft.util.Identifier;

/** One cosmetic entry from the bundled Lunar cosmetics manifest. */
public final class CosmeticDefinition {
    public final int id;
    public final String slug;
    public final String name;
    public final String category;
    public final String type;
    /** "cloak", "bedrock" or "obj". */
    public final String modelKind;
    /** Resource path relative to assets/sigma/cosmetics/, or null for cloaks. */
    public final String model;
    /** Resource path of the Bedrock animation json, or null. */
    public final String anim;
    public final Identifier textureId;
    public final String texturePath;
    /** "pixels" (divide Bedrock UVs by uvWidth/uvHeight) or "normalized". */
    public final String uvMode;
    public final float uvWidth;
    public final float uvHeight;
    public final int frameWidth;
    public final int frameHeight;
    public final int frames;
    public final int frameTime;
    public final String attachedBone;
    public final String releasedAt;
    public final String description;
    public final JsonObject extra;

    public CosmeticDefinition(int id, String slug, String name, String category, String type, String modelKind,
                              String model, String anim, Identifier textureId, String uvMode,
                              float uvWidth, float uvHeight, int frameWidth, int frameHeight, int frames,
                              int frameTime, String attachedBone, String releasedAt, String description,
                              JsonObject extra) {
        this.id = id;
        this.slug = slug;
        this.name = name;
        this.category = category;
        this.type = type;
        this.modelKind = modelKind;
        this.model = model;
        this.anim = anim;
        this.textureId = textureId;
        this.texturePath = textureId.getPath();
        this.uvMode = uvMode;
        this.uvWidth = uvWidth <= 0.0F ? 1.0F : uvWidth;
        this.uvHeight = uvHeight <= 0.0F ? 1.0F : uvHeight;
        this.frameWidth = Math.max(1, frameWidth);
        this.frameHeight = Math.max(1, frameHeight);
        this.frames = Math.max(1, frames);
        this.frameTime = Math.max(0, frameTime);
        this.attachedBone = attachedBone;
        this.releasedAt = releasedAt;
        this.description = description;
        this.extra = extra == null ? new JsonObject() : extra;
    }

    public boolean isCloak() {
        return "cloak".equals(modelKind);
    }

    public boolean isBedrock() {
        return "bedrock".equals(modelKind);
    }

    public boolean isObj() {
        return "obj".equals(modelKind);
    }
}
