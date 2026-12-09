package de.slikey.effectlib.effect;

import org.bukkit.Particle;
import org.bukkit.Location;
import org.bukkit.util.Vector;
import org.bukkit.configuration.ConfigurationSection;

import de.slikey.effectlib.Effect;
import de.slikey.effectlib.EffectType;
import de.slikey.effectlib.EffectManager;
import de.slikey.effectlib.util.ConfigUtils;
import de.slikey.effectlib.util.VectorUtils;

public class LineEffect extends Effect {

    /**
     * Should it do a zig zag?
     */
    public boolean isZigZag = false;

    /**
     * Number of zig zags in the line
     */
    public int zigZags = 10;

    /**
     * Direction of zig-zags
     */
    public Vector zigZagOffset = new Vector(0, 0.1, 0);

    /**
     * Relative direction of zig-zags
     */
    public Vector zigZagRelativeOffset = new Vector(0, 0, 0);

    /**
     * Particles per arc
     */
    public int particles = 100;

    /**
     * Length of arc
     * A non-zero value here will use a length instead of the target endpoint
     */
    public double length = 0;

    /**
     * Max length of arc
     * A non-zero value here will use this as the upper bound for the computed length
     */
    public double maxLength = 0;

    /**
     * Sub effect at end.
     * This will play a subeffect at the end location of the line
     */
    private String subEffectAtEndClass = null;
    public ConfigurationSection subEffectAtEnd = null;

    /**
     * Sub effect at end.
     * This will play a subeffect at the end location of the line
     * This effect will also be cached
     */
    private String subEffectAtEndCachedClass = null;
    public ConfigurationSection subEffectAtEndCached = null;

    /**
     * Internal boolean
     */
    protected boolean zag = false;

    /**
     * Internal counter
     */
    protected int step = 0;

    /**
     * Internal effectAtEnd instance
     */
    protected Effect effectAtEndCached = null;

    public LineEffect(EffectManager effectManager) {
        super(effectManager);
        type = EffectType.REPEATING;
        particle = Particle.FLAME;
        period = 1;
        iterations = 1;
    }

    @Override
    public void reset() {
        super.reset();
        step = 0;
        if (effectAtEndCached != null) {
            effectAtEndCached.cancel();
            effectAtEndCached = null;
        }
    }

    @Override
    public void onRun() {
        Location location = getLocation();
        Location target;

        if (location == null) {
            cancel();
            return;
        }

        if (length > 0) target = location.clone().add(location.getDirection().normalize().multiply(length));
        else target = getTarget();

        // zigZags: 0 (or a negative value) used to divide by zero on every run, zigzag or not.
        int amount = zigZags > 0 ? particles / zigZags : particles;
        if (target == null) {
            cancel();
            return;
        }
        Vector link = target.toVector().subtract(location.toVector());
        float length = (float) link.length();
        if (maxLength > 0) length = (float) Math.min(length, maxLength);

        // Origin and target at the same place: normalizing would give NaN coordinates.
        if (link.lengthSquared() > 0) link.normalize();

        if (particles <= 0) return;

        float ratio = length / particles;
        Vector v = link.multiply(ratio);
        Location loc = location.clone().subtract(v);
        Vector rel;

        for (int i = 0; i < particles; i++) {
            if (isZigZag) {
                rel = VectorUtils.rotateVector(zigZagRelativeOffset, loc);
                if (zag) {
                    loc.add(rel);
                    loc.add(zigZagOffset);
                } else {
                    loc.subtract(rel);
                    loc.subtract(zigZagOffset);
                }
            }
            if (step >= amount) {
                zag = !zag;
                step = 0;
            }
            step++;
            loc.add(v);
            display(particle, loc);
        }

        if (subEffectAtEndClass != null) effectManager.start(subEffectAtEndClass, subEffectAtEnd, loc);
        if (subEffectAtEndCachedClass != null && effectAtEndCached == null) effectAtEndCached = effectManager.start(subEffectAtEndCachedClass, subEffectAtEndCached, loc);
    }

    @Override
    protected void initialize() {
        super.initialize();

        if (subEffectAtEnd != null) {
            subEffectAtEndClass = ConfigUtils.getString(subEffectAtEnd, "subEffectAtEndClass");
        }

        if (subEffectAtEndCached != null) {
            subEffectAtEndCachedClass = ConfigUtils.getString(subEffectAtEndCached, "subEffectAtEndCachedClass");
        }
    }

}
