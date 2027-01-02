package com.skyislands.mounts;

import static com.skyislands.mounts.MountSettings.Key.*;

/**
 * How a mount flies. Plain Java, no game: {@code Mounts} gives it the keys and the player's look 20 times a second and puts the entity
 * where this says. Angles are radians in the same way as SkyWhales: x = cos, z = sin. {@code yaw} is where the nose points, {@code way} is
 * where it moves: they only differ in a drift.
 *
 * <p>Meta's mount logic (queue_logic) was not in Drive when this was written. Where hers has the same step, hers wins: put it in here.
 */
public final class MountFlight {

    /** The keys held down right now. */
    public static final class Keys {
        public boolean forward, back, left, right, up, down, boost, drift;
    }

    /** What the picture and the sounds need: all of it goes from 0 to 1, lean from -1 (left) to 1 (right). */
    public record Juice(double speed, double lean, double climb, boolean boosting, boolean drifting, boolean tired) {
    }

    static final double REALIGN = 0.45;            // seconds after a drift until it moves where the nose points
    static final double DRIFT_MIN_SPEED = 0.5;     // of the cruise speed: no drift on the spot
    static final double WALL_LOSS = 0.25;          // of the speed, when a drift ends in a wall
    static final double LOOK_DEAD = Math.toRadians(3);

    static final double STRAFE = 0.6;              // of the cruise speed, to the left and right

    public double x, y, z, yaw, way, speed, side, rise, pitch, bank, energy;
    private double turning;        // radians a second
    private double realign;
    private double clock;
    private boolean drifting, tired;
    private final MountKind kind;
    private final MountSettings set;

    public MountFlight(MountKind kind, MountSettings set, double x, double y, double z, double yaw) {
        this.kind = kind;
        this.set = set;
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = this.way = yaw;
        this.energy = set.get(kind, STAMINA);
    }

    private double s(MountSettings.Key k) {
        return set.get(kind, k);
    }

    /** The shortest way from a to b, between -PI and PI. */
    static double between(double a, double b) {
        double d = (b - a) % (2 * Math.PI);
        if (d > Math.PI) d -= 2 * Math.PI;
        if (d < -Math.PI) d += 2 * Math.PI;
        return d;
    }

    private static double to(double v, double goal, double step) {
        return v < goal ? Math.min(goal, v + step) : Math.max(goal, v - step);
    }

    /**
     * One step. The mount turns to where the player looks, A and D move it sideways. With Alt they steer a drift instead.
     * Standing still it does not follow the look, so the player can look at it from all around.
     * Call {@link #hit} instead of using the new place when there is a block in it.
     */
    public void step(Keys k, double look, double dt) {
        clock += dt;
        boolean sideways = k.left != k.right && !k.drift;
        boolean moving = k.forward || k.back || k.up || k.down || sideways;
        // ---- energy
        double full = s(STAMINA);
        if (!moving && speed < 0.5) energy = Math.min(full, energy + s(REST) * dt);
        else energy -= dt * (k.boost && k.forward && !tired ? 2 : 1) + (drifting ? s(DRIFT_COST) * dt : 0);
        if (energy <= 0) {
            energy = 0;
            tired = true;
        } else if (energy >= full * 0.2) tired = false;     // no flutter between tired and not tired
        // ---- turning: a heavy wheel needs longer to answer
        double max = Math.toRadians(s(TURN)), w = s(WEIGHT), aim = between(yaw, look);
        boolean parked = !k.forward && !k.back && !sideways && Math.abs(speed) < 0.5;
        double want = k.drift && k.left != k.right ? (k.right ? max : -max) : parked || Math.abs(aim) < LOOK_DEAD ? 0 : Math.max(-max, Math.min(max, aim * 4));
        boolean slide = k.drift && !tired && speed > s(CRUISE) * DRIFT_MIN_SPEED && Math.abs(want) > max * (drifting ? 0.08 : 0.3);   // once it slides it keeps sliding: no flutter
        if (drifting && !slide) realign = REALIGN;
        drifting = slide;
        if (drifting) want *= s(DRIFT_TURN);
        double answer = Math.min(1, dt / (0.04 + w * 0.045));
        turning += (want - turning) * answer;
        yaw += turning * dt;
        // ---- where it moves
        if (drifting) {
            way += between(way, yaw) * Math.min(1, dt * (1 - s(DRIFT_SLIDE)) * 3);
        } else if (realign > 0) {
            way += between(way, yaw) * Math.min(1, dt / realign);
            realign -= dt;
        } else way += between(way, yaw) * Math.min(1, dt * (22 - w * 1.5));        // a quick swerve: the heavy ones swing out a little
        // ---- speed
        double goal = k.forward == k.back ? 0 : k.back ? -s(CRUISE) * 0.3 : k.boost && !tired ? s(BOOST) : s(CRUISE);
        if (tired) goal = Math.min(goal, s(CRUISE) * 0.6);
        speed = to(speed, goal, (Math.abs(goal) > Math.abs(speed) ? s(ACCELERATION) : s(DECELERATION)) * dt);
        side = to(side, sideways ? (k.right ? 1 : -1) * s(CRUISE) * (tired ? STRAFE / 2 : STRAFE) : 0, s(ACCELERATION) * dt);
        // ---- height
        double climb = k.up == k.down ? 0 : k.up ? s(UP) : -s(DOWN);
        if (tired) climb = k.down ? climb : -Math.max(0.6, 11 - s(GLIDE)) * 0.5;       // sinks softly, a good glider slower: never a fall
        if (y >= s(ALTITUDE) && climb > 0) climb = 0;
        rise = to(rise, climb, s(ACCELERATION) * 1.2 * dt);
        if (y >= s(ALTITUDE) && rise > 0) rise = 0;
        x += (Math.cos(way) * speed - Math.sin(yaw) * side) * dt;
        z += (Math.sin(way) * speed + Math.cos(yaw) * side) * dt;
        y += rise * dt;
        // ---- leaning and nose, only for the eye
        double soft = Math.min(1, dt * 6);
        bank += (Math.toRadians(s(BANK)) * Math.max(-1, Math.min(1, turning / max + 0.5 * side / s(CRUISE) / STRAFE)) - bank) * soft;
        pitch += (Math.toRadians(s(PITCH)) * Math.max(-1, Math.min(1, rise / s(UP))) - pitch) * soft;
    }

    /** There is a block in the new place: back to the old one. It stops against it, and a drift loses some speed. */
    public void hit(double oldX, double oldY, double oldZ) {
        x = oldX;
        y = oldY;
        z = oldZ;
        speed *= drifting ? 1 - WALL_LOSS : 0.5;
        side = 0;
        if (drifting) realign = REALIGN;
        drifting = false;
        rise = 0;
    }

    /** Added to the height that is shown, never to the real one: it floats up and down when it stands still. */
    public double bob() {
        double still = 1 - Math.min(1, Math.abs(speed) / Math.max(1, s(CRUISE)));
        return s(BOB) * still * Math.sin(clock * 2 * Math.PI * s(BOB_SPEED));
    }

    public Juice juice() {
        double max = Math.toRadians(s(TURN));
        return new Juice(Math.min(1, Math.abs(speed) / s(BOOST)), Math.max(-1, Math.min(1, turning / max)),
                Math.max(-1, Math.min(1, rise / s(UP))), speed > s(CRUISE) + 0.1, drifting, tired);
    }

    public boolean drifting() {
        return drifting;
    }

    public boolean tired() {
        return tired;
    }
}
