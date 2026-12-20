package dev.hyperslice.client.mixin;

import dev.hyperslice.client.ClientHyper;
import net.minecraft.client.network.OtherClientPlayerEntity;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {
    /**
     * Other players' vanilla positions are expressed in *their* slice space, which means nothing in ours. They are drawn
     * from their synchronised 4D positions instead (see EntitySliceRenderer).
     */
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private void hyperslice$hideForeignSliceSpace(Entity entity, Frustum frustum, double x, double y, double z,
                                                  CallbackInfoReturnable<Boolean> cir) {
        if (ClientHyper.active && entity instanceof OtherClientPlayerEntity) cir.setReturnValue(false);
    }
}
