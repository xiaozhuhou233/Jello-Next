package io.github.sst.remake.manager.impl;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.alt.Account;
import io.github.sst.remake.manager.Manager;
import io.github.sst.remake.storage.impl.AccountStorage;
import io.github.sst.remake.util.http.ms.MicrosoftLoginUtils;
import io.github.sst.remake.util.http.token.TokenVerifyUtils;
import io.github.sst.remake.util.system.io.audio.SoundUtils;
import net.minecraft.client.MinecraftClient;

import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;

public final class AccountManager extends Manager {
    private final ExecutorService authExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "AccountAuth");
        thread.setDaemon(true);
        return thread;
    });

    @Override
    public void shutdown() {
        authExecutor.shutdownNow();
        super.shutdown();
    }

    public boolean login(Account account) {
        if (account == null) {
            return false;
        }

        if (isOfflineAccount(account)) {
            applyLogin(account, account.token);
            return true;
        }

        if (isValidMinecraftToken(account.token)) {
            applyLogin(account, account.token);
            return true;
        }

        if (account.refreshToken == null || account.refreshToken.trim().isEmpty()) {
            Client.LOGGER.warn("Cannot refresh account '{}': no refresh token available", account.name);
            account.setTokenValidation(true, "Invalid or expired token");
            return false;
        }

        Client.LOGGER.info("Account '{}' has an invalid token, attempting to refresh using refresh token...", account.name);

        try {
            ExecutorService asyncExecutor = ForkJoinPool.commonPool();
            MicrosoftLoginUtils.MicrosoftTokens tokens = MicrosoftLoginUtils.acquireMSTokensFromRefreshToken(account.refreshToken, asyncExecutor).join();
            MicrosoftLoginUtils.LoginResult result = MicrosoftLoginUtils.acquireXboxAccessToken(tokens.accessToken, asyncExecutor)
                    .thenComposeAsync(xbox -> MicrosoftLoginUtils.acquireXboxXstsToken(xbox, asyncExecutor), asyncExecutor)
                    .thenComposeAsync(xsts -> MicrosoftLoginUtils.acquireMCAccessToken(xsts.get("Token"), xsts.get("uhs"), asyncExecutor), asyncExecutor)
                    .thenComposeAsync(mc -> MicrosoftLoginUtils.login(mc, tokens.refreshToken, asyncExecutor), asyncExecutor)
                    .join();

            account.setToken(result.session.getAccessToken());
            account.setRefreshToken(result.refreshToken);
            account.uuid = result.session.getUuidOrNull().toString();
            account.setTokenValidation(false, null);
            Client.LOGGER.info("Successfully refreshed account '{}'", account.name);
            applyLogin(account, result.session.getAccessToken());
            Client.INSTANCE.accountStorage.saveAlts();
            return true;
        } catch (CompletionException e) {
            Client.LOGGER.warn("Failed to refresh account '{}': {}", account.name, e.getMessage());
            account.setTokenValidation(true, e.getMessage());
            return false;
        }
    }

    public void processWebLogin(Runnable onComplete) {
        MicrosoftLoginUtils.acquireMSAuthCode(authExecutor)
                .thenComposeAsync(result -> MicrosoftLoginUtils.acquireMSTokensFromAuthCode(result.code, result.redirectUri, authExecutor), authExecutor)
                .thenComposeAsync(ms -> MicrosoftLoginUtils.acquireXboxAccessToken(ms.accessToken, authExecutor)
                        .thenComposeAsync(xbox -> MicrosoftLoginUtils.acquireXboxXstsToken(xbox, authExecutor), authExecutor)
                        .thenComposeAsync(xsts -> MicrosoftLoginUtils.acquireMCAccessToken(xsts.get("Token"), xsts.get("uhs"), authExecutor), authExecutor)
                        .thenComposeAsync(mc -> MicrosoftLoginUtils.login(mc, ms.refreshToken, authExecutor), authExecutor), authExecutor)
                .thenAccept(result -> {
                    AccountStorage accountStorage = Client.INSTANCE.accountStorage;
                    Account account = new Account(result.session.getUsername(), result.session.getAccessToken(), result.session.getUuidOrNull().toString(), result.refreshToken);
                    accountStorage.add(account);
                    accountStorage.saveAlts();
                    if (onComplete != null) {
                        MinecraftClient.getInstance().execute(onComplete);
                    }
                })
                .exceptionally(err -> {
                    Client.LOGGER.error("Auth failed", err);
                    SoundUtils.play("error");
                    if (onComplete != null) {
                        MinecraftClient.getInstance().execute(onComplete);
                    }
                    return null;
                });
    }

    public ExecutorService getAuthExecutor() {
        return authExecutor;
    }

    private void applyLogin(Account account, String accessToken) {
        AccountStorage accountStorage = Client.INSTANCE.accountStorage;
        accountStorage.currentAccount = account;
        accountStorage.currentAccount.updateUsedCount();
        accountStorage.currentAccount.setToken(accessToken);
        accountStorage.currentAccount.setTokenValidation(false, null);
        var mc = MinecraftClient.getInstance();
        mc.execute(() -> mc.session = account.toSession());
    }

    private boolean isValidMinecraftToken(String token) {
        TokenVerifyUtils.AuthResult result = TokenVerifyUtils.authenticate(token);
        return result instanceof TokenVerifyUtils.AuthResult.Success;
    }

    private boolean isOfflineAccount(Account account) {
        if (account == null) {
            return false;
        }

        String uuid = normalized(account.uuid);
        String token = account.token == null ? "" : account.token.trim();
        return uuid.equals(normalized(Account.STEVE_UUID)) || "0".equals(token);
    }

    private static String normalized(String value) {
        return value == null ? "" : value.trim().toLowerCase();
    }
}
