package dev.hyperslice.client.mixin;

import dev.hyperslice.client.ClientHyper;
import dev.hyperslice.client.KeyBinds;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mouse.class)
public abstract class MouseMixin {
    /** Hold R (rebindable) + scroll: rotate the slice instead of changing the hotbar slot. */
    @Inject(method = "onMouseScroll", at = @At("HEAD"), cancellable = true)
    private void hyperslice$scroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (ClientHyper.active && KeyBinds.ROTATE.isPressed() && MinecraftClient.getInstance().currentScreen == null) {
            ClientHyper.onScroll(vertical != 0 ? vertical : horizontal);
            ci.cancel();
        }
    }
}
