package no.elg.infiniteBootleg.core.net

import io.github.oshai.kotlinlogging.Marker
import io.netty.buffer.ByteBufAllocator
import io.netty.channel.Channel
import io.netty.channel.ChannelFuture
import io.netty.channel.ChannelHandler
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelPipeline
import io.netty.channel.ChannelProgressivePromise
import io.netty.channel.ChannelPromise
import io.netty.util.Attribute
import io.netty.util.AttributeKey
import io.netty.util.concurrent.EventExecutor
import no.elg.infiniteBootleg.core.console.logPacket
import no.elg.infiniteBootleg.core.util.IllegalAction
import no.elg.infiniteBootleg.protobuf.Packets.Packet
import java.net.SocketAddress

@Suppress("NOTHING_TO_INLINE", "DEPRECATION")
class ChannelHandlerContextWrapper(val direction: Marker, private val handler: ChannelHandlerContext) : ChannelHandlerContext {

  private fun logPacketWrite(msg: Any) {
    if (msg is Packet) {
      logPacket(direction, msg)
    } else {
      IllegalAction.STACKTRACE.handle {
        "Tried to send a non packet (type: ${msg::class}) toString: $msg"
      }
    }
  }

  @Deprecated("Use Channel#attr(AttributeKey) instead.")
  @IgnorableReturnValue
  override fun <T : Any> attr(key: AttributeKey<T>): Attribute<T> = handler.attr(key)

  @Deprecated("Use Channel#hasAttr(AttributeKey) instead.")
  @IgnorableReturnValue
  override fun <T : Any> hasAttr(key: AttributeKey<T>): Boolean = handler.hasAttr(key)

  @IgnorableReturnValue
  override fun fireChannelRegistered(): ChannelHandlerContext = handler.fireChannelRegistered()

  @IgnorableReturnValue
  override fun fireChannelUnregistered(): ChannelHandlerContext = handler.fireChannelUnregistered()

  @IgnorableReturnValue
  override fun fireChannelActive(): ChannelHandlerContext = handler.fireChannelActive()

  @IgnorableReturnValue
  override fun fireChannelInactive(): ChannelHandlerContext = handler.fireChannelInactive()

  @IgnorableReturnValue
  override fun fireExceptionCaught(cause: Throwable): ChannelHandlerContext = handler.fireExceptionCaught(cause)

  @IgnorableReturnValue
  override fun fireUserEventTriggered(evt: Any): ChannelHandlerContext = handler.fireUserEventTriggered(evt)

  @IgnorableReturnValue
  override fun fireChannelRead(msg: Any): ChannelHandlerContext = handler.fireChannelRead(msg)

  @IgnorableReturnValue
  override fun fireChannelReadComplete(): ChannelHandlerContext = handler.fireChannelReadComplete()

  @IgnorableReturnValue
  override fun fireChannelWritabilityChanged(): ChannelHandlerContext = handler.fireChannelWritabilityChanged()

  @IgnorableReturnValue
  override fun bind(localAddress: SocketAddress): ChannelFuture = handler.bind(localAddress)

  @IgnorableReturnValue
  override fun bind(localAddress: SocketAddress, promise: ChannelPromise): ChannelFuture = handler.bind(localAddress, promise)

  @IgnorableReturnValue
  override fun connect(remoteAddress: SocketAddress): ChannelFuture = handler.connect(remoteAddress)

  @IgnorableReturnValue
  override fun connect(remoteAddress: SocketAddress, localAddress: SocketAddress): ChannelFuture = handler.connect(remoteAddress, localAddress)

  @IgnorableReturnValue
  override fun connect(remoteAddress: SocketAddress, promise: ChannelPromise): ChannelFuture = handler.connect(remoteAddress, promise)

  @IgnorableReturnValue
  override fun connect(remoteAddress: SocketAddress, localAddress: SocketAddress, promise: ChannelPromise): ChannelFuture = handler.connect(remoteAddress, localAddress, promise)

  @IgnorableReturnValue
  override fun disconnect(): ChannelFuture = handler.disconnect()

  @IgnorableReturnValue
  override fun disconnect(promise: ChannelPromise): ChannelFuture = handler.disconnect(promise)

  @IgnorableReturnValue
  override fun close(): ChannelFuture = handler.close()

  @IgnorableReturnValue
  override fun close(promise: ChannelPromise): ChannelFuture = handler.close(promise)

  @IgnorableReturnValue
  override fun deregister(): ChannelFuture = handler.deregister()

  @IgnorableReturnValue
  override fun deregister(promise: ChannelPromise): ChannelFuture = handler.deregister(promise)

  @IgnorableReturnValue
  override fun read(): ChannelHandlerContext = handler.read()

  @IgnorableReturnValue
  inline fun writePacket(msg: Packet): ChannelFuture = write(msg)

  @Deprecated("Unsafe type", replaceWith = ReplaceWith("this.writePacket(msg)"))
  @IgnorableReturnValue
  override fun write(msg: Any): ChannelFuture {
    logPacketWrite(msg)
    return handler.write(msg)
  }

  @IgnorableReturnValue
  inline fun writePacket(msg: Packet, promise: ChannelPromise): ChannelFuture = write(msg, promise)

  @Deprecated("Unsafe type", replaceWith = ReplaceWith("this.writePacket(msg, promise)"))
  @IgnorableReturnValue
  override fun write(msg: Any, promise: ChannelPromise): ChannelFuture {
    logPacketWrite(msg)
    return handler.write(msg, promise)
  }

  @IgnorableReturnValue
  override fun flush(): ChannelHandlerContext = handler.flush()

  @IgnorableReturnValue
  inline fun writeAndFlushPacket(msg: Packet, promise: ChannelPromise): ChannelFuture = writeAndFlush(msg, promise)

  @Deprecated("Unsafe type", replaceWith = ReplaceWith("this.writeAndFlushPacket(msg, promise)"))
  @IgnorableReturnValue
  override fun writeAndFlush(msg: Any, promise: ChannelPromise): ChannelFuture {
    logPacketWrite(msg)
    return handler.writeAndFlush(msg, promise)
  }

  @IgnorableReturnValue
  inline fun writeAndFlushPacket(msg: Packet): ChannelFuture = writeAndFlush(msg)

  @Deprecated("Unsafe type", replaceWith = ReplaceWith("this.writeAndFlushPacket(msg)"))
  @IgnorableReturnValue
  override fun writeAndFlush(msg: Any): ChannelFuture {
    logPacketWrite(msg)
    return handler.writeAndFlush(msg)
  }

  @IgnorableReturnValue
  override fun newPromise(): ChannelPromise = handler.newPromise()

  @IgnorableReturnValue
  override fun newProgressivePromise(): ChannelProgressivePromise = handler.newProgressivePromise()

  @IgnorableReturnValue
  override fun newSucceededFuture(): ChannelFuture = handler.newSucceededFuture()

  @IgnorableReturnValue
  override fun newFailedFuture(cause: Throwable): ChannelFuture = handler.newFailedFuture(cause)

  @IgnorableReturnValue
  override fun voidPromise(): ChannelPromise = handler.voidPromise()

  @IgnorableReturnValue
  override fun channel(): Channel = handler.channel()

  @IgnorableReturnValue
  override fun executor(): EventExecutor = handler.executor()

  @IgnorableReturnValue
  override fun name(): String = handler.name()

  @IgnorableReturnValue
  override fun handler(): ChannelHandler = handler.handler()

  @IgnorableReturnValue
  override fun isRemoved(): Boolean = handler.isRemoved

  @IgnorableReturnValue
  override fun pipeline(): ChannelPipeline = handler.pipeline()

  @IgnorableReturnValue
  override fun alloc(): ByteBufAllocator = handler.alloc()
}
