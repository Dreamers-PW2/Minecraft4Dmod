package dev.hyperslice.client.mixin;

import dev.hyperslice.client.ClientHyper;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {
    /** Attacks/mining target the sliced geometry, not the (empty) vanilla world. */
    @Inject(method = "doAttack", at = @At("HEAD"), cancellable = true)
    private void hyperslice$attack(CallbackInfoReturnable<Boolean> cir) {
        if (ClientHyper.interceptAttack()) cir.setReturnValue(true);
    }

    @Inject(method = "doItemUse", at = @At("HEAD"), cancellable = true)
    private void hyperslice$use(CallbackInfo ci) {
        if (ClientHyper.interceptUse()) ci.cancel();
    }
}
