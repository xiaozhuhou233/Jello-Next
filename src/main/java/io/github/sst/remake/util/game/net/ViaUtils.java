package io.github.sst.remake.util.game.net;

import com.viaversion.viafabricplus.ViaFabricPlus;
import com.viaversion.viafabricplus.api.ViaFabricPlusBase;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.network.ClientConnection;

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

    public static void openSettingsScreen(Screen parent) {
        ViaFabricPlusBase vfp = impl();
        if (vfp == null) return;
        try {
            vfp.openSettingsScreen(parent);
        } catch (Throwable ignored) {
        }
    }
}
