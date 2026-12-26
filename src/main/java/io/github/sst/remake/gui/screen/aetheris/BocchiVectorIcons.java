package io.github.sst.remake.gui.screen.aetheris;

import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.opengl.GL11;

/**
 * Razor-sharp, resolution-independent animated Bocchi the Rock vector emblems
 * and micro-symbols for Jello Next (strictly isolated from Classic Jello).
 * Zero bitmap blur at any HUD scale (1.0x, 1.45x, 2.0x), strictly low-saturation
 * Morandi colors, and zero outlines/borders.
 */
public final class BocchiVectorIcons {
    private static final long ORIGIN_NS = System.nanoTime();

    // Calm low-saturation Morandi signature colors for Kessoku Band emblems
    private static final int BOCCHI_BLUE = 0x8FAFC4;
    private static final int BOCCHI_YELLOW = 0xCBB98A;
    private static final int NIJIKA_GOLD = 0xCEBC8B;
    private static final int RYO_SLATE = 0x8EA5C7;
    private static final int KITA_ROSE = 0xC9959D;

    private BocchiVectorIcons() {
    }

    private static float elapsedSec() {
        return (System.nanoTime() - ORIGIN_NS) / 1_000_000_000.0F;
    }

    /**
     * Draws a crisp animated Kessoku Band character emblem centered at (cx, cy) within `size`.
     * Replaces blurry downscaled face avatars in Watermark HUD and ClickGUI brand badge.
     */
    public static void drawCharacterEmblem(float cx, float cy, float size,
                                           CharacterStandeeManager.Character ch, float alpha) {
        if (alpha <= 0.01F || size <= 2.0F) return;
        CharacterStandeeManager.Character target = ch != null ? ch : CharacterStandeeManager.Character.BOCCHI;
        float t = elapsedSec();

        switch (target) {
            case BOCCHI -> drawBocchiHairpinEmblem(cx, cy, size, t, alpha);
            case NIJIKA -> drawNijikaDoritoEmblem(cx, cy, size, t, alpha);
            case RYO -> drawRyoHairpinEmblem(cx, cy, size, t, alpha);
            case KITA -> drawKitaStarPickEmblem(cx, cy, size, t, alpha);
        }
    }

    /**
     * Bocchi (Hitori Gotoh): Animated floating twin Morandi cube hairpins (blue + yellow)
     * bobbing gently out of phase with subtle tilt + tiny crisp specular corner dots.
     */
    private static void drawBocchiHairpinEmblem(float cx, float cy, float size, float t, float alpha) {
        float cube = size * 0.42F;
        float gap = size * 0.11F;
        float r = Math.max(1.5F, cube * 0.28F);
        float bobTop = (float) Math.sin(t * 2.3F) * (size * 0.045F);
        float bobBot = (float) Math.sin(t * 2.3F + 1.15F) * (size * 0.045F);
        float tiltTop = (float) Math.sin(t * 1.65F) * 5.0F;
        float tiltBot = (float) Math.sin(t * 1.65F + 1.4F) * -4.5F;

        // Subtle muted cable-tie connector bar behind the two cubes
        RenderUtils.drawSmoothRoundedRect(cx - size * 0.30F, cy - 0.75F, size * 0.60F, 1.5F, 0.75F,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.24F * alpha));

        // Top cube: dusty Morandi blue
        float topCx = cx - size * 0.04F;
        float topCy = cy - (cube * 0.5F + gap * 0.5F) + bobTop;
        drawRotatedRoundedCube(topCx, topCy, cube, r, tiltTop, BOCCHI_BLUE, alpha);

        // Bottom cube: muted Morandi warm ochre
        float botCx = cx + size * 0.05F;
        float botCy = cy + (cube * 0.5F + gap * 0.5F) + bobBot;
        drawRotatedRoundedCube(botCx, botCy, cube, r, tiltBot, BOCCHI_YELLOW, alpha);
    }

    private static void drawRotatedRoundedCube(float cx, float cy, float size, float radius,
                                               float angleDeg, int rgb, float alpha) {
        StateManager.pushMatrix();
        StateManager.translatef(cx, cy, 0.0F);
        StateManager.rotatef(angleDeg, 0.0F, 0.0F, 1.0F);
        // Subtle soft shadow
        RenderUtils.drawSmoothRoundedRect(-size * 0.5F, -size * 0.5F + 1.0F, size, size, radius,
                AetherisPalette.rgba(0x000000, 0.22F * alpha));
        // Cube body
        RenderUtils.drawSmoothRoundedRect(-size * 0.5F, -size * 0.5F, size, size, radius,
                AetherisPalette.rgba(rgb, 0.94F * alpha));
        // Tiny crisp glossy top-left specular highlight
        float sp = Math.max(1.5F, size * 0.22F);
        RenderUtils.drawSmoothRoundedRect(-size * 0.30F, -size * 0.30F, sp, sp, sp * 0.5F,
                AetherisPalette.rgba(0xFFFFFF, 0.42F * alpha));
        StateManager.popMatrix();
    }

    /**
     * Nijika: Iconic crisp golden Morandi Dorito ahoge triangle gently tipping + mini rhythm beat bar.
     */
    private static void drawNijikaDoritoEmblem(float cx, float cy, float size, float t, float alpha) {
        float bob = (float) Math.sin(t * 2.6F) * (size * 0.05F);
        float tilt = (float) Math.sin(t * 1.9F) * 6.5F;
        float r = size * 0.38F;

        StateManager.pushMatrix();
        StateManager.translatef(cx, cy - size * 0.04F + bob, 0.0F);
        StateManager.rotatef(tilt, 0.0F, 0.0F, 1.0F);
        drawFilledTriangle(
                0.0F, -r * 1.05F,
                r * 0.92F, r * 0.72F,
                -r * 0.92F, r * 0.72F,
                NIJIKA_GOLD, 0.94F * alpha
        );
        // Inner soft highlight triangle
        drawFilledTriangle(
                0.0F, -r * 0.55F,
                r * 0.36F, r * 0.22F,
                -r * 0.36F, r * 0.22F,
                0xFFFFFF, 0.28F * alpha
        );
        StateManager.popMatrix();

        // Subtle drumbeat pulse dot beneath
        float pulse = 0.75F + 0.25F * (float) Math.sin(t * 4.2F);
        float dw = size * 0.32F * pulse;
        RenderUtils.drawSmoothRoundedRect(cx - dw * 0.5F, cy + size * 0.34F, dw, 1.6F, 0.8F,
                AetherisPalette.rgba(NIJIKA_GOLD, 0.55F * alpha));
    }

    /**
     * Ryo: Twin parallel muted cobalt-slate hairpin bars swaying smoothly + muted gold bass peg dot.
     */
    private static void drawRyoHairpinEmblem(float cx, float cy, float size, float t, float alpha) {
        float sway = (float) Math.sin(t * 1.8F) * 5.0F;
        float barW = size * 0.64F;
        float barH = Math.max(2.2F, size * 0.16F);
        float gap = size * 0.26F;

        StateManager.pushMatrix();
        StateManager.translatef(cx, cy, 0.0F);
        StateManager.rotatef(-18.0F + sway, 0.0F, 0.0F, 1.0F);
        RenderUtils.drawSmoothRoundedRect(-barW * 0.5F, -gap * 0.5F - barH * 0.5F, barW, barH, barH * 0.5F,
                AetherisPalette.rgba(RYO_SLATE, 0.94F * alpha));
        RenderUtils.drawSmoothRoundedRect(-barW * 0.42F, gap * 0.5F - barH * 0.5F, barW * 0.84F, barH, barH * 0.5F,
                AetherisPalette.rgba(RYO_SLATE, 0.72F * alpha));
        // Tiny muted gold eye/bass accent dot
        float d = Math.max(2.6F, size * 0.16F);
        RenderUtils.drawSmoothRoundedRect(barW * 0.24F, -d * 0.5F, d, d, d * 0.5F,
                AetherisPalette.rgba(BOCCHI_YELLOW, 0.90F * alpha));
        StateManager.popMatrix();
    }

    /**
     * Kita: Animated 4-point starburst sparkle in muted dusty-coral softly pulsing & rotating.
     */
    private static void drawKitaStarPickEmblem(float cx, float cy, float size, float t, float alpha) {
        float pulse = 0.90F + 0.10F * (float) Math.sin(t * 2.8F);
        float rot = (float) Math.sin(t * 1.4F) * 10.0F;
        float rOuter = size * 0.44F * pulse;
        float rInner = rOuter * 0.34F;

        StateManager.pushMatrix();
        StateManager.translatef(cx, cy, 0.0F);
        StateManager.rotatef(rot, 0.0F, 0.0F, 1.0F);
        drawFourPointStar(rOuter, rInner, KITA_ROSE, 0.94F * alpha);
        drawFourPointStar(rOuter * 0.48F, rInner * 0.48F, 0xFFFFFF, 0.36F * alpha);
        StateManager.popMatrix();
    }

    /**
     * Ultra-delicate low-saturation floating musical eighth-note, guitar pick, or 4-point sparkle mote
     * drifting gently behind the character bust inside the ClickGUI left sidebar.
     */
    public static void drawFloatingNoteMote(float cx, float cy, float scale, int variant, int rgb, float alpha) {
        if (alpha <= 0.01F) return;
        int col = AetherisPalette.rgba(rgb, alpha);
        int kind = Math.floorMod(variant, 3);
        if (kind == 0) {
            // Musical eighth-note
            float head = 3.6F * scale;
            RenderUtils.drawSmoothRoundedRect(cx - head * 0.5F, cy + 2.0F * scale, head, head * 0.82F, head * 0.41F, col);
            RenderUtils.drawSmoothRoundedRect(cx + head * 0.22F, cy - 5.2F * scale, 1.15F * scale, 7.6F * scale, 0.55F * scale, col);
            RenderUtils.drawSmoothRoundedRect(cx + head * 0.22F, cy - 5.2F * scale, 3.6F * scale, 1.35F * scale, 0.6F * scale, col);
        } else if (kind == 1) {
            // 4-point Kessoku sparkle
            StateManager.pushMatrix();
            StateManager.translatef(cx, cy, 0.0F);
            drawFourPointStar(3.8F * scale, 1.25F * scale, rgb, alpha);
            StateManager.popMatrix();
        } else {
            // Tiny twin Bocchi hairpin cubes drifting together
            float c = 2.6F * scale;
            RenderUtils.drawSmoothRoundedRect(cx - c * 0.55F, cy - c - 0.5F, c, c, 0.7F, AetherisPalette.rgba(BOCCHI_BLUE, alpha));
            RenderUtils.drawSmoothRoundedRect(cx - c * 0.35F, cy + 0.5F, c, c, 0.7F, AetherisPalette.rgba(BOCCHI_YELLOW, alpha));
        }
    }

    /**
     * Draws a continuous, slowly scrolling "Kessoku Band" (cable-tie diagonal rib + alternating
     * micro-diamond) pattern strictly clipped inside a rounded colored pill (sliders & ON toggles).
     * Keeps all tones calm & low-saturation with zero neon or harsh borders.
     */
    public static void drawScrollingKessokuPattern(float x, float y, float w, float h, float radius,
                                                   int rgb, float alpha, float speedPxPerSec, float spacing) {
        if (w <= 2.0F || h <= 2.0F || alpha <= 0.01F) return;
        float t = elapsedSec();
        float offset = (t * speedPxPerSec) % spacing;

        float r = ((rgb >> 16) & 0xFF) / 255.0F;
        float g = ((rgb >> 8) & 0xFF) / 255.0F;
        float b = (rgb & 0xFF) / 255.0F;

        RenderUtils.beginRoundedStencil(x, y, w, h, radius);
        try {
            StateManager.enableBlend();
            StateManager.defaultBlendFunc();
            StateManager.disableTexture();
            StateManager.color4f(r, g, b, MathHelper.clamp(alpha, 0.0F, 1.0F));

            float skew = h * 0.55F;
            float stripeW = Math.max(1.8F, spacing * 0.28F);
            StateManager.begin(GL11.GL_QUADS);
            for (float sx = x - spacing - skew + offset; sx < x + w + spacing; sx += spacing) {
                StateManager.vertex2f(sx, y + h);
                StateManager.vertex2f(sx + stripeW, y + h);
                StateManager.vertex2f(sx + stripeW + skew, y);
                StateManager.vertex2f(sx + skew, y);
            }
            StateManager.end();

            // Subtle secondary micro-cube beads centered between ribs for richer Bocchi graphic rhythm
            float bead = Math.min(2.4F, h * 0.34F);
            float midY = y + (h - bead) * 0.5F;
            for (float bx = x - spacing + offset + spacing * 0.54F; bx < x + w + spacing; bx += spacing) {
                RenderUtils.drawSmoothRoundedRect(bx, midY, bead, bead, bead * 0.35F,
                        AetherisPalette.rgba(rgb, alpha * 1.15F));
            }

            StateManager.enableTexture();
            StateManager.disableBlend();
            StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        } finally {
            RenderUtils.endRoundedStencil();
        }
    }

    /**
     * Draws a crisp Les Paul Guitar Pick slider thumb (rounded triangular pick silhouette +
     * tiny Bocchi twin-tone inner accent, compact & balanced, zero outlines).
     */
    public static void drawGuitarPickThumb(float cx, float cy, float radius, float tiltDeg,
                                           int outerRgb, int innerRgb, float alpha) {
        StateManager.pushMatrix();
        StateManager.translatef(cx, cy, 0.0F);
        StateManager.rotatef(tiltDeg, 0.0F, 0.0F, 1.0F);

        // Soft drop shadow
        RenderUtils.drawSmoothRoundedRect(-radius, -radius + 1.3F, radius * 2.0F, radius * 2.0F, radius * 0.78F,
                AetherisPalette.rgba(0x000000, 0.30F * alpha));
        // Rounded guitar-pick outer body
        RenderUtils.drawSmoothRoundedRect(-radius, -radius, radius * 2.0F, radius * 2.0F, radius * 0.64F,
                AetherisPalette.rgba(outerRgb, alpha));
        // Subtle twin-cube Bocchi inlay inside the pick thumb (tiny muted blue + yellow micro-dots)
        float sq = Math.max(2.6F, radius * 0.44F);
        RenderUtils.drawSmoothRoundedRect(-sq - 0.6F, -sq * 0.5F, sq, sq, 0.9F,
                AetherisPalette.rgba(BOCCHI_BLUE, 0.92F * alpha));
        RenderUtils.drawSmoothRoundedRect(0.6F, -sq * 0.5F, sq, sq, 0.9F,
                AetherisPalette.rgba(BOCCHI_YELLOW, 0.92F * alpha));
        StateManager.popMatrix();
    }

    /** Draws tiny muted Morandi Bocchi twin-cube inlay inside an active toggle switch knob. */
    public static void drawToggleHairpinInlay(float cx, float cy, float size, float progress, float alpha) {
        if (progress <= 0.15F) return;
        float a = MathHelper.clamp((progress - 0.15F) / 0.85F, 0.0F, 1.0F) * alpha;
        float sq = size * 0.25F;
        float gap = size * 0.08F;
        StateManager.pushMatrix();
        StateManager.translatef(cx, cy, 0.0F);
        StateManager.rotatef((1.0F - progress) * -70.0F, 0.0F, 0.0F, 1.0F);
        RenderUtils.drawSmoothRoundedRect(-sq * 0.55F, -sq - gap * 0.5F, sq, sq, 0.9F,
                AetherisPalette.rgba(BOCCHI_BLUE, 0.95F * a));
        RenderUtils.drawSmoothRoundedRect(-sq * 0.45F, gap * 0.5F, sq, sq, 0.9F,
                AetherisPalette.rgba(BOCCHI_YELLOW, 0.95F * a));
        StateManager.popMatrix();
    }

    private static void drawFilledTriangle(float x1, float y1, float x2, float y2, float x3, float y3,
                                           int rgb, float alpha) {
        float r = ((rgb >> 16) & 0xFF) / 255.0F;
        float g = ((rgb >> 8) & 0xFF) / 255.0F;
        float b = (rgb & 0xFF) / 255.0F;
        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.disableTexture();
        StateManager.color4f(r, g, b, MathHelper.clamp(alpha, 0.0F, 1.0F));
        StateManager.begin(GL11.GL_TRIANGLES);
        StateManager.vertex2f(x1, y1);
        StateManager.vertex2f(x2, y2);
        StateManager.vertex2f(x3, y3);
        StateManager.end();
        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void drawFourPointStar(float outerR, float innerR, int rgb, float alpha) {
        float r = ((rgb >> 16) & 0xFF) / 255.0F;
        float g = ((rgb >> 8) & 0xFF) / 255.0F;
        float b = (rgb & 0xFF) / 255.0F;
        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.disableTexture();
        StateManager.color4f(r, g, b, MathHelper.clamp(alpha, 0.0F, 1.0F));
        StateManager.begin(GL11.GL_TRIANGLE_FAN);
        StateManager.vertex2f(0.0F, 0.0F);
        for (int i = 0; i <= 8; i++) {
            double ang = (Math.PI * 0.25D) * i - Math.PI * 0.5D;
            float rad = (i % 2 == 0) ? outerR : innerR;
            StateManager.vertex2f((float) Math.cos(ang) * rad, (float) Math.sin(ang) * rad);
        }
        StateManager.end();
        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }
}
