package com.minedew.fishing.mixin;

import com.minedew.fishing.access.MinedewFishingHookAccess;
import com.minedew.fishing.encounter.FishingEncounterManager;
import com.minedew.fishing.encounter.MinigameTuning;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minedew.fishing.fish.HookedCatch;
import com.minedew.fishing.fish.TheVoid;
import com.minedew.fishing.hud.MinigameHud;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Server-authoritative bite detection and encounter lifecycle glue for {@link FishingHook}.
 * Uses vanilla's own {@code nibble} countdown (the same signal that gates vanilla's catch roll in
 * {@code retrieve()}) as the authoritative "something is biting" event, rather than guessing from
 * bobber physics.
 *
 * <p>{@code nibble} is also the hook-set window itself. Vanilla sets it on the same tick it plays
 * the splash, spawns the bubble burst and flips {@code DATA_BITING}, which is what pulls the bobber
 * under and keeps it under until the countdown ends. Handing that number to the encounter makes the
 * window and the cue the same thing, and means the mod does not have to draw a telegraph of its own.
 *
 * <p>Once the fight is on, the countdown is held up instead (see
 * {@link MinigameTuning#LINE_TAUT_NIBBLE_TICKS}): the line stays taut for the whole fight, and
 * vanilla cannot start a second bite cycle underneath a fight already in progress.
 *
 * <p>And off the edge of the End, it is what lets a line hang in the void (see {@link TheVoid}).
 * Once a falling bobber has come {@link TheVoid#HANG_DROP} blocks under its cast with nothing below
 * it, the hook is told there is water from a surface just under that height downwards, and nothing
 * else is changed: vanilla's own bobbing, bite timer, bite and fight all run on it as on any water.
 * Only the hook's own two questions in {@code tick} are answered, so nothing else in the world sees
 * water that is not there. A player without Pandorical never hangs: their fishing is vanilla's, and
 * vanilla's reel-in would roll its table off the edge of the End and hand up cod.
 */
@Mixin(FishingHook.class)
public abstract class FishingHookMixin implements MinedewFishingHookAccess {
    @Shadow
    private int nibble;

    @Shadow
    @Final
    private int luck;

    @Shadow
    private int timeUntilHooked;

    @Shadow
    private float fishAngle;

    @Shadow
    private @Nullable Entity hookedIn;

    @Unique
    private int minedew$lastNibble = 0;

    /** The height it was cast from: where it was on its first tick. */
    @Unique
    private double minedew$castY = Double.NaN;

    /** The surface of the void it hangs on; NaN until it does, and for good on any other line. */
    @Unique
    private double minedew$voidSurface = Double.NaN;

    /**
     * Vanilla's gravity on a bobber out of water, which a client watching a hung line still applies:
     * it never hears the line is on anything. Added to the motion it is sent, so it stays put.
     */
    @Unique
    private static final double MINEDEW$CLIENT_GRAVITY = 0.03;

    /** How often the void hums under a hung line, in ticks. */
    @Unique
    private static final int MINEDEW$HUM_TICKS = 80;

    @Override
    public int minedew$luck() {
        return this.luck;
    }

    @Override
    public double minedew$voidSurface() {
        return this.minedew$voidSurface;
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void minedew$noteCast(CallbackInfo ci) {
        if (Double.isNaN(this.minedew$castY)) this.minedew$castY = ((FishingHook) (Object) this).getY();
    }

    /** Below the void's surface, the hook is in water as far as the hook can tell. */
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;getFluidState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/material/FluidState;"))
    private FluidState minedew$voidWater(Level level, BlockPos pos, Operation<FluidState> original) {
        if (pos.getY() < this.minedew$voidSurface) return Fluids.WATER.getSource();
        return original.call(level, pos);
    }

    /**
     * And the water's top is the void's surface, from whichever block the hook is in, so a bobber
     * that plunged a block or two under it is buoyed back up to it as it would be in a lake.
     */
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/material/FluidState;getHeight(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)F"))
    private float minedew$voidHeight(FluidState state, BlockGetter level, BlockPos pos, Operation<Float> original) {
        if (pos.getY() < this.minedew$voidSurface) return (float) (this.minedew$voidSurface - pos.getY());
        return original.call(state, level, pos);
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void minedew$onTick(CallbackInfo ci) {
        FishingHook self = (FishingHook) (Object) this;
        if (self.level().isClientSide()) return;

        Player owner = self.getPlayerOwner();
        if (!(owner instanceof ServerPlayer serverPlayer)) return;

        // Held up before the edge is read, so holding it can never look like a fresh bite
        if (FishingEncounterManager.isFightingWithHook(serverPlayer.getUUID(), self.getId())) {
            this.nibble = Math.max(this.nibble, MinigameTuning.LINE_TAUT_NIBBLE_TICKS);
        }

        ServerLevel level = (ServerLevel) self.level();
        minedew$void(self, level, serverPlayer);

        boolean risingEdge = this.minedew$lastNibble <= 0 && this.nibble > 0;
        this.minedew$lastNibble = this.nibble;

        if (!risingEdge) return;
        if (minedew$overTheVoid()) {
            // Vanilla's splash still plays, the bite's cue; the void answers it with a burst of its own
            level.sendParticles(ParticleTypes.PORTAL, self.getX(), self.getY() + 0.3, self.getZ(), 24, 0.25, 0.3, 0.25, 0.9);
        }
        if (FishingEncounterManager.isPlayerInEncounter(serverPlayer.getUUID())) return;
        // No minigame to run, so no catch to roll: vanilla's own retrieve() rolls it on the reel-in.
        if (!MinigameHud.canRender(serverPlayer)) return;

        ItemStack rod = minedew$rodStack(serverPlayer);
        if (rod == null) return;

        // Roll vanilla's own fishing table now, so the fight's identity and the eventual payout are
        // the same thing rather than two independent rolls that can disagree
        HookedCatch hooked = HookedCatch.roll((ServerLevel) self.level(), serverPlayer, self, rod);
        // this.nibble was set on this very tick, alongside the splash and the bobber going under:
        // it is the full length of the cue, so it is the full length of the hook-set window
        FishingEncounterManager.startEncounter(serverPlayer, self, hooked, this.nibble);
    }

    /**
     * Hang the line if it has just come to rest over the void, and keep a hung one looking like it.
     *
     * <p>The rule, in order: the End; a player who can see the minigame; nothing hooked; the bobber
     * has just dropped below a surface {@link TheVoid#HANG_DROP} blocks under its cast, and not more
     * than two blocks past it, so a bobber that fell past it over an island and then off its edge
     * does not float back up out of the dark; and nothing under it to the bottom of the world.
     */
    @Unique
    private void minedew$void(FishingHook self, ServerLevel level, ServerPlayer owner) {
        if (self.isRemoved()) return;
        if (!minedew$overTheVoid()) {
            if (level.dimension() != Level.END || this.hookedIn != null || Double.isNaN(this.minedew$castY)) return;
            double surface = Mth.floor(this.minedew$castY) - TheVoid.HANG_DROP + 8.0 / 9.0;
            if (self.getY() >= surface || self.getY() < surface - 2) return;
            if (!MinigameHud.canRender(owner) || !TheVoid.bottomless(level, self.blockPosition())) return;
            this.minedew$voidSurface = surface;
            level.playSound(null, self.getX(), surface, self.getZ(), SoundEvents.CHORUS_FRUIT_TELEPORT,
                SoundSource.NEUTRAL, 0.25F, 0.6F);
        }

        // Its client never hears the line is on anything, and keeps letting it fall between the
        // position updates it is sent; told each tick to rise by exactly what it will fall, it holds.
        level.getChunkSource().sendToTrackingPlayers(self, new ClientboundSetEntityMotionPacket(self.getId(),
            self.getDeltaMovement().add(0, MINEDEW$CLIENT_GRAVITY, 0)));

        if (self.getRandom().nextInt(4) == 0) {
            level.sendParticles(ParticleTypes.PORTAL, self.getX(), self.getY() + 0.15, self.getZ(), 2, 0.2, 0.15, 0.2, 0.3);
        }
        // Something coming to the line, where vanilla would draw its wake across the water: the
        // same path, read off the same timer, drawn in the void's colour
        if (this.timeUntilHooked > 0 && this.nibble <= 0) {
            float angle = this.fishAngle * Mth.DEG_TO_RAD;
            double x = self.getX() + Mth.sin(angle) * this.timeUntilHooked * 0.1F;
            double z = self.getZ() + Mth.cos(angle) * this.timeUntilHooked * 0.1F;
            level.sendParticles(ParticleTypes.REVERSE_PORTAL, x, this.minedew$voidSurface, z, 1, 0.05, 0.02, 0.05, 0.0);
        }
        if (self.tickCount % MINEDEW$HUM_TICKS == 0) {
            level.playSound(null, self.getX(), self.getY(), self.getZ(), SoundEvents.BEACON_AMBIENT,
                SoundSource.NEUTRAL, 0.15F, 0.55F);
        }
    }

    @Unique
    private static ItemStack minedew$rodStack(ServerPlayer player) {
        if (player.getMainHandItem().getItem() instanceof FishingRodItem) return player.getMainHandItem();
        if (player.getOffhandItem().getItem() instanceof FishingRodItem) return player.getOffhandItem();
        return null;
    }

    @Inject(method = "remove", at = @At("HEAD"))
    private void minedew$onRemove(Entity.RemovalReason reason, CallbackInfo ci) {
        FishingHook self = (FishingHook) (Object) this;
        if (self.level().isClientSide()) return;

        Player owner = self.getPlayerOwner();
        if (owner instanceof ServerPlayer serverPlayer) {
            FishingEncounterManager.abortIfActive(serverPlayer);
        }
    }
}
