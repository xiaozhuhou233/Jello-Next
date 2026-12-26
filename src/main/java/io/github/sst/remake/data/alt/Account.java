package io.github.sst.remake.data.alt;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.sst.remake.util.http.SkinUtils;
import io.github.sst.remake.util.render.image.Resources;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.session.Session;
import org.newdawn.slick.opengl.texture.Texture;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class Account {
    public static final String STEVE_UUID = "8667ba71-b85a-4004-af54-457a9734eed7";
    private static final Gson GSON = new GsonBuilder().create();

    public final String name;
    public String uuid;
    public String token;
    public String refreshToken;

    public long lastUsed;
    public long dateAdded;
    public int useCount;

    public final List<AccountBan> bans = new ArrayList<>();

    private transient Thread updateThread;
    private transient Thread headUpdateThread;
    public transient volatile BufferedImage skin;
    public transient Texture head;
    public transient boolean invalidToken;
    public transient String tokenValidationMessage;

    public Account(String name, String token, String uuid) {
        this(name, token, uuid, null);
    }

    public Account(String name, String token, String uuid, String refreshToken) {
        this.name = name;
        this.dateAdded = System.currentTimeMillis();
        this.lastUsed = 0L;
        this.useCount = 0;
        this.token = token;
        this.uuid = uuid;
        this.refreshToken = refreshToken;
    }

    public String toJson() {
        return GSON.toJson(this);
    }

    public static Account fromJson(String json) {
        return GSON.fromJson(json, Account.class);
    }

    public void updateUsedCount() {
        this.useCount++;
    }

    public String getUUID() {
        return this.uuid == null ? "" : this.uuid;
    }

    public String getFormattedUUID() {
        return this.getUUID().replace("-", "");
    }

    public UUID getUniqueId() {
        String value = this.getUUID().trim();

        if (value.length() == 32) {
            value = value.substring(0, 8) + "-"
                    + value.substring(8, 12) + "-"
                    + value.substring(12, 16) + "-"
                    + value.substring(16, 20) + "-"
                    + value.substring(20);
        }

        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return UUID.nameUUIDFromBytes(("OfflinePlayer:" + this.name).getBytes(StandardCharsets.UTF_8));
        }
    }

    public void removeBanByIp(String serverIP) {
        this.bans.removeIf(accountBan -> accountBan.address.equals(serverIP));
    }

    public Texture setHeadTexture() {
        if (this.head == null && this.headUpdateThread == null) {
            this.headUpdateThread = new Thread(() -> {
                byte[] data = SkinUtils.getHeadBytes(getFormattedUUID(), 75);
                if (data == null) {
                    this.headUpdateThread = null;
                    return;
                }
                MinecraftClient.getInstance().execute(() -> {
                    if (this.head == null) {
                        this.head = SkinUtils.loadHeadTexture(data);
                    }
                    this.headUpdateThread = null;
                });
            }, "AltHeadLoader-" + this.name);
            this.headUpdateThread.setDaemon(true);
            this.headUpdateThread.start();
        }

        return this.head != null ? this.head : Resources.STEVE_HEAD;
    }

    public void updateSkin() {
        if (this.getUUID().contains(STEVE_UUID)) {
            this.skin = null;
            return;
        }

        if (this.updateThread == null) {
            this.updateThread = new Thread(() -> {
                try {
                    this.skin = SkinUtils.getSkin(getFormattedUUID());
                } finally {
                    this.updateThread = null;
                }
            }, "AltSkinLoader-" + this.name);
            this.updateThread.setDaemon(true);
            this.updateThread.start();
        }
    }

    public AccountBan getBanInfo(String address) {
        for (AccountBan ban : this.bans) {
            if (ban.address.equals(address)) {
                return ban;
            }
        }

        return null;
    }

    public Session toSession() {
        return new Session(this.name, getUniqueId(), this.token, java.util.Optional.empty(), java.util.Optional.empty());
    }

    public void setTokenValidation(boolean invalidToken, String tokenValidationMessage) {
        this.invalidToken = invalidToken;
        this.tokenValidationMessage = tokenValidationMessage;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public void setRefreshToken(String refreshToken) {
        this.refreshToken = refreshToken;
    }
}
