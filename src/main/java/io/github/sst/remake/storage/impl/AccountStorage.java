package io.github.sst.remake.storage.impl;

import com.google.gson.*;
import io.github.sst.remake.Client;
import io.github.sst.remake.data.alt.Account;
import io.github.sst.remake.storage.Storage;
import io.github.sst.remake.util.client.ConfigUtils;
import io.github.sst.remake.util.http.token.TokenVerifyUtils;
import io.github.sst.remake.util.java.StringUtils;
import io.github.sst.remake.util.system.io.GsonUtils;

import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class AccountStorage extends Storage {
    public List<Account> accounts;
    public Account currentAccount;

    @Override
    public void init() {
        accounts = new ArrayList<>();
    }

    public boolean has(Account account) {
        return this.accounts.stream().anyMatch(existing -> isSameAccount(existing, account));
    }

    public void add(Account account) {
        if (account == null || has(account)) {
            if (account != null) {
                for (Account existing : this.accounts) {
                    if (!isSameAccount(existing, account)) {
                        continue;
                    }
                    if (account.token != null) {
                        existing.setToken(account.token);
                    }
                    if (account.refreshToken != null) {
                        existing.setRefreshToken(account.refreshToken);
                    }
                    if (account.uuid != null) {
                        existing.uuid = account.uuid;
                    }
                    existing.setTokenValidation(account.invalidToken, account.tokenValidationMessage);
                    return;
                }
            }
            return;
        }
        this.accounts.add(account);
    }

    public void remove(Account account) {
        this.accounts.remove(account);
    }

    public void verifyLoadedTokenAccounts() {
        if (this.accounts == null || this.accounts.isEmpty()) {
            return;
        }

        for (Account account : this.accounts) {
            if (!shouldVerifyLoadedToken(account)) {
                account.setTokenValidation(false, null);
                continue;
            }

            TokenVerifyUtils.AuthResult result = TokenVerifyUtils.authenticate(account.token);
            if (result instanceof TokenVerifyUtils.AuthResult.Failure) {
                TokenVerifyUtils.AuthResult.Failure failure = (TokenVerifyUtils.AuthResult.Failure) result;
                if (failure.isTokenInvalid()) {
                    account.setTokenValidation(true, failure.getMessage());
                    Client.LOGGER.warn("Saved alt '{}' has invalid token ({})", account.name, failure.getMessage());
                } else {
                    account.setTokenValidation(false, failure.getMessage());
                    Client.LOGGER.warn("Token verification inconclusive for '{}' due to verification issue: {}", account.name, failure.getMessage());
                }
            } else {
                account.setTokenValidation(false, null);
            }
        }
    }

    public boolean isSameAccount(Account first, Account second) {
        if (first == second) return true;
        if (first == null || second == null) return false;

        String firstUuid = normalized(first.uuid);
        String secondUuid = normalized(second.uuid);
        boolean firstCracked = firstUuid.equals(normalized(Account.STEVE_UUID));
        boolean secondCracked = secondUuid.equals(normalized(Account.STEVE_UUID));

        if (!firstUuid.isEmpty() && !secondUuid.isEmpty() && !firstCracked && !secondCracked) {
            return firstUuid.equals(secondUuid);
        }

        String firstName = normalized(first.name);
        String secondName = normalized(second.name);
        if (!firstName.isEmpty() && !secondName.isEmpty()) {
            return firstName.equals(secondName);
        }

        String firstToken = normalized(first.token);
        String secondToken = normalized(second.token);
        return !firstToken.isEmpty() && firstToken.equals(secondToken);
    }

    public void saveAlts() {
        JsonArray jsonArray = new JsonArray();
        List<Account> uniqueAccounts = new ArrayList<>();
        for (Account account : this.accounts) {
            if (account == null) continue;

            boolean duplicate = false;
            for (Account existing : uniqueAccounts) {
                if (isSameAccount(existing, account)) {
                    duplicate = true;
                    break;
                }
            }

            if (!duplicate) {
                uniqueAccounts.add(account);
            }
        }

        for (Account account : uniqueAccounts) {
            JsonObject altJson = new JsonParser().parse(account.toJson()).getAsJsonObject();
            if (altJson.has("token")) {
                String token = altJson.get("token").getAsString();
                altJson.addProperty("token", StringUtils.obfuscateToken(token));
            }
            if (altJson.has("refreshToken")) {
                String refreshToken = altJson.get("refreshToken").getAsString();
                altJson.addProperty("refreshToken", StringUtils.obfuscateToken(refreshToken));
            }
            jsonArray.add(altJson);
        }

        JsonObject jsonObject = new JsonObject();
        jsonObject.add("alts", jsonArray);

        try {
            GsonUtils.save(jsonObject, new File(ConfigUtils.ALTS_FILE));
        } catch (IOException | JsonParseException e) {
            Client.LOGGER.error("Failed to save alts", e);
        }
    }

    public void loadAlts() {
        File altsFile = new File(ConfigUtils.ALTS_FILE);
        if (altsFile.exists()) {
            try (FileReader reader = new FileReader(altsFile)) {
                JsonObject json = new JsonParser().parse(reader).getAsJsonObject();
                if (json.has("alts") && json.get("alts").isJsonArray()) {
                    JsonArray alts = json.getAsJsonArray("alts");
                    for (JsonElement altElement : alts) {
                        JsonObject altJson = altElement.getAsJsonObject();
                        if (altJson.has("token")) {
                            String token = altJson.get("token").getAsString();
                            altJson.addProperty("token", StringUtils.deobfuscateToken(token));
                        }
                        if (altJson.has("refreshToken")) {
                            String refreshToken = altJson.get("refreshToken").getAsString();
                            altJson.addProperty("refreshToken", StringUtils.deobfuscateToken(refreshToken));
                        }
                        Account account = Account.fromJson(altJson.toString());
                        if (account != null) {
                            this.add(account);
                        }
                    }
                    Client.INSTANCE.accountManager.getAuthExecutor().execute(() -> {
                        this.verifyLoadedTokenAccounts();
                        this.saveAlts();
                    });
                }
            } catch (IOException | JsonParseException e) {
                Client.LOGGER.error("Failed to load alts", e);
            }
        }
    }

    private static String normalized(String value) {
        return value == null ? "" : value.trim().toLowerCase();
    }

    private static boolean shouldVerifyLoadedToken(Account account) {
        if (account == null) {
            return false;
        }

        String uuid = normalized(account.uuid);
        if (uuid.isEmpty() || uuid.equals(normalized(Account.STEVE_UUID))) {
            return false;
        }

        String token = account.token == null ? "" : account.token.trim();
        return !token.isEmpty() && !"0".equals(token);
    }
}
