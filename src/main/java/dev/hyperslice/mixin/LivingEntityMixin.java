package dev.hyperslice.mixin;

import dev.hyperslice.bridge.PhysicsBridge;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    /** Ladders, vines and scaffolding in the 4D world, found through the sliced geometry. */
    @Inject(method = "isClimbing", at = @At("HEAD"), cancellable = true)
    private void hyperslice$climb(CallbackInfoReturnable<Boolean> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        PhysicsBridge.Ctx c = PhysicsBridge.ctx(self);
        if (c != null && !self.isSpectator() && PhysicsBridge.climbing(self, c)) cir.setReturnValue(true);
    }
}
