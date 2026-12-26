package dev.arrowtrails.mixin;

import dev.arrowtrails.Railgun;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public class ExplosionMixin {
	@Inject(method = "handleExplosion", at = @At("TAIL"))
	private void arrowtrails$record(ClientboundExplodePacket packet, CallbackInfo ci) {
		Railgun.onExplosion(packet.center(), packet.radius());
	}
}
