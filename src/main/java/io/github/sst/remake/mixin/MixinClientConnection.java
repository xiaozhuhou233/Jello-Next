package io.github.sst.remake.mixin;

import io.github.sst.remake.event.impl.game.net.ReceivePacketEvent;
import io.github.sst.remake.event.impl.game.net.SendPacketEvent;
import io.github.sst.remake.util.game.net.PacketUtils;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.packet.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientConnection.class)
public class MixinClientConnection {
    @Inject(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/packet/Packet;)V", at = @At("HEAD"), cancellable = true)
    private void injectBeforeHandle(ChannelHandlerContext channelHandlerContext, Packet<?> packet, CallbackInfo ci) {
        if (PacketUtils.shouldBypassReceive()) return;
        if (((ClientConnection)(Object)this).getSide() != net.minecraft.network.NetworkSide.CLIENTBOUND) return;
        ReceivePacketEvent event = new ReceivePacketEvent(packet);
        event.call();

        if (event.cancelled)
            ci.cancel();
    }

    @Inject(method = "send(Lnet/minecraft/network/packet/Packet;Lio/netty/channel/ChannelFutureListener;Z)V", at = @At("HEAD"), cancellable = true)
    private void injectBeforeIsOpen(Packet<?> packet, io.netty.channel.ChannelFutureListener callback, boolean flush, CallbackInfo ci) {
        if (PacketUtils.shouldBypassEvent()) return;
        if (((ClientConnection)(Object)this).getSide() != net.minecraft.network.NetworkSide.CLIENTBOUND) return;
        SendPacketEvent event = new SendPacketEvent(packet);
        event.call();

        if (event.cancelled)
            ci.cancel();
    }
}