package io.github.sst.remake.gui.screen.altmanager;

import com.google.gson.JsonObject;
import io.github.sst.remake.Client;
import io.github.sst.remake.data.alt.Account;
import io.github.sst.remake.data.alt.AccountCompareType;
import io.github.sst.remake.data.alt.AccountSorter;
import io.github.sst.remake.gui.framework.core.GuiComponent;
import io.github.sst.remake.gui.framework.core.Screen;
import io.github.sst.remake.gui.framework.widget.*;
import io.github.sst.remake.gui.framework.widget.internal.AlertComponent;
import io.github.sst.remake.gui.framework.widget.internal.ComponentType;
import io.github.sst.remake.gui.framework.widget.internal.DropdownMenu;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.math.anim.AnimationUtils;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.math.vec.VecUtils;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontUtils;
import io.github.sst.remake.util.render.image.Resources;
import io.github.sst.remake.util.system.io.audio.SoundUtils;
import io.github.sst.remake.gui.screen.holder.JelloMainMenuHolder;
import net.minecraft.client.option.ServerList;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class AltManagerScreen extends Screen implements IMinecraft {
    private int backgroundOffsetX;
    private float backgroundOffsetY;
    private boolean isBackgroundInitialized = true;

    private ScrollablePanel accountListPanel;
    private final AccountModelDisplay accountModelDisplay;
    private final AccountDetailPanel accountDetailsPanel;

    private final TextField searchBox;

    private Alert loginDialog;
    private Alert deleteAlert;

    private final float leftPaneRatio = 0.65F;
    private final float rightPaneRatio = 1.0F - this.leftPaneRatio;
    private final int titleOffset = 30;

    private AccountCompareType accountSortType = AccountCompareType.ADDED;
    private String accountFilter = "";

    public AltManagerScreen() {
        super("Alt Manager");
        this.setListening(false);

        List<String> sortingOptions = Arrays.asList("Alphabetical", "Bans", "Date Added", "Last Used", "Use count");

        setupDialogs();

        int width = client.getWindow().getWidth();
        int height = client.getWindow().getHeight();

        this.accountListPanel = new ScrollablePanel(this, "alts", 0, 114, (int) (width * leftPaneRatio) - 4, height - 119 - titleOffset);
        this.addToList(this.accountListPanel);

        ScrollablePanel accountDetailPanelContainer = new ScrollablePanel(this, "altView", (int) (width * leftPaneRatio), 114, (int) (width * rightPaneRatio) - titleOffset, height - 119 - titleOffset);
        this.addToList(accountDetailPanelContainer);

        this.accountListPanel.setListening(false);
        accountDetailPanelContainer.setListening(false);
        this.accountListPanel.setScissorEnabled(false);

        this.accountModelDisplay =
                new AccountModelDisplay(
                        accountDetailPanelContainer,
                        "model",
                        (int) ((width * rightPaneRatio - (int) (width * rightPaneRatio)) / 2) - 10,
                        height / 12,
                        (int) (width * rightPaneRatio),
                        350
                );

        accountDetailPanelContainer.addToList(this.accountModelDisplay);

        this.accountDetailsPanel =
                new AccountDetailPanel(
                        accountDetailPanelContainer,
                        "info",
                        (int) ((width * rightPaneRatio - (int) (width * rightPaneRatio)) / 2) - 10,
                        getDetailsPanelYOffset(),
                        (int) (width * rightPaneRatio),
                        500
                );

        accountDetailPanelContainer.addToList(this.accountDetailsPanel);

        Dropdown filterDropdown = new Dropdown(this, "drop", (int) (width * leftPaneRatio) - 220, 44, 200, 32, sortingOptions, 0);
        filterDropdown.setSelectedIndex(2);
        filterDropdown.onPress(widget -> handleFilterChange(filterDropdown));
        this.addToList(filterDropdown);

        CompletableFuture
                .supplyAsync(this::fetchAvailableServers)
                .thenAccept(servers -> this.addRunnable(() -> filterDropdown.addSubMenu(servers, 1)));

        this.searchBox = new TextField(this, "textbox", (int) (width * leftPaneRatio), 44, 150, 32, TextField.DEFAULT_COLORS, "", "Search...");
        this.addToList(this.searchBox);
        this.searchBox.setFont(FontUtils.HELVETICA_LIGHT_18);
        this.searchBox.addChangeListener(text -> updateAccountList(false));

        TextButton addButton = new TextButton(this, "btnt", this.getWidth() - 90, 43, 70, 30, ColorHelper.DEFAULT_COLOR, "Add +", FontUtils.HELVETICA_LIGHT_25);
        addButton.onClick((parent, mouseButton) -> {
            if (canOpenLoginDialog()) loginDialog.setOpen(!loginDialog.isHovered());
        });
        this.addToList(addButton);

        updateAccountList(true);
    }

    private List<String> fetchAvailableServers() {
        List<String> servers = new ArrayList<>();
        ServerList list = new ServerList(client);
        list.loadFile();
        for (int i = 0; i < list.size(); i++) {
            String address = list.get(i).address;
            if (!servers.contains(address)) servers.add(address);
        }
        return servers;
    }

    private void handleFilterChange(Dropdown dropdown) {
        int index = dropdown.getSelectedIndex();

        if (index != 1) this.accountFilter = "";

        if (index == 1) {
            DropdownMenu sub = dropdown.getSubMenu(1);
            List<String> banList = sub != null ? sub.getValues() : new ArrayList<>();
            this.accountFilter = (sub != null && !banList.isEmpty() && sub.getSelectedIndex() < banList.size())
                    ? banList.get(sub.getSelectedIndex())
                    : "";
            this.accountSortType = AccountCompareType.BANS;
        } else {
            switch (index) {
                case 0:
                    this.accountSortType = AccountCompareType.ALPHABETICAL;
                    break;
                case 3:
                    this.accountSortType = AccountCompareType.LAST_USED;
                    break;
                case 4:
                    this.accountSortType = AccountCompareType.USE_COUNT;
                    break;
                case 2:
                default:
                    this.accountSortType = AccountCompareType.ADDED;
                    break;
            }
        }

        updateAccountList(false);
    }

    private void setupDialogs() {
        AlertComponent header = new AlertComponent(ComponentType.HEADER, "Add Alt", 50);
        this.addToList(this.loginDialog = new Alert(this, "Add alt dialog", header,
                new AlertComponent(ComponentType.FIRST_LINE, "Login with your minecraft", 15),
                new AlertComponent(ComponentType.FIRST_LINE, "account here!", 25),
                new AlertComponent(ComponentType.BUTTON, "Web login", 50)));

        this.loginDialog.onPress(widget -> {
            Button clicked = loginDialog.getClickedButton();
            if (clicked == null) return;

            switch (clicked.getText()) {
                case "Web login":
                    Client.INSTANCE.accountManager.processWebLogin(() -> updateAccountList(false));
                    break;
            }
        });

        this.addToList(this.deleteAlert = new Alert(this, "delete",
                new AlertComponent(ComponentType.HEADER, "Delete?", 50),
                new AlertComponent(ComponentType.FIRST_LINE, "Are you sure you want", 15),
                new AlertComponent(ComponentType.FIRST_LINE, "to delete this alt?", 40),
                new AlertComponent(ComponentType.BUTTON, "Delete", 50)));
    }

    private void handleSelectedAccount(Account account) {
        this.accountDetailsPanel.handleSelectedAccount(account);
        this.accountModelDisplay.handleSelectedAccount(account);
    }

    private void addAccountEntry(Account account, boolean animateIn) {
        AccountListEntry entry;
        this.accountListPanel.addToList(entry = new AccountListEntry(
                this.accountListPanel,
                account.name,
                this.titleOffset,
                (100 + this.titleOffset / 2) * getAccountEntryCount(),
                this.accountListPanel.getWidth() - this.titleOffset * 2 + 4,
                100,
                account
        ));

        if (!animateIn) {
            entry.slideAnim = new AnimationUtils(0, 0);
        }

        if (Client.INSTANCE.accountStorage.currentAccount == account) {
            entry.setAccountListRefreshing(true);
        }

        entry.addMouseButtonCallback((screen, mouseButton) -> {
            if (mouseButton != 0) {
                this.deleteAlert.onPress(w -> {
                    Client.INSTANCE.accountStorage.remove(entry.account);
                    handleSelectedAccount(null);
                    this.updateAccountList(false);
                });
                this.deleteAlert.setFocused(true);
                this.deleteAlert.setOpen(true);
                return;
            }

            this.loginToAccount(entry);
            handleSelectedAccount(entry.account);

            for (GuiComponent container : this.accountListPanel.getChildren()) {
                if (container instanceof VerticalScrollBar) continue;
                for (GuiComponent child : container.getChildren()) {
                    if (child instanceof AccountListEntry) {
                        ((AccountListEntry) child).setSelected(false);
                    }
                }
            }

            entry.setSelected(true);
        });

        if (Client.INSTANCE.accountStorage.currentAccount == account) {
            handleSelectedAccount(entry.account);
            entry.setSelected(true, true);
        }
    }

    private int getAccountEntryCount() {
        int count = 0;
        for (GuiComponent container : this.accountListPanel.getChildren()) {
            if (container instanceof VerticalScrollBar) continue;
            for (GuiComponent ignored : container.getChildren()) {
                count++;
            }
        }
        return count;
    }

    public void loginToAccount(AccountListEntry entry) {
        entry.setLoadingIndicator(true);
        Client.INSTANCE.accountManager.getAuthExecutor().execute(() -> {
            boolean success = Client.INSTANCE.accountManager.login(entry.account);
            this.addRunnable(() -> {
                if (!success) {
                    SoundUtils.play("error");
                } else {
                    clearRefreshingState();
                    entry.setAccountListRefreshing(true);
                    SoundUtils.play("connect");
                    updateAccountList(false);
                }
                entry.setLoadingIndicator(false);
            });
        });
    }

    @Override
    public void draw(float partialTicks) {
        drawParallaxBackground();
        RenderUtils.drawFloatingPanel(
                (int) (client.getWindow().getWidth() * leftPaneRatio),
                114,
                (int) (client.getWindow().getWidth() * rightPaneRatio) - titleOffset,
                client.getWindow().getHeight() - 119 - titleOffset,
                ClientColors.LIGHT_GRAY
        );
        updateEntrySlideAnimations();
        drawHeaderTitle();
        super.draw(partialTicks);
    }

    private void drawHeaderTitle() {
        int xPos = this.x + titleOffset;
        int yPos = this.y + titleOffset;
        int color = ColorHelper.applyAlpha(ClientColors.BLACK, 0.8F);
        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_40, (float) xPos, (float) yPos, "Jello", color);
        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_25, (float) (xPos + 87), (float) (yPos + 15), "Alt Manager", color);
    }

    private void updateEntrySlideAnimations() {
        for (GuiComponent container : this.accountListPanel.getChildren()) {
            if (container instanceof VerticalScrollBar) continue;
            for (GuiComponent child : container.getChildren()) {
                if (!(child instanceof AccountListEntry)) continue;
                AccountListEntry entry = (AccountListEntry) child;

                if (child.getY() <= client.getWindow().getHeight() && accountListPanel.getScrollOffset() == 0) {
                    entry.slideAnim.changeDirection(AnimationUtils.Direction.BACKWARDS);
                    float prog = VecUtils.interpolate(entry.slideAnim.calcPercent(), 0.51, 0.82, 0.0, 0.99);
                    entry.setTranslateX((int) (-((1.0F - prog) * (child.getWidth() + 30))));
                } else {
                    entry.setTranslateX(0);
                    entry.slideAnim.changeDirection(AnimationUtils.Direction.BACKWARDS);
                }
            }
        }
    }

    private void clearRefreshingState() {
        for (GuiComponent container : this.accountListPanel.getChildren()) {
            if (container instanceof VerticalScrollBar) continue;
            for (GuiComponent child : container.getChildren()) {
                if (child instanceof AccountListEntry) {
                    ((AccountListEntry) child).setAccountListRefreshing(false);
                }
            }
        }
    }

    private boolean canOpenLoginDialog() {
        for (GuiComponent container : this.accountListPanel.getChildren()) {
            if (container instanceof VerticalScrollBar) continue;
            for (GuiComponent child : container.getChildren()) {
                if (child.getTranslateX() != 0 && child.getX() > this.width) return false;
            }
        }
        return true;
    }

    private void drawParallaxBackground() {
        int mouseX = -this.getMouseX();
        float mouseY = -(float) this.getMouseY() / this.getWidth() * 114.0F;

        if (isBackgroundInitialized) {
            backgroundOffsetY = (int) mouseY;
            backgroundOffsetX = mouseX;
            isBackgroundInitialized = false;
        }

        backgroundOffsetY += (mouseY - backgroundOffsetY) * 0.5F;
        backgroundOffsetX += (int) ((mouseX - backgroundOffsetX) * 0.5F);

        RenderUtils.drawImage((float) backgroundOffsetX, backgroundOffsetY, (float) (getWidth() * 2), (float) (getHeight() + 114), Resources.MENU_PANORAMA);
        RenderUtils.drawRoundedRect(0.0F, 0.0F, (float) getWidth(), (float) getHeight(), ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.95F));
    }

    public void updateAccountList(boolean forceRefresh) {
        List<Account> accounts = AccountSorter.sortByInputAltAccounts(accountSortType, accountFilter, searchBox.getText());
        this.addRunnable(() -> {
            int oldScroll = 0;

            if (accountListPanel != null) {
                oldScroll = accountListPanel.getScrollOffset();
                this.removeChildren(accountListPanel);
            }

            GuiComponent existing = this.getChildByName("alts");
            if (existing != null) {
                this.removeChildren(existing);
            }

            this.showAlert(this.accountListPanel = new ScrollablePanel(
                    this,
                    "alts",
                    0,
                    114,
                    (int) (client.getWindow().getWidth() * leftPaneRatio) - 4,
                    client.getWindow().getHeight() - 119 - titleOffset
            ));

            for (Account acc : accounts) {
                addAccountEntry(acc, forceRefresh);
            }

            accountListPanel.setScrollOffset(oldScroll);
            accountListPanel.setListening(false);
            accountListPanel.setScissorEnabled(false);
        });
    }

    public int getDetailsPanelYOffset() {
        return client.getWindow().getHeight() / 12 + 280 + client.getWindow().getHeight() / 12;
    }

    @Override
    public void keyPressed(int keyCode) {
        super.keyPressed(keyCode);
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) client.setScreen(new JelloMainMenuHolder());
    }

    @Override
    public JsonObject toPersistedConfig(JsonObject config) {
        return config;
    }

    @Override
    public void loadPersistedConfig(JsonObject config) {
        updateAccountList(true);
    }
}
