package de.slikey.effectlib;

import java.util.*;
import java.io.File;
import java.awt.Font;
import java.lang.reflect.Field;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.awt.image.BufferedImage;
import java.lang.reflect.Constructor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Color;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.util.Vector;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.configuration.ConfigurationSection;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import io.papermc.paper.threadedregions.scheduler.AsyncScheduler;
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;

import com.google.common.base.CaseFormat;

import de.slikey.effectlib.util.*;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Dispose the EffectManager if you don't need it anymore.
 *
 * @author Kevin
 *
 */
public class EffectManager implements Disposable {

    private static final List<EffectManager> effectManagers = new ArrayList<>();
    private static final Map<String, Class<? extends Effect>> effectClasses = new ConcurrentHashMap<>();
    private static final Map<Class<? extends Effect>, Constructor<? extends Effect>> constructorCache = new ConcurrentHashMap<>();

    private static final Map<Class<?>, Map<String, FieldMeta>> fieldMetaCache = new ConcurrentHashMap<>();
    private static final Map<String, String> normalizedKeyCache = new ConcurrentHashMap<>();

    private Plugin owningPlugin;
    private Logger logger;
    private Map<Effect, ScheduledTask> effects;
    private ParticleDisplay display;
    private volatile boolean disposed;
    private boolean disposeOnTermination;
    private boolean debug = false;
    private boolean stackTraces = true;
    private int visibleRange = 32;
    private boolean forceShow = true;
    private File imageCacheFolder;
    private Map<String, BufferedImage[]> imageCache;
    private final Set<UUID> ignoredPlayers = new HashSet<>();

    private final AsyncScheduler asyncScheduler;
    private final GlobalRegionScheduler globalRegionScheduler;

    public EffectManager(Plugin owningPlugin) {
        this(owningPlugin, owningPlugin.getLogger());
    }

    public EffectManager(Plugin owningPlugin, Logger logger) {
        if (owningPlugin == null) {
            throw new IllegalArgumentException("EffectManager must be given a valid owning plugin");
        }
        this.owningPlugin = owningPlugin;
        this.logger = logger;

        asyncScheduler = owningPlugin.getServer().getAsyncScheduler();
        globalRegionScheduler = owningPlugin.getServer().getGlobalRegionScheduler();

        imageCacheFolder = new File(owningPlugin.getDataFolder(), "imagecache");
        imageCache = new HashMap<>();
        effects = new ConcurrentHashMap<>();
        disposed = false;
        disposeOnTermination = false;
        effectManagers.add(this);
    }

    public static List<EffectManager> getManagers() {
        return effectManagers;
    }

    public void display(Particle particle, ParticleOptions options, Location center, double range, List<Player> targetPlayers) {
        getDisplay().display(particle, options, center, range, targetPlayers);
    }

    private ParticleDisplay getDisplay() {
        if (display == null) display = new ParticleDisplay();

        display.setManager(this);

        return display;
    }

    public Effect start(String effectClass, ConfigurationSection parameters, Location origin, Entity originEntity) {
        return start(effectClass, parameters, origin, null, originEntity, null, null);
    }

    public Effect start(String effectClass, ConfigurationSection parameters, Entity originEntity) {
        return start(effectClass, parameters, originEntity == null ? null : originEntity.getLocation(), null, originEntity, null, null);
    }

    public Effect start(String effectClass, ConfigurationSection parameters, Location origin) {
        return start(effectClass, parameters, origin, null, null, null, null);
    }

    public Effect start(String effectClass, ConfigurationSection parameters, Location origin, Player targetPlayer){
        return start(effectClass, parameters, new DynamicLocation(origin, null), new DynamicLocation(null, null), (ConfigurationSection)null, targetPlayer);
    }

    /**
     * Start an Effect from a Configuration map of parameters.
     *
     * @param effectClass The name of the Effect class to instantiate. If unqualified, defaults to the de.slikey.effectlib.effect namespace.
     * @param parameters A Configuration-driven map of key/value parameters. Each of these will be applied directly to the corresponding field in the Effect instance.
     * @param origin The origin Location
     * @param target The target Location, only used in some Effects (like LineEffect)
     * @param originEntity The origin Entity, the effect will attach to the Entity's Location
     * @param targetEntity The target Entity, only used in some Effects
     * @param parameterMap A map of parameter values to replace. These must start with the "$" character, values in the parameters map that contain a $key will be replaced with the value in this parameterMap.
     * @return effect or null
     */
    @Deprecated
    public Effect start(String effectClass, ConfigurationSection parameters, Location origin, Location target, Entity originEntity, Entity targetEntity, Map<String, String> parameterMap) {
        return start(effectClass, parameters, new DynamicLocation(origin, originEntity), new DynamicLocation(target, targetEntity), parameterMap);
    }

    /**
     * Start an Effect from a Configuration map of parameters.
     *
     * @param effectClass The name of the Effect class to instantiate. If unqualified, defaults to the de.slikey.effectlib.effect namespace.
     * @param parameters A Configuration-driven map of key/value parameters. Each of these will be applied directly to the corresponding field in the Effect instance.
     * @param origin The origin Location
     * @param target The target Location, only used in some Effects (like LineEffect)
     * @param parameterMap A map of parameter values to replace. These must start with the "$" character, values in the parameters map that contain a $key will be replaced with the value in this parameterMap.
     * @return effect or null
     */
    @Deprecated
    public Effect start(String effectClass, ConfigurationSection parameters, DynamicLocation origin, DynamicLocation target, Map<String, String> parameterMap) {
        return start(effectClass, parameters, origin, target, parameterMap, null);
    }

    public Effect getEffectByClassName(String effectClass) {
        Class<? extends Effect> effectLibClass;
        try {
            // First check the name as given
            effectLibClass = effectClasses.get(effectClass);

            // A shaded manager may provide a fully-qualified path.
            if (effectLibClass == null && !effectClass.contains(".")) {
                effectClass = "de.slikey.effectlib.effect." + effectClass;
                if (!effectClass.endsWith("Effect")) effectClass = effectClass + "Effect";
                effectLibClass = effectClasses.get(effectClass);
            }
            if (effectLibClass == null) {
                effectLibClass = (Class<? extends Effect>) Class.forName(effectClass);
                effectClasses.put(effectClass, effectLibClass);
            }
        } catch (Throwable ex) {
            onError("Error loading EffectLib class: " + effectClass, ex);
            return null;
        }

        Effect effect = null;
        try {
            Constructor<? extends Effect> constructor = constructorCache.get(effectLibClass);
            if (constructor == null) {
                constructor = effectLibClass.getConstructor(EffectManager.class);
                constructorCache.put(effectLibClass, constructor);
            }
            effect = constructor.newInstance(this);
        } catch (Exception ex) {
            onError("Error loading EffectLib class: " + effectClass, ex);
        }

        return effect;
    }

    public void start(Effect effect) {
        if (disposed) throw new IllegalStateException("EffectManager is disposed and not able to accept any effects.");
        if (disposeOnTermination) throw new IllegalStateException("EffectManager is awaiting termination to dispose and not able to accept any effects.");
        // Restarting a running effect: stop its previous task only. Cancelling the effect itself marked the new
        // run as done, so it never played.
        if (effects.containsKey(effect)) removeEffect(effect);
        if (!owningPlugin.isEnabled()) {
            // The effect will never run: end it, so isPlaying() does not stay true.
            effect.cancel();
            return;
        }

        ScheduledTask task = null;

        int period = effect.getPeriod();
        int delay = effect.getDelay();
        if (period <= 0) period = 1;
        if (delay <= 0) delay = 1;

        switch (effect.getType()) {
            case INSTANT -> {
                if (effect.isAsynchronous())
                    task = asyncScheduler.runNow(owningPlugin, scheduledTask -> effect.run());
                else
                    task = globalRegionScheduler.run(owningPlugin, scheduledTask -> effect.run());
            }
            case DELAYED -> {
                if (effect.isAsynchronous())
                    task = asyncScheduler.runDelayed(owningPlugin, scheduledTask -> effect.run(), (effect.getDelay() * 50L), TimeUnit.MILLISECONDS);
                else
                    task = globalRegionScheduler.runDelayed(owningPlugin, scheduledTask -> effect.run(), delay);
            }
            case REPEATING -> {
                if (effect.isAsynchronous())
                    task = asyncScheduler.runAtFixedRate(owningPlugin, scheduledTask -> effect.run(), (effect.getDelay() * 50L), (period * 50L), TimeUnit.MILLISECONDS);
                else
                    task = globalRegionScheduler.runAtFixedRate(owningPlugin, scheduledTask -> effect.run(), delay, period);
            }
        }
        synchronized (this) {
            effect.setStartTime(System.currentTimeMillis());
            effects.put(effect, task);
        }
    }

    /**
     * Runs a task on the main thread: at once when already on it, otherwise on the next tick.
     * Effects run asynchronously by default; use this for world changes such as playing sounds.
     */
    public void runSync(Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
            return;
        }

        Plugin plugin = owningPlugin;
        if (plugin == null || !plugin.isEnabled()) return;
        globalRegionScheduler.run(plugin, scheduledTask -> task.run());
    }

    /**
     * Runs a task on the main thread after a delay.
     */
    public void runSyncLater(Runnable task, long delayTicks) {
        Plugin plugin = owningPlugin;
        if (plugin == null || !plugin.isEnabled()) return;
        globalRegionScheduler.runDelayed(plugin, scheduledTask -> task.run(), Math.max(1, delayTicks));
    }

    public Effect getEffect(String effectClass, ConfigurationSection parameters, DynamicLocation origin, DynamicLocation target, ConfigurationSection parameterMap, Player targetPlayer, String logContext) {
        List<Player> targetPlayers = null;
        if (targetPlayer != null) {
            targetPlayers = new ArrayList<>();
            targetPlayers.add(targetPlayer);
        }
        return getEffect(effectClass, parameters, origin, target, parameterMap, targetPlayers, logContext);
    }

    public Effect getEffect(String effectClass, ConfigurationSection parameters, DynamicLocation origin, DynamicLocation target, ConfigurationSection parameterMap, List<Player> targetPlayers, String logContext) {
        Effect effect = getEffectByClassName(effectClass);
        if (effect == null) return null;

        // Some specific shortcuts
        if (parameters.contains("particle_offset")) {
            parameters.set("particle_offset_x", parameters.get("particle_offset"));
            parameters.set("particle_offset_y", parameters.get("particle_offset"));
            parameters.set("particle_offset_z", parameters.get("particle_offset"));
            parameters.set("particle_offset", null);
        }
        if (parameters.contains("particleOffset")) {
            parameters.set("particleOffsetX", parameters.get("particleOffset"));
            parameters.set("particleOffsetY", parameters.get("particleOffset"));
            parameters.set("particleOffsetZ", parameters.get("particleOffset"));
            parameters.set("particleOffset", null);
        }

        Collection<String> keys = parameters.getKeys(false);
        for (String key : keys) {
            if (key.equals("class")) continue;

            if (!setField(effect, key, parameters, parameterMap, logContext)) return null;
        }

        //entity_effect particle requires a color to work, so lets set a default one
        if (effect.getParticle() == Particle.ENTITY_EFFECT &&
                effect.getColor() == null && effect.getColors() == null) {
            effect.setColor(Color.BLACK);
        }

        effect.initialize();
        if (origin != null) effect.setDynamicOrigin(origin);
        effect.setDynamicTarget(target);

        effect.setTargetPlayers(targetPlayers);

        return effect;
    }

    @Deprecated
    public Effect start(String effectClass, ConfigurationSection parameters, DynamicLocation origin, DynamicLocation target, Map<String, String> parameterMap, Player targetPlayer) {
        ConfigurationSection configMap = null;
        if (parameterMap != null) configMap = ConfigUtils.toStringConfiguration(parameterMap);

        return start(effectClass, parameters, origin, target, configMap, targetPlayer);
    }

    /**
     * Start an effect, possibly using parameter replacement.
     *
     * @param effectClass the effect class to start
     * @param parameters any parameters to pass to the effect
     * @param origin the origin location
     * @param target the target location
     * @param parameterMap a configuration of variables from the parameter config to replace
     * @param targetPlayer The player who should see this effect.
     * @return effect or null
     */
    public Effect start(String effectClass, ConfigurationSection parameters, DynamicLocation origin, DynamicLocation target, ConfigurationSection parameterMap, Player targetPlayer) {
        Effect effect = getEffect(effectClass, parameters, origin, target, parameterMap, targetPlayer);
        if (effect == null) return null;
        effect.start();
        return effect;
    }

    public void cancel(boolean callback) {
        synchronized (this) {
            if (effects == null) return;
            for (Effect effect : effects.keySet()) {
                effect.cancel(callback);
            }
        }
    }

    public void done(Effect effect) {
        synchronized (this) {
            removeEffect(effect);
            if (effect.callback != null && owningPlugin.isEnabled()) Bukkit.getScheduler().runTask(owningPlugin, effect.callback);
            if (disposeOnTermination && effects != null && effects.isEmpty()) dispose();
        }
    }

    public void removeEffect(Effect effect) {
        synchronized (this) {
            if (effects == null) return;
            ScheduledTask existingTask = effects.get(effect);
            if (existingTask != null) existingTask.cancel();
            effects.remove(effect);
        }
    }

    @Override
    public void dispose() {
        synchronized (this) {
            if (disposed) return;
            disposed = true;
            cancel(false);
            effects = null;
            // owningPlugin and logger are kept: an effect still running on another thread may log an error or
            // check the plugin, which used to throw a NullPointerException.
            display = null;
            imageCache = null;
            imageCacheFolder = null;
            effectManagers.remove(this);
        }
    }

    public void disposeOnTermination() {
        synchronized (this) {
            disposeOnTermination = true;
            if (effects != null && effects.isEmpty()) dispose();
        }
    }

    public boolean isDisposed() {
        return disposed;
    }

    public boolean isDisposedOnTermination() {
        return disposeOnTermination;
    }

    public void enableDebug(boolean enable) {
        debug = enable;
    }

    public void enableStackTraces(boolean enable) {
        stackTraces = enable;
    }

    public boolean isDebugEnabled() {
        return debug;
    }

    public void onError(Throwable ex) {
        getLogger().log(Level.SEVERE, "Unexpected EffectLib Error: " + ex.getMessage(), ex);
    }

    public Effect getEffect(String effectClass, ConfigurationSection parameters, DynamicLocation origin, DynamicLocation target, ConfigurationSection parameterMap, List<Player> targetPlayers) {
        return getEffect(effectClass, parameters, origin, target, parameterMap, targetPlayers, "Unknown");
    }

    public Effect getEffect(String effectClass, ConfigurationSection parameters, DynamicLocation origin, DynamicLocation target, ConfigurationSection parameterMap, Player targetPlayer) {
        return getEffect(effectClass, parameters, origin, target, parameterMap, targetPlayer, "Unknown");
    }

    public void onError(String message, Throwable ex) {
        if (stackTraces) getLogger().log(Level.SEVERE, message, ex);
        else getLogger().log(Level.SEVERE, message);
    }

    public Logger getLogger() {
        return logger;
    }

    public Map<Effect, ScheduledTask> getEffects() {
        return effects;
    }

    /**
     * Whether effects that do not set particleForceShow show every particle, even to players with reduced
     * particles in their settings, and further than 32 blocks away when visibleRange is larger. True by default.
     */
    public boolean isForceShow() {
        return forceShow;
    }

    public void setForceShow(boolean forceShow) {
        this.forceShow = forceShow;
    }

    public int getParticleRange() {
        return visibleRange;
    }

    public void setParticleRange(int range) {
        visibleRange = range;
    }

    public Plugin getOwningPlugin() {
        return owningPlugin;
    }

    public void onError(String message) {
        getLogger().log(Level.SEVERE, message);
    }

    private static Map<String, FieldMeta> buildFieldMetaMap(Class<?> effectClass) {
        Map<String, FieldMeta> map = new HashMap<>();
        for (Field field : effectClass.getFields()) {
            map.put(field.getName(), new FieldMeta(field, classifyField(field)));
        }
        return map;
    }

    private static ParameterType classifyField(Field field) {
        Class<?> type = field.getType();
        if (type == Integer.TYPE || type == Integer.class) return ParameterType.INT;
        if (type == Float.TYPE || type == Float.class) return ParameterType.FLOAT;
        if (type == Double.TYPE || type == Double.class) return ParameterType.DOUBLE;
        if (type == Boolean.TYPE || type == Boolean.class) return ParameterType.BOOLEAN;
        if (type == Long.TYPE || type == Long.class) return ParameterType.LONG;
        if (type == Short.TYPE || type == Short.class) return ParameterType.SHORT;
        if (type == Byte.TYPE || type == Byte.class) return ParameterType.BYTE;
        if (type == String.class) return ParameterType.STRING;
        if (type == Color.class) return ParameterType.COLOR;
        if (type == Vector.class) return ParameterType.VECTOR;
        if (type == Particle.class) return ParameterType.PARTICLE;
        if (ConfigurationSection.class.isAssignableFrom(type)) return ParameterType.CONFIGURATION;
        if (Map.class.isAssignableFrom(type)) return ParameterType.MAP;
        if (type.isEnum()) return ParameterType.ENUM;
        if (type == Font.class) return ParameterType.FONT;
        if (type == CustomSound.class) return ParameterType.CUSTOM_SOUND;
        return ParameterType.UNKNOWN;
    }

    private static String normalizeKey(String key) {
        return normalizedKeyCache.computeIfAbsent(key, k -> {
            if (k.indexOf('-') >= 0) k = k.replace('-', '_');
            if (k.indexOf('_') >= 0) k = CaseFormat.LOWER_UNDERSCORE.to(CaseFormat.LOWER_CAMEL, k);
            return k;
        });
    }

    protected boolean setField(Object effect, String originalKey, ConfigurationSection section, ConfigurationSection parameterMap, String logContext) {
        ConfigurationSection fieldSection = section;
        try {
            logContext = logContext == null ? "(?)" : logContext;
            String fieldKey = originalKey;
            String stringValue = section.getString(originalKey);
            if (stringValue == null) {
                onError("Null value for EffectLib property " + originalKey + " of class " + effect.getClass().getSimpleName() + " in " + logContext);
                return false;
            }

            String normalizedKey = normalizeKey(originalKey);

            if (parameterMap != null && stringValue.startsWith("$") && parameterMap.contains(stringValue)) {
                fieldKey = stringValue;
                fieldSection = parameterMap;
            }

            FieldMeta meta = fieldMetaCache.computeIfAbsent(effect.getClass(), EffectManager::buildFieldMetaMap).get(normalizedKey);
            if (meta == null) throw new NoSuchFieldException(normalizedKey);
            Field field = meta.field();

            switch (meta.type()) {
                case INT -> {
                    int intValue = Integer.MAX_VALUE;
                    if (!ConfigUtils.isMaxValue(stringValue)) intValue = fieldSection.getInt(fieldKey);
                    field.set(effect, intValue);
                }
                case FLOAT -> {
                    float floatValue = Float.MAX_VALUE;
                    if (!ConfigUtils.isMaxValue(stringValue)) floatValue = (float) fieldSection.getDouble(fieldKey);
                    field.set(effect, floatValue);
                }
                case DOUBLE -> {
                    double doubleValue = Double.MAX_VALUE;
                    if (!ConfigUtils.isMaxValue(stringValue)) doubleValue = fieldSection.getDouble(fieldKey);
                    field.set(effect, doubleValue);
                }
                case BOOLEAN -> field.set(effect, fieldSection.getBoolean(fieldKey));
                case LONG -> {
                    long longValue = Long.MAX_VALUE;
                    if (!ConfigUtils.isMaxValue(stringValue)) longValue = fieldSection.getLong(fieldKey);
                    field.set(effect, longValue);
                }
                case SHORT -> {
                    short shortValue = Short.MAX_VALUE;
                    if (!ConfigUtils.isMaxValue(stringValue)) shortValue = (short) fieldSection.getInt(fieldKey);
                    field.set(effect, shortValue);
                }
                case BYTE -> {
                    byte byteValue = Byte.MAX_VALUE;
                    if (!ConfigUtils.isMaxValue(stringValue)) byteValue = (byte) fieldSection.getInt(fieldKey);
                    field.set(effect, byteValue);
                }
                case STRING -> field.set(effect, fieldSection.getString(fieldKey));
                case COLOR -> {
                    Color color;
                    try {
                        color = ColorUtils.parse(fieldSection, fieldKey);
                    } catch (IllegalArgumentException e) {
                        // Keep the effect's default color rather than dropping the whole effect.
                        logEffectLoadingProblem(originalKey, effect.getClass(), section, logContext, "invalid color '" + stringValue + "' (" + e.getMessage() + "), keeping the default color");
                        return true;
                    }
                    if (color != null) field.set(effect, color);
                }
                case MAP -> {
                    // Read the key as written: "sub_effect" and "sub-effect" were looked up as "subEffect" and ignored.
                    if (section.isConfigurationSection(originalKey)) {
                        Map<String, Object> map = (Map<String, Object>) field.get(effect);
                        ConfigurationSection subSection = section.getConfigurationSection(originalKey);
                        if (subSection != null) {
                            Set<String> keys = subSection.getKeys(false);
                            for (String mapKey : keys) {
                                map.put(mapKey, subSection.get(mapKey));
                            }
                        }
                    } else {
                        Object raw = section.get(originalKey);
                        if (raw instanceof Map) field.set(effect, raw);
                    }
                }
                case CONFIGURATION -> {
                    ConfigurationSection configSection = ConfigUtils.getConfigurationSection(section, originalKey);
                    if (parameterMap != null) {
                        ConfigurationSection baseConfiguration = configSection;
                        configSection = new MemoryConfiguration();
                        if (baseConfiguration != null) {
                            Set<String> keys = baseConfiguration.getKeys(false);
                            for (String baseKey : keys) {
                                Object baseValue = baseConfiguration.get(baseKey);
                                if (baseValue instanceof String && ((String) baseValue).startsWith("$")) {
                                    String parameterValue = parameterMap.getString((String) baseValue);
                                    baseValue = parameterValue == null ? baseValue : parameterValue;
                                }
                                configSection.set(baseKey, baseValue);
                            }
                        }
                    }
                    field.set(effect, configSection);
                }
                case VECTOR -> {
                    String value = fieldSection.getString(fieldKey);
                    if (value != null) {
                        String[] pieces = value.split(",");
                        double x = pieces.length > 0 ? Double.parseDouble(pieces[0]) : 0;
                        double y = pieces.length > 1 ? Double.parseDouble(pieces[1]) : 0;
                        double z = pieces.length > 2 ? Double.parseDouble(pieces[2]) : 0;
                        field.set(effect, new Vector(x, y, z));
                    }
                }
                case PARTICLE -> {
                    String value = fieldSection.getString(fieldKey);
                    if (value != null) {
                        Particle particle = ParticleUtil.getParticle(value);
                        if (particle == null) {
                            // Keep the effect's default particle rather than dropping the whole effect.
                            logEffectLoadingProblem(originalKey, effect.getClass(), section, logContext, "unknown particle '" + value + "', keeping the default particle");
                            return true;
                        }
                        field.set(effect, particle);
                        // Snowball names give the item particle: show a snowball unless a material is set.
                        if (ParticleUtil.isSnowball(value) && effect instanceof Effect e && e.material == null) e.material = Material.SNOWBALL;
                    }
                }
                case ENUM -> {
                    Class<Enum> enumType = (Class<Enum>) field.getType();
                    String value = fieldSection.getString(fieldKey);
                    if (value != null) field.set(effect, Enum.valueOf(enumType, value.toUpperCase()));
                }
                case FONT -> field.set(effect, Font.decode(fieldSection.getString(fieldKey)));
                case CUSTOM_SOUND -> field.set(effect, new CustomSound(fieldSection.getString(fieldKey)));
                default -> {
                    logEffectLoadingError(originalKey, effect.getClass(), fieldSection, logContext);
                    return false;
                }
            }

            return true;
        } catch (Exception ex) {
            if (ex instanceof NoSuchFieldException) return true;
            logEffectLoadingError(originalKey, effect.getClass(), fieldSection, logContext, ex);
        }
        return false;
    }

    private void logEffectLoadingError(
            @NotNull String key,
            @NotNull Class<?> effectClass,
            @NotNull ConfigurationSection section,
            @NotNull String logContext) {
        logEffectLoadingError(key, effectClass, section, logContext, null);
    }

    /**
     * Logs a configuration problem the effect recovers from, in the same format as other property errors.
     */
    private void logEffectLoadingProblem(
            @NotNull String key,
            @NotNull Class<?> effectClass,
            @NotNull ConfigurationSection section,
            @NotNull String logContext,
            @NotNull String problem) {
        onError("Error assigning EffectLib property: '" + key + "' of class: '" + effectClass.getSimpleName() + "' in: '" + section.getCurrentPath() + "' (" + logContext + "): " + problem);
    }

    private void logEffectLoadingError(
            @NotNull String key,
            @NotNull Class<?> effectClass,
            @NotNull ConfigurationSection section,
            @NotNull String logContext,
            @Nullable Throwable throwable) {
        onError("Error assigning EffectLib property: '" + key + "' of class: '" + effectClass.getSimpleName() + "' in: '" + section.getCurrentPath() + "' (" + logContext + ")" + (throwable == null ? "" : ": " + throwable.getMessage()), throwable);
    }

    public static void disposeAll() {
        Iterator<EffectManager> i = effectManagers.iterator();
        while (i.hasNext()) {
            EffectManager em = i.next();
            i.remove();
            em.dispose();
        }
    }

    public void setImageCacheFolder(File folder) {
        imageCacheFolder = folder;
    }

    public File getImageCacheFolder() {
        return imageCacheFolder;
    }

    public void loadImage(final String fileName, final ImageLoadCallback callback) {
        if (disposed || !owningPlugin.isEnabled()) return;

        BufferedImage[] images = imageCache.get(fileName);
        if (images != null) {
            callback.loaded(images);
            return;
        }

        owningPlugin.getServer().getScheduler().runTaskAsynchronously(owningPlugin,
                new ImageLoadTask(this, fileName, images1 -> {
                    // The download may end after the plugin was disabled or this manager disposed.
                    if (disposed || !owningPlugin.isEnabled()) return;
                    owningPlugin.getServer().getScheduler().runTask(owningPlugin, () -> {
                        if (disposed) return;
                        imageCache.put(fileName, images1);
                        callback.loaded(images1);
                    });
                }));
    }

    public void registerEffectClass(String key, Class<? extends Effect> effectClass) {
        effectClasses.put(key, effectClass);
    }

    public boolean isPlayerIgnored(Player player) {
        return ignoredPlayers.contains(player.getUniqueId());
    }

    public void ignorePlayer(Player player, boolean ignore) {
        if (ignore) ignoredPlayers.add(player.getUniqueId());
        else ignoredPlayers.remove(player.getUniqueId());
    }

    public boolean isVisiblePlayer(Player player, Location center, double distanceSquared) {
        if (isPlayerIgnored(player)) return false;
        if (player.getWorld() != center.getWorld()) return false;
        if (player.getLocation().distanceSquared(center) > distanceSquared) return false;
        return true;
    }

    public List<Player> getVisiblePlayers(Location center, double range) {
        double squared = range * range;
        List<Player> visible = new ArrayList<>();
        for (final Player player : Bukkit.getOnlinePlayers()) {
            if (isVisiblePlayer(player, center, squared)) {
                visible.add(player);
            }
        }
        return visible;
    }

    private record FieldMeta(Field field, ParameterType type) {

    }

    private enum ParameterType {
        INT, FLOAT, DOUBLE, BOOLEAN, LONG, SHORT, BYTE,
        STRING, COLOR, VECTOR, PARTICLE, ENUM,
        CONFIGURATION, MAP, FONT, CUSTOM_SOUND, UNKNOWN
    }

}
