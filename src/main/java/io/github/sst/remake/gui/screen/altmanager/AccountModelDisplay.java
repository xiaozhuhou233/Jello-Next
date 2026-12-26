package io.github.sst.remake.gui.screen.altmanager;

import io.github.sst.remake.data.alt.Account;
import io.github.sst.remake.gui.framework.core.GuiComponent;
import io.github.sst.remake.gui.framework.core.Widget;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.image.ImageUtils;


public class AccountModelDisplay extends Widget {
    private static final ColorHelper COLORS = new ColorHelper(
            ClientColors.BLACK,
            ClientColors.BLACK,
            ClientColors.BLACK,
            FontAlignment.LEFT,
            FontAlignment.CENTER
    );

    private Account selected;
    private static final net.minecraft.util.Identifier PREVIEW = net.minecraft.util.Identifier.of("sigma","preview/skin");
    private net.minecraft.client.render.entity.model.PlayerEntityModel playerModel;
    private boolean uploaded;

    public AccountModelDisplay(GuiComponent parent, String name, int x, int y, int width, int height) {
        super(parent, name, x, y, width, height, COLORS, false);
    }

    @Override
    public void draw(float delta) {
        if (selected == null) return;
        var mc = net.minecraft.client.MinecraftClient.getInstance();
        if (playerModel == null) {
            var part = mc.getLoadedEntityModels().getModelPart(net.minecraft.client.render.entity.model.EntityModelLayers.PLAYER);
            playerModel = new net.minecraft.client.render.entity.model.PlayerEntityModel(part,false);
        }
        var image = selected.skin;
        if (!uploaded && image != null && image.getHeight() == image.getWidth()) {
            var source = selected;
            uploaded = true;
            // Upload after the custom GL pass so Minecraft owns its texture binding state.
            mc.send(() -> {
                if (source != selected) return;
                var texture = new net.minecraft.client.texture.NativeImageBackedTexture(
                        () -> "Jello skin preview", ImageUtils.toNativeImage(image));
                mc.getTextureManager().registerTexture(PREVIEW,texture);
            });
            return;
        }
        var id = uploaded ? PREVIEW : net.minecraft.client.util.DefaultSkinHelper.getSkinTextures(selected.getUniqueId()).body().texturePath();
        io.github.sst.remake.util.porting.CoreRenderer.drawSkin(playerModel,id,x,y,width,height);
    }

    public void handleSelectedAccount(Account account) {
        if (account == selected) return;
        selected = account;
        uploaded = false;
        if (account != null && account.skin == null) account.updateSkin();
    }
}
