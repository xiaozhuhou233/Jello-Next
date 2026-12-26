package io.github.sst.remake.util.game.world.path;

import io.github.sst.remake.util.IMinecraft;
import net.minecraft.util.math.BlockPos;

@SuppressWarnings("DataFlowIssue")
public class PathHelper implements IMinecraft {
    public static boolean isAreaAir(PathNode node) {
        for (long posLong : node.blocksToBreak) {
            BlockPos pos = BlockPos.fromLong(posLong);
            if (!client.world.getBlockState(pos).isAir()) {
                return false;
            }
        }
        return true;
    }

    public static boolean canJump() {
        return client.player.isOnGround()
                && !client.world.getBlockCollisions(client.player, client.player.getBoundingBox().offset(0.0, 1.0, 0.0)).iterator().hasNext();
    }
}
