package io.github.sst.remake.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.sst.remake.module.impl.render.WorldEffectModule;
import io.github.sst.remake.module.impl.world.WeatherModule;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.WeatherRendering;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.io.IOException;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Unique;
import io.github.sst.remake.module.impl.render.MonetModule;

@Mixin(WeatherRendering.class)
public class MixinWeatherRendering {
    @Unique private static final Identifier JELLO_RAIN = Identifier.of("sigma", "textures/monet_rain.png");

    @Unique private static boolean jello$rainLoaded;
    @Unique private static boolean jello$rainMissing;

    @ModifyExpressionValue(method = "renderPrecipitation", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/render/WeatherRendering;RAIN_TEXTURE:Lnet/minecraft/util/Identifier;"))
    private Identifier jello$neutralRain(Identifier original) {
        if (MonetModule.amount() <= 0 || WorldEffectModule.isWhiteDrizzleActive() || jello$rainMissing) return original;
        if (!jello$rainLoaded) {
            // This build can run on plain Fabric Loader without a resource pack bridge.
            try (var in = WorldEffectModule.class.getResourceAsStream("/assets/sigma/textures/monet_rain.png")) {
                if (in == null) throw new IOException("Missing neutral rain mask");
                var texture = new NativeImageBackedTexture("Jello Monet rain"::toString, NativeImage.read(in));
                MinecraftClient.getInstance().getTextureManager().registerTexture(JELLO_RAIN, texture);
                jello$rainLoaded = true;
            } catch (IOException error) {
                jello$rainMissing = true;
                io.github.sst.remake.Client.LOGGER.warn("Using original rain texture", error);
                return original;
            }
        }
        return JELLO_RAIN;
    }

    @Inject(method = "getPrecipitationAt", at = @At("HEAD"), cancellable = true)
    private void jello$overridePrecipitation(World world, BlockPos pos, CallbackInfoReturnable<Biome.Precipitation> cir) {
        Biome.Precipitation forced = WeatherModule.forcedPrecipitation();
        if (forced != null) {
            cir.setReturnValue(forced);
        }
    }

    @WrapOperation(method = "renderPrecipitation", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/WeatherRendering;renderPieces(Lnet/minecraft/client/render/VertexConsumer;Ljava/util/List;Lnet/minecraft/util/math/Vec3d;FIF)V",
            ordinal = 0))
    private void jello$replaceRain(WeatherRendering instance, VertexConsumer consumer, List<WeatherRendering.Piece> pieces,
                                   Vec3d pos, float scale, int radius, float intensity, Operation<Void> original) {
        if (WorldEffectModule.isWhiteDrizzleActive()) return;
        float scaledIntensity = WeatherModule.scalePrecipitationIntensity(intensity, false);
        if (scaledIntensity <= 0.001F) return;
        WorldEffectModule.setSnowPass(false);
        original.call(instance, consumer, pieces, pos, scale, radius, Math.min(1.0F, scaledIntensity));
        if (scaledIntensity > 1.01F) {
            float extra = Math.min(1.0F, scaledIntensity - 1.0F);
            original.call(instance, consumer, pieces, pos.add(0.37D, 0.23D, -0.41D),
                    scale * 1.12F, Math.min(radius + 2, 12), extra);
        }
    }

    @WrapOperation(method = "renderPrecipitation", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/WeatherRendering;renderPieces(Lnet/minecraft/client/render/VertexConsumer;Ljava/util/List;Lnet/minecraft/util/math/Vec3d;FIF)V",
            ordinal = 1))
    private void jello$renderSnow(WeatherRendering instance, VertexConsumer consumer, List<WeatherRendering.Piece> pieces,
                                  Vec3d pos, float scale, int radius, float intensity, Operation<Void> original) {
        float scaledIntensity = WeatherModule.scalePrecipitationIntensity(intensity, true);
        if (scaledIntensity <= 0.001F) return;
        WorldEffectModule.setSnowPass(true);
        original.call(instance, consumer, pieces, pos, scale, radius, Math.min(1.0F, scaledIntensity));
        if (scaledIntensity > 1.01F) {
            float extra = Math.min(1.0F, scaledIntensity - 1.0F);
            original.call(instance, consumer, pieces, pos.add(-0.43D, 0.19D, 0.39D),
                    scale * 1.16F, Math.min(radius + 2, 12), extra);
        }
    }

    @ModifyExpressionValue(method = "renderPieces",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/ColorHelper;getWhite(F)I"))
    private int jello$tintWeather(int original) {
        return WorldEffectModule.tintWeather(original, WorldEffectModule.isSnowPass());
    }
}
