package de.slikey.effectlib.util;

import java.util.List;

import org.bukkit.World;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.block.data.BlockData;

import de.slikey.effectlib.EffectManager;

public class ParticleDisplay {

    private EffectManager manager;

    public void display(Particle particle, ParticleOptions options, Location center, double range, List<Player> targetPlayers) {
        try {
            if (targetPlayers == null) {
                double squared = range * range;
                for (Player player : Bukkit.getOnlinePlayers()) {
                    if (!manager.isVisiblePlayer(player, center, squared)) continue;

                    playerDisplay(particle, options, center, player);
                }
                return;
            }

            for (Player player : targetPlayers) {
                if (manager.isPlayerIgnored(player)) continue;

                playerDisplay(particle, options, center, player);
            }

        } catch (Exception ex) {
            if (manager != null) manager.onError("Failed to display particle " + particle.getKey() + " (data type: " + particle.getDataType().getSimpleName() + "): " + ex.getMessage(), ex);
        }
    }

    private void playerDisplay(Particle particle, ParticleOptions options, Location center, Player player) {
        player.spawnParticle(particle, center, options.amount(), options.offsetX(), options.offsetY(), options.offsetZ(), options.speed(), options.resolve(particle), options.forceShow());

        displayFakeBlock(player, center, options);
    }

    protected void displayFakeBlock(Player player, Location center, ParticleOptions options) {
        BlockData blockData = options.blockData();
        if (blockData == null) return;

        Location blockLocation = center.toBlockLocation();
        // Effects run asynchronously by default: the world is read and the restore scheduled on the main thread.
        manager.runSync(() -> {
            if (!canSeeBlock(player, blockLocation)) return;

            Block block = blockLocation.getBlock();
            if (!block.isPassable() && !block.isEmpty()) return;

            player.sendBlockChange(blockLocation, blockData);
            manager.runSyncLater(() -> {
                if (canSeeBlock(player, blockLocation)) player.sendBlockChange(blockLocation, blockLocation.getBlock().getBlockData());
            }, options.blockDuration());
        });
    }

    /**
     * Whether the player is in the block's world and the block's chunk is loaded, so reading it loads nothing.
     */
    private static boolean canSeeBlock(Player player, Location blockLocation) {
        World world = blockLocation.getWorld();
        return world != null
            && player.isOnline()
            && player.getWorld().equals(world)
            && world.isChunkLoaded(blockLocation.getBlockX() >> 4, blockLocation.getBlockZ() >> 4);
    }

    public void setManager(EffectManager manager) {
        this.manager = manager;
    }

}
