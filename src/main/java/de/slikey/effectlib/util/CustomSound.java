package de.slikey.effectlib.util;

import java.util.Objects;
import java.util.ArrayList;
import java.util.Collection;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.bukkit.Sound;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

public class CustomSound {
    private Sound sound;
    private String customSound;
    private float volume = 1.0f;
    private float pitch = 1.0f;
    private int range = 0;

    public CustomSound(Sound sound) {
        this.sound = sound;
        this.customSound = null;
    }

    /**
     * Format: <soundName>,<volume>,<pitch>,<range>
     */
    public CustomSound(String key) {
        if (key != null && !key.isEmpty()) {
            String[] pieces = key.split(",");
            String soundName = pieces[0];

            if (soundName.indexOf('.') < 0) {
                try {
                    sound = Sound.valueOf(soundName.toUpperCase());
                } catch (Exception ex) {
                    sound = null;
                    customSound = soundName;
                }
            } else {
                customSound = soundName;
            }

            if (pieces.length > 1) {
                try {
                    volume = Float.parseFloat(pieces[1]);
                } catch (Exception ex) {
                    volume = 1;
                }
            }

            if (pieces.length > 2) {
                try {
                    pitch = Float.parseFloat(pieces[2]);
                } catch (Exception ex) {
                    pitch = 1;
                }
            }

            if (pieces.length > 3) {
                try {
                    range = Integer.parseInt(pieces[3]);
                } catch (Exception ex) {
                    range = 0;
                }
            }
        }
    }

    public boolean isCustom() {
        return sound == null;
    }

    public String getCustomSound() {
        return customSound;
    }

    public Sound getSound() {
        return sound;
    }

    public float getVolume() {
        return volume;
    }

    public float getPitch() {
        return pitch;
    }

    public void setVolume(float volume) {
        this.volume = volume;
    }

    public void setPitch(float pitch) {
        this.pitch = pitch;
    }

    public void stop(Player player) {
		if (sound != null) stopSound(null, player, sound);
		if (customSound != null && !customSound.isEmpty()) stopSound(null, player, customSound);
    }

    @Override
    public int hashCode() {
        return Objects.hash(sound, customSound, volume, pitch, range);
    }

    @Override
    public boolean equals(Object other) {
        // Was inverted: two sounds were equal when they differed.
        if (!(other instanceof CustomSound otherSound)) return false;

        return Objects.equals(sound, otherSound.sound)
            && Objects.equals(customSound, otherSound.customSound)
            && Float.compare(volume, otherSound.volume) == 0
            && Float.compare(pitch, otherSound.pitch) == 0
            && range == otherSound.range;
    }

    public int getRange() {
        return range;
    }

    public void play(Plugin plugin, Location sourceLocation) {
        play(plugin, plugin == null ? null : plugin.getLogger(), sourceLocation);
    }

    public void play(Logger logger, Location sourceLocation, Collection<Player> players) {
        play(logger, sourceLocation, players, true, true);
    }

    public void play(Logger logger, Location sourceLocation, Collection<Player> players, boolean playBuiltin, boolean playCustom) {
        for (Player player : players) {
            if (playCustom && customSound != null) {
                try {
                    playCustomSound(logger, player, sourceLocation, customSound, volume, pitch);
                } catch (Exception ex) {
                    if (logger != null) logger.warning("Failed to play custom sound: " + customSound);
                }
            }
            if (playBuiltin && sound != null) {
                try {
                    player.playSound(sourceLocation, sound, volume, pitch);
                } catch (Exception ex) {
                    if (logger != null) logger.warning("Failed to play sound: " + sound);
                }
            }
        }
    }

    public void play(Plugin plugin, Logger logger, Location sourceLocation) {
        play(plugin, logger, sourceLocation, null);
    }

    public void play(Plugin plugin, Logger logger, Location sourceLocation, Collection<Player> players) {
        if (sourceLocation == null || plugin == null) return;

        // Special-case for legacy behavior of using builtin sound method use
        boolean playBuiltin = range > 0 || players != null;
        if (players == null) {
            if (!playBuiltin) {
                // This is here to match the previous behavior when range = 0, which falls back to the native
                // sound play method
                // A custom sound has no Sound: playing null threw, and the effect with it.
                if (sound != null && sourceLocation.getWorld() != null) {
                    sourceLocation.getWorld().playSound(sourceLocation, sound, volume, pitch);
                }
            }

            players = new ArrayList<>();
            int range = this.range;
            if (range <= 0) range = (int) (volume > 1.0 ? (16.0 * volume) : 16.0);
            int rangeSquared = range * range;
            Collection<? extends Player> allPlayers = plugin.getServer().getOnlinePlayers();
            for (Player player : allPlayers) {
                Location location = player.getLocation();
                if (location.getWorld() != null) {
                    if (location.getWorld().equals(sourceLocation.getWorld()) && location.distanceSquared(sourceLocation) <= rangeSquared) {
                        players.add(player);
                    }
                }
            }
        }

        play(logger, sourceLocation, players, playBuiltin, true);
    }

    public void play(Plugin plugin, Entity entity) {
        play(plugin, plugin == null ? null : plugin.getLogger(), entity);
    }

    public void play(Plugin plugin, Logger logger, Entity entity) {
        if (entity == null || plugin == null) return;

        Location sourceLocation = entity.getLocation();
        if (customSound != null) {
            try {
                if (range > 0) {
                    int rangeSquared = range * range;
                    Collection<? extends Player> players = plugin.getServer().getOnlinePlayers();
                    for (Player player : players) {
                        Location location = player.getLocation();
                        if (location.getWorld() != null) {
                            if (location.getWorld().equals(sourceLocation.getWorld()) && location.distanceSquared(sourceLocation) <= rangeSquared) {
                                playCustomSound(logger, player, sourceLocation, customSound, volume, pitch);
                            }
                        }
                    }
                } else if (entity instanceof Player) {
                    Player player = (Player) entity;
                    playCustomSound(logger, player, sourceLocation, customSound, volume, pitch);

                }
            } catch (Exception ex) {
                if (logger != null) logger.warning("Failed to play custom sound: " + customSound);
            }
        }

        if (sound != null) {
            try {
                if (entity instanceof Player && range <= 0) {
                    Player player = (Player) entity;
                    player.playSound(sourceLocation, sound, volume, pitch);
                } else if (range > 0 && sourceLocation.getWorld() != null) {
                    sourceLocation.getWorld().playSound(sourceLocation, sound, volume, pitch);
                }
            } catch (Exception ex) {
                if (logger != null) logger.warning("Failed to play sound: " + sound);
            }
        }
    }

    public void setRange(int range) {
        this.range = range;
    }

    public String toString() {
        String soundName = sound == null ? customSound : sound.name();
		if (soundName == null) return "";
        return soundName + "," + volume + "," + pitch + "," + range;
    }

    public static void stopSound(Logger logger, Player player, String sound) {
        try {
            player.stopSound(sound);
        } catch (Exception ex) {
            if (logger != null) logger.log(Level.WARNING, "Failed to stop custom sound: " + sound, ex);
        }
    }

    public static void stopSound(Logger logger, Player player, Sound sound) {
        try {
            player.stopSound(sound);
        } catch (Exception ex) {
            if (logger != null) logger.log(Level.WARNING, "Failed to stop sound: " + sound, ex);
        }
    }

    public static void playCustomSound(Logger logger, Player player, Location location, String sound, float volume, float pitch) {
        try {
            player.playSound(location, sound, volume, pitch);
        } catch (Exception ex) {
            if (logger != null) logger.log(Level.WARNING, "Failed to play custom sound: " + sound, ex);
        }
    }

}
