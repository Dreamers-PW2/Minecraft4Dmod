package dev.hyperslice.mixin;

import dev.hyperslice.bridge.PhysicsBridge;
import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import net.minecraft.entity.Entity;
import net.minecraft.fluid.Fluid;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Redirects the three places where vanilla asks "what solid/fluid blocks are around this entity" to the 4D world, but only
 * for entities that live in a hyper world (the local player on a client, server players). Every other entity is untouched.
 */
@Mixin(Entity.class)
public abstract class EntityMixin {
    @Shadow protected Object2DoubleMap<TagKey<Fluid>> fluidHeight;

    @Inject(method = "adjustMovementForCollisions(Lnet/minecraft/util/math/Vec3d;)Lnet/minecraft/util/math/Vec3d;",
        at = @At("HEAD"), cancellable = true)
    private void hyperslice$collide(Vec3d movement, CallbackInfoReturnable<Vec3d> cir) {
        Entity self = (Entity) (Object) this;
        PhysicsBridge.Ctx c = PhysicsBridge.ctx(self);
        if (c != null) cir.setReturnValue(PhysicsBridge.collide(self, c, movement));
    }

    @Inject(method = "updateMovementInFluid", at = @At("HEAD"), cancellable = true)
    private void hyperslice$fluid(TagKey<Fluid> tag, double speed, CallbackInfoReturnable<Boolean> cir) {
        Entity self = (Entity) (Object) this;
        PhysicsBridge.Ctx c = PhysicsBridge.ctx(self);
        if (c != null) cir.setReturnValue(PhysicsBridge.fluid(self, c, tag, fluidHeight));
    }

    @Inject(method = "attemptTickInVoid", at = @At("HEAD"), cancellable = true)
    private void hyperslice$noVoidDamage(CallbackInfo ci) {
        // slice space has no vanilla blocks; falling below the vanilla build limit is not "the void"
        if (PhysicsBridge.ctx((Entity) (Object) this) != null) ci.cancel();
    }
}
