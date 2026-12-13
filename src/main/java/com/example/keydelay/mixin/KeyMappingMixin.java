package com.example.keydelay.mixin;

import com.example.keydelay.KeyDelayHandler;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyMapping.class)
public abstract class KeyMappingMixin {
    // KeyMapping.set(Key, boolean): called by the keyboard/mouse handlers on every press and release.
    @Inject(method = "set", at = @At("HEAD"), cancellable = true)
    private static void keydelay$set(InputConstants.Key key, boolean down, CallbackInfo ci) {
        if (KeyDelayHandler.interceptSet(key, down)) {
            ci.cancel();
        }
    }

    // KeyMapping.click(Key): called on every press to count a "click" for consumeClick() users.
    @Inject(method = "click", at = @At("HEAD"), cancellable = true)
    private static void keydelay$click(InputConstants.Key key, CallbackInfo ci) {
        if (KeyDelayHandler.interceptClick(key)) {
            ci.cancel();
        }
    }
}
