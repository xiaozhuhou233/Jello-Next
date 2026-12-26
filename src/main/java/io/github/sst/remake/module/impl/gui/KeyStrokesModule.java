package io.github.sst.remake.module.impl.gui;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.client.KeyPressEvent;
import io.github.sst.remake.event.impl.client.RenderClient2DEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.processor.impl.HudProcessor;
import io.github.sst.remake.util.client.BindUtils;
import io.github.sst.remake.util.math.anim.AnimationUtils;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.ScissorUtils;
import io.github.sst.remake.util.render.font.FontUtils;
import lombok.RequiredArgsConstructor;
import net.minecraft.client.option.KeyBinding;

import java.util.ArrayList;
import java.util.Iterator;

public class KeyStrokesModule extends Module {
    private final ArrayList<KeyAnimationData> animations = new ArrayList<>();

    public KeyStrokesModule() {
        super(Category.GUI, "KeyStrokes", "Highlights main action keys when pressed.");
    }

    @Subscribe
    public void onRender(RenderClient2DEvent event) {
        if (client.player == null || client.getDebugHud().shouldShowDebugHud() || client.options.hudHidden) return;
        if (VisualThemeModule.isAetheris()) return;
        if (io.github.sst.remake.module.impl.render.MvpOutroModule.shouldHideHud()) return;

        int[] pos = Client.INSTANCE.hudProcessor.hudLayoutManager.resolvePosition(
                "KeyStrokes", 150, 152, 10, event.offset
        );
        int x = pos[0];
        int y = pos[1];
        float keyRadius = 6.0F;

        for (Keystroke keystroke : Keystroke.values()) {
            KeyPosition tLeft = keystroke.getTopLeftPosition();
            KeyPosition bRight = keystroke.getBottomRightPosition();
            float kx = (float) (x + tLeft.x);
            float ky = (float) (y + tLeft.y);
            float kw = (float) bRight.x;
            float kh = (float) bRight.y;

            float tLeftOpacity = 1.0F;
            float bRightOpacity = 1.0F;
            if (Client.INSTANCE.configManager.hqBlur) {
                tLeftOpacity = 0.5F;
                bRightOpacity = 0.5F;
            }

            // Pixel-aligned adjustable shadow & bloom around each rounded tile
            VisualThemeModule.drawAlignedShadow(kx, ky, kw, kh, keyRadius, 0.42F * bRightOpacity);
            VisualThemeModule.drawAlignedBloom(kx, ky, kw, kh, keyRadius, 0xFFFFFF, 0.26F * bRightOpacity);

            // Stencil-clipped blur + gently rounded dark frosted tile
            RenderUtils.beginRoundedStencil(kx, ky, kw, kh, keyRadius);
            try {
                if (Client.INSTANCE.configManager.hqBlur) {
                    HudProcessor.registerBlurArea((int) kx, (int) ky, (int) kw, (int) kh);
                    HudProcessor.renderFinalBlur();
                }
                RenderUtils.drawRect(kx, ky, kw, kh, ColorHelper.applyAlpha(ClientColors.BLACK, 0.5f * tLeftOpacity));
            } finally {
                RenderUtils.endRoundedStencil();
            }

            String keyName = BindUtils.getKeyName(keystroke.bind.boundKey.getCode());
            keyName = keystroke.bind == client.options.attackKey ? "L" : keystroke.bind == client.options.useKey ? "R" : keyName;

            float keyTextX = (float) (x + tLeft.x + (bRight.x - FontUtils.HELVETICA_LIGHT_18.getWidth(keyName)) / 2);
            float keyTextY = (float) (y + tLeft.y + 12);
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18, keyTextX, keyTextY, keyName,
                    FadeModule.whiteColor(ClientColors.LIGHT_GRAY, keyTextX, keyTextY, 1.0F));
        }

        Iterator<KeyAnimationData> iterator = this.animations.iterator();

        while (iterator.hasNext()) {
            KeyAnimationData data = iterator.next();
            Keystroke key = data.keyStroke;
            KeyPosition tLeft = key.getTopLeftPosition();
            KeyPosition bRight = key.getBottomRightPosition();

            RenderUtils.beginRoundedStencil((float) (x + tLeft.x), (float) (y + tLeft.y), (float) bRight.x, (float) bRight.y, keyRadius);
            try {
                float animPercent = 0.7F;
                int duplicates = 0;

                Iterator<KeyAnimationData> animations = this.animations.iterator();
                while (animations.hasNext()) {
                    if (!animations.next().keyStroke.equals(key)) {
                        continue;
                    }
                    ++duplicates;
                }

                if (key.getKeyBinding().isPressed()) {
                    if (data.animation.calcPercent() >= animPercent) {
                        if (duplicates < 2) {
                            data.animation.updateStartTime(animPercent);
                        }
                    }
                }

                float alpha = data.animation.calcPercent();
                int color = ColorHelper.applyAlpha(-5658199, (1.0f - alpha * (0.5f + alpha * 0.5f)) * 0.8f);

                if (Client.INSTANCE.configManager.hqBlur) {
                    color = ColorHelper.applyAlpha(-1, (1.0f - alpha * (0.5f + alpha * 0.5f)) * 0.8f);
                }

                RenderUtils.drawFilledArc((float) (x + tLeft.x + bRight.x / 2), (float) (y + tLeft.y + bRight.y / 2), (bRight.x - 4) * alpha + 4.0f, color);
            } finally {
                RenderUtils.endRoundedStencil();
            }

            if (data.animation.calcPercent() != 1.0f) {
                continue;
            }
            iterator.remove();
        }

        if (Client.INSTANCE.hudProcessor.hudLayoutManager.isDockedLeft("KeyStrokes")) {
            event.increment(160);
        }
    }

    @Subscribe
    public void onKeyPress(KeyPressEvent event) {
        if (client.player == null) return;

        if (this.getKeyStrokeForKey(event.key) != null) {
            if (!event.pressed) {
                this.animations.add(new KeyAnimationData(this.getKeyStrokeForKey(event.key)));
            }
        }
    }

    private Keystroke getKeyStrokeForKey(int key) {
        Keystroke[] keystrokes = Keystroke.values();
        for (Keystroke keystroke : keystrokes) {
            if (key == keystroke.getKeyBinding().boundKey.getCode()) {
                return keystroke;
            }
        }
        return null;
    }

    @RequiredArgsConstructor
    public enum Keystroke {
        LEFT(0.0F, 1.0F, client.options.leftKey),
        RIGHT(2.0F, 1.0F, client.options.rightKey),
        FORWARD(1.0F, 0.0F, client.options.forwardKey),
        BACK(1.0F, 1.0F, client.options.backKey),
        ATTACK(0.0F, 2.0F, 74, client.options.attackKey),
        USE(1.02F, 2.0F, 73, client.options.useKey);

        public final float positionX;
        public final float positionY;

        public final int width;
        public final int height;
        public final int padding;

        public final KeyBinding bind;

        Keystroke(float positionX, float positionY, KeyBinding bind) {
            this(positionX, positionY, 48, 48, 3, bind);
        }

        Keystroke(float positionX, float positionY, int width, KeyBinding bind) {
            this(positionX, positionY, width, 48, 3, bind);
        }

        public KeyPosition getTopLeftPosition() {
            return new KeyPosition(
                    this, (int) (this.positionX * (float) (this.width + this.padding)), (int) (this.positionY * (float) (this.height + this.padding))
            );
        }

        public KeyPosition getBottomRightPosition() {
            return new KeyPosition(this, this.width, this.height);
        }

        public KeyBinding getKeyBinding() {
            switch (this) {
                case LEFT:
                    return client.options.leftKey;
                case RIGHT:
                    return client.options.rightKey;
                case FORWARD:
                    return client.options.forwardKey;
                case BACK:
                    return client.options.backKey;
                case ATTACK:
                    return client.options.attackKey;
                case USE:
                    return client.options.useKey;
                default:
                    throw new IllegalStateException();
            }
        }
    }

    private static class KeyAnimationData {
        public Keystroke keyStroke;
        public AnimationUtils animation;

        public KeyAnimationData(Keystroke keyStroke) {
            this.animation = new AnimationUtils(300, 0);
            this.keyStroke = keyStroke;
        }
    }

    public static class KeyPosition {
        public final int x;
        public final int y;
        public final Keystroke keystroke;

        public KeyPosition(Keystroke keystroke, int x, int y) {
            this.keystroke = keystroke;
            this.x = x;
            this.y = y;
        }
    }
}