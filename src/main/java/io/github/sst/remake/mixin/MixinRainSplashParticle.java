package io.github.sst.remake.mixin;

import io.github.sst.remake.module.impl.render.MonetModule;
import io.github.sst.remake.util.monet.AlbumPalette.Role;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.particle.BillboardParticle;
import net.minecraft.client.particle.RainSplashParticle;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RainSplashParticle.class)
public abstract class MixinRainSplashParticle extends BillboardParticle {
    @Unique private static final Identifier JELLO_SPLASH = Identifier.ofVanilla("drip_land");

    protected MixinRainSplashParticle(ClientWorld world, double x, double y, double z, Sprite sprite) {
        super(world, x, y, z, sprite);
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void jello$rainColor(CallbackInfo ci) {
        if (MonetModule.amount() <= 0 || !RainSplashParticle.class.equals(getClass())) return;
        // TextureManager takes the texture id, whereas AtlasManager expects a definition id.
        var texture = MinecraftClient.getInstance().getTextureManager().getTexture(SpriteAtlasTexture.PARTICLE_ATLAS_TEXTURE);
        if (!(texture instanceof SpriteAtlasTexture atlas)) return;
        var mask = atlas.getSprite(JELLO_SPLASH);
        if (mask == atlas.getMissingSprite()) return;
        setSprite(mask);
        scale *= .48f;
        float brightness = .86f / 255f;
        int rgb = MonetModule.tint(Role.DRIZZLE, 0xff2957cc);
        setColor((rgb >> 16 & 255) * brightness, (rgb >> 8 & 255) * brightness, (rgb & 255) * brightness);
    }
}
