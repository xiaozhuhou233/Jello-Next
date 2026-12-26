package io.github.sst.remake.util.game.net;

import com.viaversion.viafabricplus.ViaFabricPlus;
import com.viaversion.viafabricplus.api.ViaFabricPlusBase;
import com.viaversion.viafabricplus.api.settings.AbstractSetting;
import com.viaversion.viafabricplus.api.settings.type.VersionedBooleanSetting;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.network.ClientConnection;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Safe bridge to the bundled ViaFabricPlus 4.4.x runtime so Jello UI and combat modules
 * can inspect or switch protocol versions (e.g. 1.8.9) without hard-crashing if absent.
 */
public final class ViaUtils {
    private ViaUtils() {
    }

    private static ViaFabricPlusBase impl() {
        try {
            return ViaFabricPlus.getImpl();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean isLoaded() {
        return impl() != null;
    }

    /**
     * Returns the active protocol version for the current server connection if connected,
     * falling back to ViaFabricPlus's globally selected target version.
     */
    public static ProtocolVersion getActiveProtocolVersion() {
        ViaFabricPlusBase vfp = impl();
        if (vfp == null) return null;
        try {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc != null && mc.getNetworkHandler() != null) {
                ClientConnection connection = mc.getNetworkHandler().getConnection();
                if (connection != null) {
                    ProtocolVersion connVersion = vfp.getTargetVersion(connection);
                    if (connVersion != null) return connVersion;
                }
            }
            return vfp.getTargetVersion();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static ProtocolVersion getTargetVersion() {
        ViaFabricPlusBase vfp = impl();
        if (vfp == null) return null;
        try {
            return vfp.getTargetVersion();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * True when the current connection (or selected target version) is Minecraft 1.8.x or older,
     * where classic sword blocking and 1.8 combat mechanics apply.
     */
    public static boolean isLegacy18() {
        ProtocolVersion version = getActiveProtocolVersion();
        return version != null && version.olderThanOrEqualTo(ProtocolVersion.v1_8);
    }

    public static boolean isOlderThan19() {
        return isLegacy18();
    }

    public static boolean isOlderOrEqual(ProtocolVersion version) {
        ProtocolVersion active = getActiveProtocolVersion();
        return active != null && version != null && active.olderThanOrEqualTo(version);
    }

    public static boolean isNewerOrEqual(ProtocolVersion version) {
        ProtocolVersion active = getActiveProtocolVersion();
        if (active == null) return true; // native 1.21.11
        return version != null && active.newerThanOrEqualTo(version);
    }

    /**
     * True when the active protocol supports the 1.21.5+ BLOCKS_ATTACKS item component
     * (native 1.21.5+ or ViaFabricPlus translating <= 1.8.9 swords into BLOCKS_ATTACKS).
     * False on 1.9..1.21.4 protocols where 1.8 servers simulate sword blocking via a temporary offhand shield.
     */
    public static boolean isBlocksAttacksExisting() {
        return isLegacy18() || isNewerOrEqual(ProtocolVersion.v1_21_5);
    }

    public static String getTargetVersionName() {
        ProtocolVersion version = getTargetVersion();
        return version != null ? version.getName() : "1.21.11";
    }

    public static boolean setTargetVersion(ProtocolVersion version) {
        ViaFabricPlusBase vfp = impl();
        if (vfp == null || version == null) return false;
        try {
            vfp.setTargetVersion(version);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean setTargetVersion18() {
        return setTargetVersion(ProtocolVersion.v1_8);
    }

    public static boolean toggle18AndNative() {
        ProtocolVersion current = getTargetVersion();
        if (current != null && current.olderThanOrEqualTo(ProtocolVersion.v1_8)) {
            return setTargetVersion(ProtocolVersion.v1_21_11);
        }
        return setTargetVersion(ProtocolVersion.v1_8);
    }

    public static void openProtocolSelectionScreen(Screen parent) {
        ViaFabricPlusBase vfp = impl();
        if (vfp == null) return;
        try {
            vfp.openProtocolSelectionScreen(parent);
        } catch (Throwable ignored) {
        }
    }

    private static Method blockConnectionsNeighborUpdate;
    private static boolean blockConnectionsLookedUp;

    /**
     * Activates ViaFabricPlus 4.4.x settings that eliminate 1.8.9 partial-block & double-chest
     * desyncs (experimentalBlockConnections is disabled by default in ViaFabricPlus 4.4.15).
     */
    public static boolean applyLegacy18CompatSettings(boolean enableBlockConnections) {
        if (!isLoaded()) return false;
        boolean applied = false;
        try {
            Class<?> generalClass = Class.forName("com.viaversion.viafabricplus.settings.impl.GeneralSettings");
            Object general = generalClass.getField("INSTANCE").get(null);
            applied |= setBooleanSetting(generalClass, general, "experimentalBlockConnections", enableBlockConnections);
        } catch (Throwable ignored) {
        }
        try {
            Class<?> debugClass = Class.forName("com.viaversion.viafabricplus.settings.impl.DebugSettings");
            Object debug = debugClass.getField("INSTANCE").get(null);
            // AUTO_INDEX (0) activates each fix automatically when connected to <= 1.8.9 without affecting 1.21.11.
            applied |= setVersionedSettingAuto(debugClass, debug, "legacyPaneOutlines");
            applied |= setVersionedSettingAuto(debugClass, debug, "disableSequencing");
            applied |= setVersionedSettingAuto(debugClass, debug, "executeInputsSynchronously");
            applied |= setVersionedSettingAuto(debugClass, debug, "alwaysTickClientPlayer");
        } catch (Throwable ignored) {
        }
        return applied;
    }

    /**
     * Triggers ViaFabricPlus's 1.12.2-and-below neighbor block connection refresh (double chests,
     * stairs, walls, fences, glass panes, iron bars, fence gates, doors) after server block updates.
     */
    public static void refreshLegacyBlockConnections(WorldView world, BlockPos pos) {
        if (world == null || pos == null || !isOlderOrEqual(ProtocolVersion.v1_12_2)) return;
        try {
            if (!blockConnectionsLookedUp) {
                blockConnectionsLookedUp = true;
                Class<?> cls = Class.forName("com.viaversion.viafabricplus.features.block.connections.BlockConnectionsEmulation1_12_2");
                blockConnectionsNeighborUpdate = cls.getMethod("updateChunkNeighborConnections", WorldView.class, BlockPos.class);
            }
            if (blockConnectionsNeighborUpdate != null) {
                blockConnectionsNeighborUpdate.invoke(null, world, pos);
            }
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean setBooleanSetting(Class<?> owner, Object instance, String fieldName, boolean value) {
        try {
            Field f = owner.getField(fieldName);
            Object setting = f.get(instance);
            if (setting instanceof AbstractSetting<?> abs) {
                AbstractSetting<Boolean> boolSetting = (AbstractSetting<Boolean>) abs;
                if (!Boolean.valueOf(value).equals(boolSetting.getValue())) {
                    boolSetting.setValue(value);
                }
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean setVersionedSettingAuto(Class<?> owner, Object instance, String fieldName) {
        try {
            Field f = owner.getField(fieldName);
            Object setting = f.get(instance);
            if (setting instanceof VersionedBooleanSetting vbs) {
                if (vbs.getValue() == null || vbs.getValue() != VersionedBooleanSetting.AUTO_INDEX) {
                    vbs.setValue(VersionedBooleanSetting.AUTO_INDEX);
                }
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public static void openSettingsScreen(Screen parent) {
        ViaFabricPlusBase vfp = impl();
        if (vfp == null) return;
        try {
            vfp.openSettingsScreen(parent);
        } catch (Throwable ignored) {
        }
    }
}
