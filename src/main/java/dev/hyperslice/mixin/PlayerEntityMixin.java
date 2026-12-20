package dev.hyperslice.mixin;

import dev.hyperslice.bridge.PhysicsBridge;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerEntity.class)
public abstract class PlayerEntityMixin {
    @Shadow protected abstract boolean clipAtLedge();

    /** Crouching must not walk you off a ledge of the *sliced* terrain. */
    @Inject(method = "adjustMovementForSneaking", at = @At("HEAD"), cancellable = true)
    private void hyperslice$sneak(Vec3d movement, MovementType type, CallbackInfoReturnable<Vec3d> cir) {
        PlayerEntity self = (PlayerEntity) (Object) this;
        PhysicsBridge.Ctx c = PhysicsBridge.ctx(self);
        if (c == null) return;
        boolean edge = !self.getAbilities().flying && (type == MovementType.SELF || type == MovementType.PLAYER)
            && clipAtLedge() && (self.isOnGround() || self.fallDistance < self.getStepHeight());
        cir.setReturnValue(edge ? PhysicsBridge.sneak(self, c, movement) : movement);
    }
}
