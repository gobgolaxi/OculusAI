package me.everyone.oculusai.check.engine.physics;

import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.world.EnvironmentSnapshot;
import org.bukkit.GameMode;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Vanilla Minecraft movement physics simulator.
 * Predicts horizontal speed ceilings and vertical gravity/jump trajectories across
 * ground, air, ice, ceilings, water, lava, climbables, and potion effects.
 */
public final class SimulationEngine {

    private static final Attribute GRAVITY_ATTRIBUTE = gravityAttribute();
    private static final PotionEffectType SPEED_TYPE = PotionEffectType.getByName("SPEED");
    private static final PotionEffectType SLOW_TYPE = PotionEffectType.getByName("SLOW");
    private static final PotionEffectType SLOWNESS_TYPE = PotionEffectType.getByName("SLOWNESS");
    private static final PotionEffectType JUMP_TYPE = PotionEffectType.getByName("JUMP");
    private static final PotionEffectType JUMP_BOOST_TYPE = PotionEffectType.getByName("JUMP_BOOST");
    private static final PotionEffectType DOLPHINS_GRACE_TYPE = PotionEffectType.getByName("DOLPHINS_GRACE");
    private static final PotionEffectType LEVITATION_TYPE = PotionEffectType.getByName("LEVITATION");
    private static final PotionEffectType SLOW_FALLING_TYPE = PotionEffectType.getByName("SLOW_FALLING");

    public MovementPrediction predict(Player player, CheckState state) {
        if (player == null || !player.isOnline()) {
            return MovementPrediction.exemptPrediction();
        }
        boolean gliding = player.isGliding();
        var chest = player.getInventory().getChestplate();
        boolean equipmentTransition = state.updateElytraEquipment(chest != null
                && chest.getType() == org.bukkit.Material.ELYTRA);
        boolean glideTransition = state.updateGliding(gliding);

        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) {
            return MovementPrediction.exemptPrediction();
        }
        if (player.isFlying() || player.getAllowFlight() || !player.hasGravity()
                || player.isInsideVehicle() || player.isRiptiding()
                || state.isPluginMotionExempt()) {
            return MovementPrediction.exemptPrediction();
        }

        if (!state.environmentMatches(state.movementPosition(player.getWorld()), System.nanoTime())) {
            return MovementPrediction.exemptPrediction();
        }
        EnvironmentSnapshot env = state.environment();

        if (equipmentTransition || glideTransition) {
            return MovementPrediction.exemptPrediction();
        }

        // Anti-Knockback check runs even during velocityExemptTicks (which is when KB is expected!)
        double kbDeficit = state.tickKnockbackCheck(env);
        if (kbDeficit > 0.14D) {
            return new MovementPrediction(
                    false, "antikb",
                    0.0D, kbDeficit, kbDeficit,
                    state.deltaY(), state.deltaY(), 0.0D
            );
        }

        if (state.isExemptMovement()) {
            return MovementPrediction.exemptPrediction();
        }
        double actualH = state.horizontalSpeed();
        double actualDy = state.deltaY();
        double lastDy = state.lastDeltaY();
        double walkScale = Math.max(1.0D, player.getWalkSpeed() / 0.2D);

        if (gliding) {
            // No acknowledged rocket entity lifecycle yet: do not guess a boost envelope.
            if (state.hasFireworkBoost() || env.nearWall() || env.nearGround()
                    || env.underCeiling() || env.inWater() || env.inLava()
                    || env.inWebOrSlowBlock() || env.onClimbable()
                    || effectAmplifier(player, LEVITATION_TYPE) >= 0) {
                return MovementPrediction.exemptPrediction();
            }
            boolean slow = effectAmplifier(player, SLOW_FALLING_TYPE) >= 0;
            double gravity = PhysicsConstants.GRAVITY;
            if (GRAVITY_ATTRIBUTE != null && player.getAttribute(GRAVITY_ATTRIBUTE) != null) {
                gravity = player.getAttribute(GRAVITY_ATTRIBUTE).getValue();
            }
            MovementPhysics.Velocity best = null;
            double error = Double.POSITIVE_INFINITY;
            // Position/look ordering can expose either rotation at the movement boundary.
            for (float[] look : new float[][] {{state.yaw(), state.pitch()}, {state.lastYaw(), state.lastPitch()}}) {
                MovementPhysics.Velocity candidate = MovementPhysics.glide(
                        state.lastDeltaX(), lastDy, state.lastDeltaZ(), look[0], look[1],
                        gravity, slow);
                double distance = Math.hypot(state.deltaX() - candidate.x(), state.deltaZ() - candidate.z())
                        + Math.abs(actualDy - candidate.y());
                if (distance < error) { error = distance; best = candidate; }
            }
            double horizontalError = Math.hypot(state.deltaX() - best.x(), state.deltaZ() - best.z());
            return new MovementPrediction(false, "elytra", Math.hypot(best.x(), best.z()), actualH,
                    Math.max(0.0D, horizontalError - 0.035D), best.y(), actualDy,
                    Math.max(0.0D, Math.abs(actualDy - best.y()) - 0.035D));
        }

        int speedAmp = effectAmplifier(player, SPEED_TYPE);
        int slowAmp = Math.max(effectAmplifier(player, SLOW_TYPE), effectAmplifier(player, SLOWNESS_TYPE));
        int jumpAmp = Math.max(effectAmplifier(player, JUMP_TYPE), effectAmplifier(player, JUMP_BOOST_TYPE));
        boolean slowFalling = effectAmplifier(player, SLOW_FALLING_TYPE) >= 0;
        boolean levitating = effectAmplifier(player, LEVITATION_TYPE) >= 0;
        boolean dolphinsGrace = effectAmplifier(player, DOLPHINS_GRACE_TYPE) >= 0;

        double speedMult = 1.0D;
        if (speedAmp >= 0) {
            speedMult += PhysicsConstants.SPEED_POTION_MULT * (speedAmp + 1);
        }
        if (slowAmp >= 0 && state.groundTicks() > 3) {
            speedMult = Math.max(0.55D, speedMult - PhysicsConstants.SLOWNESS_POTION_MULT * (slowAmp + 1));
        }

        // NEVER trust unbounded cheated lastH: clamp inertia carry-over to max plausible vanilla velocity
        double maxCarry = (env.onIce() || state.iceTicks() > 0)
                ? 1.15D
                : (0.50D * speedMult);
        double lastH = Math.min(state.lastHorizontalSpeed(), maxCarry * walkScale);

        // 1. Bubble column (strong upward/downward currents) -> exempt vertical, loose horizontal
        if (env.inBubbleColumn()) {
            return MovementPrediction.exemptPrediction();
        }

        // 2. Water simulation (strict inside water + flowing water current push; smooth exit grace)
        if (env.inWater()) {
            if (dolphinsGrace) {
                return MovementPrediction.exemptPrediction();
            }
            double swimBase = player.isSwimming() ? 0.265D : PhysicsConstants.WATER_BASE_SPEED;
            double flowBonus = 0.0D;
            if (env.inFlowingWater()) {
                // Allow extra horizontal speed when moving WITH the water current
                double withFlow = state.deltaX() * env.waterFlowX() + state.deltaZ() * env.waterFlowZ();
                if (withFlow > 0.0D) {
                    flowBonus = 0.125D;
                }
                // Check for Anti-WaterPush (standing completely motionless in strong flowing water without wall/sneak)
                boolean motionless = actualH < 0.0025D && Math.abs(actualDy) < 0.0025D
                        && !env.nearWall() && !state.sneaking() && !env.onClimbable();
                int stillTicks = state.tickFlowingWaterStill(motionless);
                if (stillTicks >= 10) {
                    return new MovementPrediction(
                            false, "water_nopush",
                            0.05D, 0.0D, 0.08D,
                            actualDy, actualDy, 0.0D
                    );
                }
            } else {
                state.tickFlowingWaterStill(false);
            }

            double baseWater = (swimBase
                    + PhysicsConstants.WATER_DEPTH_STRIDER_STEP * env.depthStriderLevel())
                    * walkScale * speedMult + flowBonus;
            double inertiaWater = lastH * PhysicsConstants.WATER_DRAG + 0.045D * walkScale + flowBonus * 0.5D;
            double maxH = Math.max(baseWater, inertiaWater) + PhysicsConstants.HORIZONTAL_EPSILON;
            double maxWaterUp = PhysicsConstants.WATER_MAX_UP + 0.14D;
            double vertExcess = (!levitating && actualDy > maxWaterUp)
                    ? (actualDy - maxWaterUp)
                    : 0.0D;
            return new MovementPrediction(
                    false, env.inFlowingWater() ? "water_flow" : "water",
                    maxH, actualH, Math.max(0.0D, actualH - maxH),
                    Math.min(actualDy, maxWaterUp), actualDy, vertExcess
            );
        }
        state.tickFlowingWaterStill(false);
        // Water-exit transition (stepping/hopping out of water onto land): allow normal shore hop without false flags
        if (state.liquidTicks() > 0 && !env.inLava()) {
            double exitMaxH = Math.max(0.38D * walkScale * speedMult, lastH * PhysicsConstants.AIR_FRICTION + 0.05D);
            double exitMaxV = 0.50D + (jumpAmp >= 0 ? 0.1D * (jumpAmp + 1) : 0.0D);
            double vertExcess = (!levitating && actualDy > exitMaxV) ? (actualDy - exitMaxV) : 0.0D;
            return new MovementPrediction(
                    false, "water_exit",
                    exitMaxH, actualH, Math.max(0.0D, actualH - exitMaxH),
                    Math.min(actualDy, exitMaxV), actualDy, vertExcess
            );
        }

        // 2b. Jesus (walking/gliding directly on water/lava surface with dy ~ 0 and no solid support)
        boolean jesusCandidate = env.aboveLiquid() && !env.nearGround() && !env.inBubbleColumn()
                && !env.onClimbable() && !levitating
                && actualH > 0.14D && Math.abs(actualDy) < 0.015D;
        int jesusTicks = state.tickJesus(jesusCandidate);
        if (jesusTicks >= 6) {
            return new MovementPrediction(
                    false, "jesus",
                    0.0D, actualH, 0.0D,
                    -PhysicsConstants.GRAVITY, actualDy, PhysicsConstants.GRAVITY + 0.04D
            );
        }

        // 2c. NoFall (spoofing onGround=true for 2+ ticks while falling fast in midair with no solid block underneath)
        if (state.onGround() && state.lastOnGround() && !env.nearGround() && !env.inWater() && !env.inLava()
                && !env.onClimbable() && !env.inWebOrSlowBlock() && actualDy < -0.35D) {
            return new MovementPrediction(
                    false, "nofall",
                    actualH, actualH, 0.0D,
                    actualDy, actualDy, 0.15D
            );
        }

        // 3. Lava simulation
        if (env.inLava()) {
            double baseLava = PhysicsConstants.LAVA_BASE_SPEED * walkScale * speedMult;
            double inertiaLava = lastH * PhysicsConstants.LAVA_DRAG + 0.035D * walkScale;
            double maxH = Math.max(baseLava, inertiaLava) + PhysicsConstants.HORIZONTAL_EPSILON;
            double vertExcess = (!levitating && actualDy > 0.25D) ? (actualDy - 0.25D) : 0.0D;
            return new MovementPrediction(
                    false, "lava",
                    maxH, actualH, Math.max(0.0D, actualH - maxH),
                    Math.min(actualDy, 0.20D), actualDy, vertExcess
            );
        }

        // 4. Climbable simulation (ladders, vines, scaffolding)
        if (env.onClimbable() || state.climbTicks() > 0) {
            double maxH = Math.max(
                    PhysicsConstants.CLIMBABLE_MAX_HORIZONTAL * walkScale * speedMult,
                    lastH * PhysicsConstants.AIR_FRICTION + 0.04D
            ) + PhysicsConstants.HORIZONTAL_EPSILON;
            double maxClimbUp = PhysicsConstants.CLIMBABLE_MAX_UP + (jumpAmp >= 0 ? 0.1D * (jumpAmp + 1) : 0.0D);
            double vertExcess = (!levitating && actualDy > maxClimbUp + 0.06D)
                    ? (actualDy - maxClimbUp)
                    : 0.0D;
            return new MovementPrediction(
                    false, "climb",
                    maxH, actualH, Math.max(0.0D, actualH - maxH),
                    Math.min(actualDy, maxClimbUp), actualDy, vertExcess
            );
        }

        // 5. Standard Ground / Ice / SoulSpeed / Air physics
        double baseH = PhysicsConstants.BASE_WALK_SPEED * walkScale * speedMult;
        if (env.onSoulBlock() && env.soulSpeedLevel() > 0) {
            baseH *= 1.0D + 0.3D + 0.105D * env.soulSpeedLevel();
        }

        // KeepSprint check: attacking a player while sprinting on ground must apply vanilla 0.6x slowdown
        // and drop sprint; only flag when player keeps full sprint speed (>0.268 b/t) AND stays sprinting on ground.
        double preAttackH = state.consumeAttackSlowdown();
        if (preAttackH > 0.255D && state.onGround() && state.lastOnGround() && state.sprinting()
                && !env.onIce() && state.iceTicks() == 0
                && !env.nearStairsOrSlab() && state.stairsTicks() == 0) {
            double ksCap = 0.268D * walkScale * speedMult;
            if (actualH > ksCap) {
                return new MovementPrediction(
                        false, "keepsprint",
                        ksCap, actualH, actualH - ksCap,
                        actualDy, actualDy, 0.0D
                );
            }
        }

        // Strict NoSlow check (eating/drinking/blocking/bow on ground + air)
        boolean usingNow = state.isActivelyUsingItem() || isUsingItem(player);
        if (usingNow && !env.onIce() && state.iceTicks() == 0) {
            double useBase = 0.105D * walkScale * speedMult + PhysicsConstants.HORIZONTAL_EPSILON;
            double useCeiling = state.onGround()
                    ? (state.groundTicks() >= 3 ? useBase : Math.max(useBase, lastH * 0.546D + 0.032D * walkScale * speedMult))
                    : Math.max(useBase, Math.min(0.185D * walkScale * speedMult, lastH * 0.91D + 0.008D * walkScale * speedMult));
            if (actualH > useCeiling) {
                return new MovementPrediction(
                        false, "noslow",
                        useCeiling, actualH, actualH - useCeiling,
                        actualDy, actualDy, 0.0D
                );
            }
        }

        // Strict SneakSpeed check (vanilla sneak = 0.30 + 0.15 * SwiftSneak level)
        if (state.sneaking() && state.onGround() && state.groundTicks() >= 2
                && !env.onIce() && state.iceTicks() == 0 && !env.onSoulBlock()) {
            double sneakFactor = 0.30D + 0.15D * swiftSneakLevel(player);
            double sneakSteady = (0.221D * sneakFactor + 0.014D) * walkScale * speedMult;
            double sneakCeiling = state.groundTicks() >= 4
                    ? sneakSteady
                    : Math.max(sneakSteady, lastH * 0.546D + 0.042D * walkScale * speedMult);
            if (actualH > sneakCeiling) {
                return new MovementPrediction(
                        false, "sneak_speed",
                        sneakCeiling, actualH, actualH - sneakCeiling,
                        actualDy, actualDy, 0.0D
                );
            }
        }

        // Camera-relative movement check (OmniSprint / Backward-Sprint / Sideways-Sprint):
        // Vanilla sprinting is ONLY possible moving forward relative to camera yaw.
        // Pure backward or sideways movement is capped at vanilla walk speed (~0.2158..0.221 b/t).
        double yawRad = Math.toRadians(state.yaw());
        double fwdX = -Math.sin(yawRad);
        double fwdZ = Math.cos(yawRad);
        double forwardDot = actualH > 1.0E-6D
                ? (state.deltaX() * fwdX + state.deltaZ() * fwdZ) / actualH
                : 1.0D;
        double sideDot = actualH > 1.0E-6D
                ? Math.abs((state.deltaX() * fwdZ - state.deltaZ() * fwdX) / actualH)
                : 0.0D;
        double yawChange = Math.abs(Math.IEEEremainder(state.yaw() - state.lastYaw(), 360.0D));

        if (!env.onIce() && state.iceTicks() == 0 && !env.onSoulBlock()
                && !env.nearStairsOrSlab() && state.stairsTicks() == 0
                && yawChange < 18.0D) {
            if (state.onGround() && state.groundTicks() >= 2 && forwardDot < 0.35D) {
                double maxNonForward = 0.222D * walkScale * speedMult;
                if (actualH > maxNonForward + PhysicsConstants.HORIZONTAL_EPSILON) {
                    return new MovementPrediction(
                            false, "omnisprint",
                            maxNonForward, actualH, actualH - maxNonForward,
                            actualDy, actualDy, 0.0D
                    );
                }
            } else if (!state.onGround() && state.airTicks() >= 2 && forwardDot < -0.25D) {
                double maxBackAir = Math.max(0.235D * walkScale * speedMult, lastH * PhysicsConstants.AIR_FRICTION + 0.021D * walkScale * speedMult);
                if (actualH > maxBackAir + PhysicsConstants.HORIZONTAL_EPSILON) {
                    return new MovementPrediction(
                            false, "omnisprint_air",
                            maxBackAir, actualH, actualH - maxBackAir,
                            actualDy, actualDy, 0.0D
                    );
                }
            }
        }

        boolean jumpedThisTick = !state.onGround() && state.lastOnGround() && actualDy > 0.0D;
        boolean justLanded = state.onGround() && !state.lastOnGround();
        if (jumpedThisTick) {
            baseH += PhysicsConstants.SPRINT_JUMP_BOOST * walkScale;
        } else if (justLanded) {
            // Landing tick preserves prior air horizontal speed
            baseH = Math.max(baseH, lastH * PhysicsConstants.AIR_FRICTION + 0.05D * walkScale);
        }
        if (env.underCeiling() || state.ceilingTicks() > 0) {
            baseH += PhysicsConstants.CEILING_JUMP_BOOST * walkScale;
        }
        if (env.nearStairsOrSlab() || state.stairsTicks() > 0) {
            baseH += 0.22D * walkScale;
        }

        // Slipperiness inertia:
        // - Ice: friction * 0.91 (~0.89)
        // - Air / first 3 ticks after landing: 0.91 (prevents sprint-jump landing false positives)
        // - Pure flat ground (groundTicks > 3): exact vanilla 0.6 * 0.91 = 0.546
        double friction;
        double accel;
        if (env.onIce() || state.iceTicks() > 0) {
            friction = Math.max(env.groundFriction(), PhysicsConstants.ICE_FRICTION) * PhysicsConstants.AIR_FRICTION;
            accel = 0.075D * walkScale * speedMult;
        } else if (state.onGround() && state.groundTicks() >= 2) {
            friction = env.groundFriction() * PhysicsConstants.AIR_FRICTION;
            accel = 0.1285D * walkScale * speedMult;
        } else {
            friction = PhysicsConstants.AIR_FRICTION; // 0.91
            accel = (state.sprinting() ? PhysicsConstants.AIR_CONTROL_BASE : 0.0205D) * walkScale * speedMult;
        }

        double inertiaH = lastH * friction + accel;
        if (jumpedThisTick) {
            inertiaH += PhysicsConstants.SPRINT_JUMP_BOOST * walkScale;
        }
        if (env.underCeiling() || state.ceilingTicks() > 0) {
            inertiaH += 0.08D * walkScale;
        }
        if (env.nearStairsOrSlab() || state.stairsTicks() > 0) {
            inertiaH += 0.22D * walkScale;
        }

        // In mid-air (airTicks >= 1 and not the jump tick), do NOT floor maxH at ground sprint baseH (0.2873),
        // otherwise air speed cheats can sustain 0.2873+ forever without obeying 0.91 air decay.
        double maxH = (!state.onGround() && !jumpedThisTick && state.airTicks() >= 1)
                ? (inertiaH + PhysicsConstants.HORIZONTAL_EPSILON)
                : (Math.max(baseH, inertiaH) + PhysicsConstants.HORIZONTAL_EPSILON);

        // On steady flat ground (3+ ticks, no ice/stairs/ceiling/soul), cap maxH to exact vanilla ceiling:
        // - Walking (!sprinting): 0.223 b/t
        // - Straight sprint: 0.2835 b/t, Diagonal 45 deg sprint: 0.2890 b/t
        if (state.onGround() && state.groundTicks() >= 3
                && !env.onIce() && state.iceTicks() == 0
                && !env.onSoulBlock() && !env.underCeiling() && state.ceilingTicks() == 0
                && !env.nearStairsOrSlab() && state.stairsTicks() == 0) {
            double flatBase = !state.sprinting()
                    ? 0.223D
                    : (sideDot < 0.18D ? 0.2835D : (PhysicsConstants.BASE_WALK_SPEED + 0.0017D));
            double flatGroundCap = flatBase * walkScale * speedMult;
            maxH = Math.min(maxH, flatGroundCap);
        }
        // Small position updates can include motion accumulated before a position packet.
        double positionAllowance = lastH <= 0.01D ? 0.012D : 0.0D;
        maxH += positionAllowance;
        double offsetH = Math.max(0.0D, actualH - maxH);

        // A speed ceiling alone cannot detect an impossible sideways turn at unchanged speed.
        // Bound the acceleration residual; existing momentum is not camera-relative input.
        boolean stableSurface = !env.nearWall() && !env.underCeiling() && !env.nearStairsOrSlab()
                && !env.onIce() && !env.onSlime() && !env.onSoulBlock() && !env.inWebOrSlowBlock()
                && state.iceTicks() == 0 && state.stairsTicks() == 0 && state.ceilingTicks() == 0
                && !jumpedThisTick && !justLanded
                && ((state.onGround() && state.lastOnGround() && state.groundTicks() > 5)
                    || (!state.onGround() && !state.lastOnGround() && state.airTicks() > 5));
        double strafeOffset = stableSurface ? MovementPhysics.horizontalResidual(
                state.deltaX(), state.deltaZ(), state.lastDeltaX(), state.lastDeltaZ(),
                friction, accel + 0.012D + positionAllowance) : 0.0D;
        offsetH = Math.max(offsetH, strafeOffset);

        // Vertical prediction (Exact Jump Impulse + Two-Sided Airborne Gravity/Fall Speed)
        double expectedJumpDy = PhysicsConstants.JUMP_IMPULSE
                + (jumpAmp >= 0 ? PhysicsConstants.JUMP_BOOST_STEP * (jumpAmp + 1) : 0.0D);
        double predictedDy = actualDy;
        double verticalExcess = 0.0D;
        String ctx = state.onGround() ? (env.onIce() ? "ice" : "ground") : "air";

        if (strafeOffset > 0.028D) ctx = "strafe";

        if (!levitating && !env.onSlime() && !env.inWebOrSlowBlock()) {
            if (jumpedThisTick && !env.nearStairsOrSlab() && !env.underCeiling()) {
                // Exact vanilla jump impulse check: catches HighJump AND LowHop/MiniJump
                if (actualDy > expectedJumpDy + 0.018D) {
                    predictedDy = expectedJumpDy;
                    verticalExcess = actualDy - expectedJumpDy;
                    ctx = "jump_high";
                } else if (actualDy > 0.035D && actualDy < expectedJumpDy - 0.038D) {
                    predictedDy = expectedJumpDy;
                    verticalExcess = expectedJumpDy - actualDy;
                    ctx = "jump_low";
                }
            } else if (state.onGround() || state.lastOnGround() || env.nearGround() || env.nearStairsOrSlab()) {
                // On ground or stepping up stairs/slabs (max vanilla step height 0.6)
                double groundMaxUp = Math.max(expectedJumpDy, env.nearStairsOrSlab() ? 0.62D : expectedJumpDy + 0.025D);
                if (actualDy > groundMaxUp + PhysicsConstants.VERTICAL_EPSILON) {
                    predictedDy = expectedJumpDy;
                    verticalExcess = actualDy - groundMaxUp;
                    ctx = "jump_fast";
                }
            } else if (state.airTicks() >= 2 && !env.underCeiling()
                    && !env.aboveLiquid()
                    && !state.isSetbackLocked(System.currentTimeMillis())) {
                // Pure mid-air gravity step starting from airTick 2 (catches Fly/Hover/AirJump/Glide/FastFall)
                double effectiveLastDy = Math.abs(lastDy) < 0.003D ? 0.0D : lastDy;
                double baseGravity = PhysicsConstants.GRAVITY;
                if (GRAVITY_ATTRIBUTE != null && player.getAttribute(GRAVITY_ATTRIBUTE) != null) {
                    baseGravity = player.getAttribute(GRAVITY_ATTRIBUTE).getValue();
                }
                double gravity = slowFalling
                        ? Math.min(baseGravity, PhysicsConstants.SLOW_FALLING_GRAVITY)
                        : baseGravity;
                predictedDy = (effectiveLastDy - gravity) * PhysicsConstants.VERTICAL_DRAG;
                if (slowFalling && predictedDy < -0.0784D) {
                    predictedDy = -0.0784D;
                }
                boolean freshGravityStep = state.airTicks() <= 2
                        && Math.abs(actualDy - (-gravity * PhysicsConstants.VERTICAL_DRAG)) < 0.025D;
                boolean stationaryFreeze = Math.abs(actualDy) < 1.0E-4D
                        && actualH < 1.0E-4D
                        && state.airTicks() <= 10;
                if (!freshGravityStep && !stationaryFreeze && actualDy > predictedDy + 0.014D) {
                    verticalExcess = actualDy - predictedDy;
                    ctx = "fall_slow";
                } else if (actualDy < -0.10D && actualDy < predictedDy - 0.025D) {
                    verticalExcess = predictedDy - actualDy;
                    ctx = "fall_fast";
                }
            }
        }

        return new MovementPrediction(
                false,
                ctx,
                maxH,
                actualH,
                offsetH,
                predictedDy,
                actualDy,
                verticalExcess
        );
    }

    private static Attribute gravityAttribute() {
        // Attribute names differ across the supported Bukkit versions.
        for (String name : new String[] {"GRAVITY", "GENERIC_GRAVITY"}) {
            try { return (Attribute) Attribute.class.getField(name).get(null); }
            catch (ReflectiveOperationException ignored) { }
        }
        return null;
    }

    private static int effectAmplifier(Player player, PotionEffectType type) {
        if (type == null) {
            return -1;
        }
        PotionEffect effect = player.getPotionEffect(type);
        return effect == null ? -1 : effect.getAmplifier();
    }

    private static final org.bukkit.enchantments.Enchantment SWIFT_SNEAK =
            org.bukkit.enchantments.Enchantment.getByName("SWIFT_SNEAK");

    private static int swiftSneakLevel(Player player) {
        if (SWIFT_SNEAK == null) return 0;
        var legs = player.getInventory().getLeggings();
        return legs == null ? 0 : Math.min(3, Math.max(0, legs.getEnchantmentLevel(SWIFT_SNEAK)));
    }

    private static final java.lang.reflect.Method GET_ITEM_IN_USE = findItemInUseMethod();

    private static java.lang.reflect.Method findItemInUseMethod() {
        try {
            return Player.class.getMethod("getItemInUse");
        } catch (NoSuchMethodException absent) {
            return null;
        }
    }

    private static boolean isUsingItem(Player player) {
        try {
            if (player.isHandRaised() || player.isBlocking()) {
                return true;
            }
            return GET_ITEM_IN_USE != null && GET_ITEM_IN_USE.invoke(player) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
