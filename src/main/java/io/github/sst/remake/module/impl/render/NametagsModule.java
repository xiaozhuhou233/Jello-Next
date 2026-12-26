package io.github.sst.remake.module.impl.render;

import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.net.ReceivePacketEvent;
import io.github.sst.remake.event.impl.game.net.SendPacketEvent;
import io.github.sst.remake.event.impl.game.player.MotionEvent;
import io.github.sst.remake.event.impl.game.render.RenderNameTagEvent;
import io.github.sst.remake.event.impl.game.render.RenderWorld2DEvent;
import io.github.sst.remake.gui.screen.aetheris.AetherisPalette;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.gui.VisualThemeModule;
import io.github.sst.remake.module.impl.render.nametags.FurnaceTracker;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.storage.impl.BotStorage;
import io.github.sst.remake.util.game.player.PlayerUtils;
import io.github.sst.remake.util.game.world.EntityUtils;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.porting.CoreRenderer;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontUtils;
import net.minecraft.block.FurnaceBlock;
import net.minecraft.client.gui.screen.ingame.FurnaceScreen;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.passive.AbstractHorseEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.s2c.play.OpenScreenS2CPacket;
import net.minecraft.network.packet.s2c.play.ScreenHandlerPropertyUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ScreenHandlerSlotUpdateS2CPacket;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.opengl.font.TrueTypeFont;

import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.Map.Entry;

@SuppressWarnings("unused")
public class NametagsModule extends Module {
    private static final int BACKGROUND_COLOR = ColorHelper.applyAlpha(
            ColorHelper.blendColors(ClientColors.LIGHT_GRAY, ClientColors.BLACK, 75.0F), 0.5F);

    private final BooleanSetting magnify = new BooleanSetting("Magnify", "Scales nametags to keep them readable", true);
    private final BooleanSetting furnaces = new BooleanSetting("Furnaces", "Shows furnaces info once open", true);
    private final BooleanSetting mobOwners = new BooleanSetting("Mob Owners", "Shows mob owners", true);

    private final HashMap<BlockPos, FurnaceTracker> furnaceTrackers = new HashMap<>();
    private final HashMap<UUID, String> mobOwnerNames = new HashMap<>();
    private final List<Entity> entities = new ArrayList<>();
    private BlockPos currentBlockPos;
    public static volatile String smokePreviewName = null;
    public static volatile Vec3d smokePreviewPos = null;
    public static volatile double smokePreviewDist = 6.0;

    public NametagsModule() {
        super(Category.RENDER, "Nametags", "Highlight player names above them.");
    }

    @Subscribe
    public void onRenderNameTag(RenderNameTagEvent event) {
        if (event.entity instanceof PlayerEntity) {
            event.cancelled = true;
        }
    }

    @Subscribe
    public void onSendPacket(SendPacketEvent event) {
        if (client.world == null) return;

        if (event.packet instanceof PlayerInteractBlockC2SPacket) {
            PlayerInteractBlockC2SPacket packet = (PlayerInteractBlockC2SPacket) event.packet;
            BlockPos pos = packet.getBlockHitResult().getBlockPos();
            if (client.world.getBlockState(pos).getBlock() instanceof FurnaceBlock) {
                this.currentBlockPos = pos;
            }
        }

        if (event.packet instanceof ClickSlotC2SPacket) {
            ClickSlotC2SPacket clickPacket = (ClickSlotC2SPacket) event.packet;
            FurnaceTracker tracker = this.getFurnaceTrackerByWindowId(clickPacket.syncId());
            if (tracker == null) {
                return;
            }

            if (client.currentScreen instanceof FurnaceScreen) {
                FurnaceScreen furnaceScreen = (FurnaceScreen) client.currentScreen;
                tracker.inputStack = furnaceScreen.getScreenHandler().getSlot(0).getStack().copy();
                tracker.fuelStack = furnaceScreen.getScreenHandler().getSlot(1).getStack().copy();
                tracker.outputStack = furnaceScreen.getScreenHandler().getSlot(2).getStack().copy();
            }
        }
    }

    @Subscribe
    @SuppressWarnings("DataFlowIssue")
    public void onMotion(MotionEvent event) {
        if (!event.isPre()) return;

        if (!furnaces.value) {
            this.furnaceTrackers.clear();
        } else {
            Iterator<Entry<BlockPos, FurnaceTracker>> iterator = this.furnaceTrackers.entrySet().iterator();
            while (iterator.hasNext()) {
                Entry<BlockPos, FurnaceTracker> entry = iterator.next();

                // Remove furnace tracker if the block at its position is no longer a furnace
                if (!(client.world.getBlockState(entry.getKey()).getBlock() instanceof FurnaceBlock)) {
                    iterator.remove();
                    continue;
                }

                // Update the smelting progress for the furnace
                entry.getValue().updateSmelting();
            }
        }

        this.entities.clear();

        // Collect all players in the world, sorted by distance
        List<PlayerEntity> players = new ArrayList<>(client.world.getPlayers());
        players.sort(Comparator.comparingDouble(p -> p.squaredDistanceTo(client.player)));

        for (Entity entity : players) {
            if (entity != client.player
                    && !entity.isInvisible()) {
                this.entities.add(entity);
            }
        }
    }

    @Subscribe
    public void onReceivePacket(ReceivePacketEvent event) {
        if (event.packet instanceof OpenScreenS2CPacket) {
            OpenScreenS2CPacket openPacket = (OpenScreenS2CPacket) event.packet;
            if (openPacket.getScreenHandlerType() != ScreenHandlerType.FURNACE) {
                return;
            }

            this.furnaceTrackers.put(this.currentBlockPos, new FurnaceTracker(openPacket.getSyncId()));
        }

        if (event.packet instanceof ScreenHandlerSlotUpdateS2CPacket) {
            ScreenHandlerSlotUpdateS2CPacket slotPacket = (ScreenHandlerSlotUpdateS2CPacket) event.packet;
            FurnaceTracker tracker = this.getFurnaceTrackerByWindowId(slotPacket.getSyncId());
            if (tracker == null) {
                return;
            }

            if (slotPacket.getSlot() == 0) {
                tracker.inputStack = slotPacket.getStack().copy();
            } else if (slotPacket.getSlot() == 1) {
                tracker.fuelStack = slotPacket.getStack().copy();
            } else if (slotPacket.getSlot() == 2) {
                tracker.outputStack = slotPacket.getStack().copy();
            }
        }

        if (event.packet instanceof ScreenHandlerPropertyUpdateS2CPacket) {
            ScreenHandlerPropertyUpdateS2CPacket propPacket = (ScreenHandlerPropertyUpdateS2CPacket) event.packet;
            FurnaceTracker tracker = this.getFurnaceTrackerByWindowId(propPacket.getSyncId());
            if (tracker == null) {
                return;
            }

            switch (propPacket.getPropertyId()) {
                case 0:
                    tracker.smeltDelay = propPacket.getValue();
                    break;
                case 1:
                    tracker.cooldown = propPacket.getValue();
                    break;
                case 2:
                    tracker.smeltTime = (float) propPacket.getValue();
                    break;
                case 3:
                    tracker.smeltProgress = (float) propPacket.getValue();
                    break;
            }
        }
    }

    @Subscribe
    public void onRenderWorld2D(RenderWorld2DEvent event) {
        if (client.world == null || client.player == null || client.options.hudHidden) return;
        if (MvpOutroModule.shouldHideHud()) return;

        // Draw farthest entities first so closer nametags always sit cleanly on top
        List<Entity> ordered = new ArrayList<>(this.entities);
        ordered.sort((a, b) -> Double.compare(b.squaredDistanceTo(client.player), a.squaredDistanceTo(client.player)));

        for (Entity entity : ordered) {
            if (entity instanceof PlayerEntity && BotStorage.isBot((PlayerEntity) entity)) continue;

            Vec3d pos = EntityUtils.getEntityPosition(entity);
            this.drawNametag2D(pos.x, pos.y + (double) entity.getHeight() + 0.38, pos.z, entity, null);
            entity.setCustomNameVisible(false);
        }

        if (smokePreviewName != null && smokePreviewPos != null && VisualThemeModule.isAetheris()) {
            float[] proj = CoreRenderer.projectToWindow(smokePreviewPos.x, smokePreviewPos.y, smokePreviewPos.z);
            if (proj != null) {
                float previewSmokeVis = computeSmokeVisibility(smokePreviewDist);
                drawAetherisNametagAt(Math.round(proj[0]), Math.round(proj[1]),
                        smokePreviewName, 16.5F, 16.5F / 20.0F, AetherisPalette.primary(), computeFarScale(smokePreviewDist), previewSmokeVis);
            }
        }

        for (Entry<BlockPos, FurnaceTracker> entry : this.furnaceTrackers.entrySet()) {
            this.drawFurnaceNametag2D(entry.getKey(), entry.getValue());
        }

        if (this.mobOwners.value) {
            for (Entity entity : client.world.getEntities()) {
                UUID uuid;

                if (entity instanceof TameableEntity) {
                    var ref = ((TameableEntity) entity).getOwnerReference();
                    uuid = ref == null ? null : ref.getUuid();
                } else if (entity instanceof AbstractHorseEntity) {
                    var ref = ((AbstractHorseEntity) entity).getOwnerReference();
                    uuid = ref == null ? null : ref.getUuid();
                } else {
                    uuid = null;
                }

                if (uuid != null) {
                    if (!this.mobOwnerNames.containsKey(uuid)) {
                        this.mobOwnerNames.put(uuid, null);

                        new Thread(() -> {
                            try {
                                String name = PlayerUtils.resolvePlayerName(uuid);
                                if (name != null) {
                                    this.mobOwnerNames.put(uuid, name);
                                }
                            } catch (Exception ignored) {
                            }
                        }).start();
                    }

                    if (this.mobOwnerNames.get(uuid) != null) {
                        Vec3d pos = EntityUtils.getEntityPosition(entity);
                        this.drawNametag2D(
                                pos.x,
                                pos.y + (double) entity.getHeight() + 0.35,
                                pos.z,
                                entity,
                                this.mobOwnerNames.get(uuid));
                        entity.setCustomNameVisible(false);
                    }
                }
            }
        }
    }

    private FurnaceTracker getFurnaceTrackerByWindowId(int windowId) {
        for (Entry<BlockPos, FurnaceTracker> entry : this.furnaceTrackers.entrySet()) {
            if (entry.getValue().windowId == windowId) {
                return entry.getValue();
            }
        }
        return null;
    }

    private void drawFurnaceNametag2D(BlockPos furnacePos, FurnaceTracker furnace) {
        float[] proj = CoreRenderer.projectToWindow(
                furnacePos.getX() + 0.5, furnacePos.getY() + 1.45, furnacePos.getZ() + 0.5);
        if (proj == null) return;

        int sx = Math.round(proj[0]);
        int sy = Math.round(proj[1]);

        float smeltingProgress = furnace.smeltProgress != 0 ? Math.min(furnace.smeltTime / furnace.smeltProgress, 1.0F) : 0;
        float cooldownProgress = furnace.cooldown != 0 ? Math.min((float) furnace.smeltDelay / (float) furnace.cooldown, 1.0F) : 0;

        int padding = 10;
        ItemStack outputItem = furnace.refreshOutput();
        int textW = outputItem != null
                ? Math.max(FontUtils.HELVETICA_LIGHT_18.getWidth(outputItem.getName().getString()), 56)
                : 56;
        int boxWidth = 42 + textW + padding * 2;
        int boxHeight = 68 + padding * 2;
        int bx = sx - boxWidth / 2;
        int by = sy - boxHeight;

        RenderUtils.drawSmoothRoundedRect(bx - 2.0F, by + 1.5F, boxWidth + 4.0F, boxHeight + 3.0F, 8.0F,
                ColorHelper.applyAlpha(ClientColors.BLACK, 0.22F));
        RenderUtils.drawSmoothRoundedRect((float) bx, (float) by, (float) boxWidth, (float) boxHeight, 6.0F, BACKGROUND_COLOR);

        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_20, (float) (bx + padding), (float) (by + padding - 2),
                "Furnace", ClientColors.LIGHT_GRAY);
        if (outputItem == null) {
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14, (float) (bx + padding + 10), (float) (by + padding + 28),
                    "Empty", ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.65F));
        } else {
            RenderUtils.renderItemStack(outputItem, bx + padding, by + padding + 22, 32, 32);
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18, (float) (bx + padding + 38), (float) (by + padding + 22),
                    outputItem.getName().getString(), ClientColors.LIGHT_GRAY);
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14, (float) (bx + padding + 38), (float) (by + padding + 42),
                    "Count: " + outputItem.getCount(), ClientColors.LIGHT_GRAY);
        }

        RenderUtils.drawRect((float) bx + 4.0F, (float) (by + boxHeight - 9),
                Math.min((float) (boxWidth - 8) * cooldownProgress, (float) (boxWidth - 8)), 3.0F,
                ColorHelper.applyAlpha(-106750, 0.45F));
        RenderUtils.drawRect((float) bx + 4.0F, (float) (by + boxHeight - 5),
                Math.min((float) (boxWidth - 8) * smeltingProgress, (float) (boxWidth - 8)), 3.0F,
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.80F));
    }

    private void drawNametag2D(double x, double y, double z, Entity entity, String overrideName) {
        String name = overrideName == null ? entity.getName().getString().replaceAll("§.", "") : overrideName;
        if (name.isEmpty()) return;

        float[] proj = CoreRenderer.projectToWindow(x, y, z);
        if (proj == null) return;

        // Pixel-snapped 2D screen coordinates eliminate 3D perspective texture blur completely!
        int sx = Math.round(proj[0]);
        int sy = Math.round(proj[1]);

        float hp = entity instanceof LivingEntity living ? living.getHealth() : 20.0F;
        float maxHp = entity instanceof LivingEntity living ? Math.max(1.0F, living.getMaxHealth()) : 20.0F;
        float healthPercent = Math.max(0.0F, Math.min(hp / maxHp, 1.0F));

        // Subtle distance-aware scale only when Magnify is off; when Magnify is on keep crisp 1:1 native pixels.
        double dist = Math.sqrt(entity.squaredDistanceTo(client.player));
        float distScale = 1.0F;
        if (!magnify.value) {
            distScale = (float) Math.max(0.75, Math.min(1.0, 12.0 / Math.max(12.0, dist)));
        }
        // Jello Next: always shrink far nametags (down to 50%) so distant players are never blocked by big tags
        if (VisualThemeModule.isAetheris()) {
            distScale = computeFarScale(dist);
        }

        // Jello Next (NG) Exclusive NameTag: close-range swirling smoke capsule that fades out at range for readability!
        if (VisualThemeModule.isAetheris()) {
            int rawTeamRgb = (entity instanceof PlayerEntity)
                    ? (new Color(PlayerUtils.getTeamColor((PlayerEntity) entity)).getRGB() & 0x00FFFFFF)
                    : AetherisPalette.primary();
            int smokeAccent = AetherisPalette.lerpRgba(AetherisPalette.primary(), rawTeamRgb, 0.45F, 1.0F) & 0x00FFFFFF;
            float smokeVis = computeSmokeVisibility(dist);
            drawAetherisNametagAt(sx, sy, name, hp, healthPercent, smokeAccent, distScale, smokeVis);
            return;
        }

        TrueTypeFont nameFont = FontUtils.HELVETICA_LIGHT_20;
        TrueTypeFont hpFont = FontUtils.HELVETICA_LIGHT_14;
        String healthStr = String.format(Locale.US, "%.1f", hp);

        int nameW = nameFont.getWidth(name);
        String healthLabel = hpFont.getWidth("Health: " + healthStr) > nameW + 12
                ? "H: " + healthStr
                : "Health: " + healthStr;
        int hpW = hpFont.getWidth(healthLabel);

        int padX = 10;
        int padY = 6;
        int contentW = Math.max(nameW, hpW);
        int boxWidth = contentW + padX * 2;
        int nameH = nameFont.getHeight(name);
        int hpH = hpFont.getHeight(healthLabel);
        int boxHeight = padY + nameH + 2 + hpH + padY + 3;

        int bx = sx - boxWidth / 2;
        int by = sy - boxHeight;

        int teamColor = ColorHelper.applyAlpha(
                !(entity instanceof PlayerEntity)
                        ? ClientColors.LIGHT_GRAY
                        : new Color(PlayerUtils.getTeamColor((PlayerEntity) entity)).getRGB(),
                0.72F);

        boolean scaled = Math.abs(distScale - 1.0F) > 0.01F;
        if (scaled) {
            StateManager.pushMatrix();
            StateManager.translatef((float) sx, (float) sy, 0.0F);
            StateManager.scalef(distScale, distScale, 1.0F);
            StateManager.translatef((float) -sx, (float) -sy, 0.0F);
        }

        // Soft rounded drop shadow + smooth rounded background card
        RenderUtils.drawSmoothRoundedRect(bx - 2.0F, by + 1.5F, boxWidth + 4.0F, boxHeight + 3.0F, 8.0F,
                ColorHelper.applyAlpha(ClientColors.BLACK, 0.22F));
        RenderUtils.drawSmoothRoundedRect((float) bx, (float) by, (float) boxWidth, (float) boxHeight, 6.0F, BACKGROUND_COLOR);

        // Crisp bottom health bar inside rounded card
        int hurtOffset = entity instanceof LivingEntity living ? living.hurtTime : 0;
        float barH = 2.5F + hurtOffset * 0.15F;
        float barW = Math.max(0.0F, (boxWidth - 8.0F) * healthPercent);
        if (barW > 1.0F) {
            RenderUtils.drawSmoothRoundedRect((float) bx + 4.0F, (float) (by + boxHeight) - barH - 2.0F, barW, barH, 1.25F, teamColor);
        }

        // Pixel-aligned crisp client font text (zero fractional sub-pixel blur)
        int textX = bx + padX;
        int nameY = by + padY - 1;
        int hpY = nameY + nameH + 1;
        RenderUtils.drawString(nameFont, (float) textX, (float) nameY, name, 0xFFFFFFFF);
        RenderUtils.drawString(hpFont, (float) textX, (float) hpY, healthLabel,
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.88F));

        if (scaled) {
            StateManager.popMatrix();
        }
    }

    /** Far nametag scale: 100% within 10 blocks, shrinking smoothly to 76% by ~28 blocks so text stays razor-crisp. */
    public static float computeFarScale(double distanceBlocks) {
        if (distanceBlocks <= 10.0) return 1.0F;
        double t = Math.min(1.0, (distanceBlocks - 10.0) / 18.0);
        return (float) (1.0 - 0.24 * t);
    }

    /**
     * Distance-adaptive NameTag smoke fill factor:
     * - <= 12 blocks: full visible swirling smoke capsule
     * - 12..20 blocks: smooth linear fade-out
     * - >= 20 blocks: smoke fill hidden completely so distant player names remain razor-legible
     */
    public static float computeSmokeVisibility(double distanceBlocks) {
        if (distanceBlocks <= 12.0) return 1.0F;
        if (distanceBlocks >= 20.0) return 0.0F;
        return (float) ((20.0 - distanceBlocks) / 8.0);
    }

    /**
     * Jello Next (NG) Dynamic-Island-inspired NameTag:
     * - Close range: concentric swirling smoke capsule + crisp artistic display font
     * - Medium/Far range: automatically switches from thin artistic font to hi-DPI 2x-supersampled bold UI font
     *   with pixel-snapped alignment & high-contrast dark pill so distant player names NEVER blur or erode!
     */
    public static void drawAetherisNametagAt(int sx, int sy, String name, float hp, float healthPercent,
                                             int smokeAccentRgb, float distScale, float smokeVisibility) {
        boolean useArtisticFont = smokeVisibility >= 0.35F && distScale >= 0.86F;
        TrueTypeFont nameFont = useArtisticFont ? AetherisPalette.islandArt() : AetherisPalette.labelLg();
        TrueTypeFont hpFont = AetherisPalette.monoSm();
        String hpText = String.format(Locale.US, "%.1f HP", hp);

        float nameW;
        if (useArtisticFont) {
            nameW = 0.0F;
            for (int i = 0; i < name.length(); i++) {
                nameW += nameFont.getWidth(String.valueOf(name.charAt(i)));
            }
        } else {
            nameW = nameFont.getWidth(name);
        }
        float hpW = hpFont.getWidth(hpText);

        float inset = 3.5F;
        float pillH = 30.0F;
        float badgeH = pillH - inset * 2.0F; // 23px -> exact concentric radius R_in = 11.5 = R_out (15) - 3.5!
        float badgeW = Math.max(46.0F, nameW + 20.0F);
        float pillW = Math.round(inset + badgeW + 9.0F + hpW + 13.0F);
        float bx = Math.round(sx - pillW * 0.5F);
        float by = Math.round(sy - pillH - 4.0F);

        boolean scaled = Math.abs(distScale - 1.0F) > 0.01F;
        if (scaled) {
            StateManager.pushMatrix();
            StateManager.translatef((float) sx, (float) sy, 0.0F);
            StateManager.scalef(distScale, distScale, 1.0F);
            StateManager.translatef((float) -sx, (float) -sy, 0.0F);
        }

        // 1) Outer frosted glass stadium pill respecting unified HUD BG Color, Alpha & Blur Strength
        AetherisPalette.drawAcrylicPanel(bx, by, pillW, pillH, pillH * 0.5F,
                VisualThemeModule.hudBgRgb(), VisualThemeModule.hudBgAlphaFactor(),
                0, 0.0F, 0.0F, 0.30F, true);

        // 2) Concentric inner swirling smoke capsule ONLY when close (hidden at distance to guarantee readability!)
        float badgeX = bx + inset;
        float badgeY = by + inset;
        if (smokeVisibility > 0.02F) {
            float nameFrac = Math.max(0.18F, Math.min(0.88F, (nameW + 6.0F) / Math.max(1.0F, badgeW)));
            float u0 = (1.0F - nameFrac) * 0.5F;
            AetherisPalette.drawSmokePillWithTextZone(badgeX, badgeY, badgeW, badgeH, badgeH * 0.5F,
                    smokeAccentRgb, 0.94F * smokeVisibility, (name.hashCode() & 0xFF) * 0.07F,
                    u0, 0.20F, 1.0F - u0, 0.80F);
        } else {
            // High-contrast dark well at long distance so crisp bold UI font stands out against bright sky or terrain
            RenderUtils.drawSmoothRoundedRect(badgeX, badgeY, badgeW, badgeH, badgeH * 0.5F,
                    AetherisPalette.rgba(0x0B0E14, 0.42F));
        }

        // 3) Player name: close range uses artistic gleam font; far range uses razor-sharp hi-DPI bold UI font
        float nameMidY = Math.round(badgeY + badgeH * 0.5F);
        if (useArtisticFont) {
            float timeSec = (System.nanoTime() % 86_400_000_000_000L) / 1_000_000_000.0F;
            float gleamPos = ((timeSec * 0.58F) % 1.6F) * (name.length() + 3.0F) - 1.5F;
            float curX = badgeX + (badgeW - nameW) * 0.5F;
            for (int i = 0; i < name.length(); i++) {
                String ch = String.valueOf(name.charAt(i));
                float cw = nameFont.getWidth(ch);
                float gx = Math.round(curX + cw * 0.5F);
                curX += cw;
                if (ch.equals(" ")) continue;
                float distChar = Math.abs(i - gleamPos);
                float gleam = (float) Math.exp(-distChar * distChar * 0.55);
                RenderUtils.drawString(nameFont, gx, nameMidY + 1.0F, ch,
                        AetherisPalette.rgba(0x0B0E14, 0.64F), FontAlignment.CENTER, FontAlignment.CENTER);
                int col = AetherisPalette.lerpRgba(0xF4F7FC, 0xFFFFFF, gleam, 0.98F);
                RenderUtils.drawString(nameFont, gx, nameMidY, ch, col, FontAlignment.CENTER, FontAlignment.CENTER);
            }
        } else {
            float centerX = Math.round(badgeX + badgeW * 0.5F);
            RenderUtils.drawString(nameFont, centerX, nameMidY, name,
                    0xFFFFFFFF, FontAlignment.CENTER, FontAlignment.CENTER);
        }

        // 4) Right-side HP readout cleanly color-coded by health ratio
        int hpRgb = healthPercent > 0.60F ? 0x8CE0AE : (healthPercent > 0.30F ? 0xE8C978 : 0xEB848E);
        float hpMidX = badgeX + badgeW + 9.0F + hpW * 0.5F;
        float hpMidY = by + pillH * 0.5F;
        RenderUtils.drawString(hpFont, hpMidX, hpMidY, hpText,
                AetherisPalette.rgba(hpRgb, 0.96F), FontAlignment.CENTER, FontAlignment.CENTER);

        // 5) Lower-right health strip (smoke fill when close, crisp solid bar when far)
        float barX = badgeX + badgeW + 9.0F;
        float barY = by + pillH - 5.2F;
        float barW = hpW;
        float barH = 2.2F;
        RenderUtils.drawSmoothRoundedRect(barX, barY, barW, barH, 1.1F, AetherisPalette.rgba(0xFFFFFF, 0.12F));
        if (healthPercent > 0.01F) {
            float fillW = Math.max(barH, barW * healthPercent);
            if (smokeVisibility > 0.05F) {
                AetherisPalette.drawSmokePill(barX, barY, fillW, barH, 1.1F, hpRgb, 0.94F * smokeVisibility, 1.7F);
            } else {
                RenderUtils.drawSmoothRoundedRect(barX, barY, fillW, barH, 1.1F, AetherisPalette.rgba(hpRgb, 0.92F));
            }
        }

        if (scaled) {
            StateManager.popMatrix();
        }
    }
}