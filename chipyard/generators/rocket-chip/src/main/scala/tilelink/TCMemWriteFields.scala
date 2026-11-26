package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TCMemWriteFields(
  addressBits: Int,
  beatBytes: Int,
  layout: TagMemoryLayout
) extends Module {
  require(beatBytes >= 8 && isPow2(beatBytes))

  private val beatBits = beatBytes * 8
  private val tagWidth = (beatBytes / 8) * layout.tagBits
  private val beatMask = ~(beatBytes - 1).U(addressBits.W)

  val io = IO(new Bundle {
    val dataAddress = Input(UInt(addressBits.W))
    val tags = Input(UInt(tagWidth.W))
    val tagMask = Input(UInt(tagWidth.W))
    val ttHasAnyTag = Input(Bool())
    val map0HasOtherTag = Input(Bool())

    val ttAddress = Output(UInt(addressBits.W))
    val ttData = Output(UInt(beatBits.W))
    val ttMask = Output(UInt(beatBits.W))

    val map0Address = Output(UInt(addressBits.W))
    val map0Mask = Output(UInt(beatBits.W))
    val map0Data = Output(UInt(beatBits.W))

    val map1Address = Output(UInt(addressBits.W))
    val map1Mask = Output(UInt(beatBits.W))
    val map1Data = Output(UInt(beatBits.W))
  })

  private val bitOffsetWidth = log2Ceil(beatBits)

    val ttBit =
    layout.tagBitOffsetInBeat(
        io.dataAddress, beatBytes
    )(bitOffsetWidth - 1, 0)

    val map0Bit =
    layout.map0BitOffsetInBeat(
        io.dataAddress, beatBytes
    )(bitOffsetWidth - 1, 0)

    val map1Bit =
    layout.map1BitOffsetInBeat(
        io.dataAddress, beatBytes
    )(bitOffsetWidth - 1, 0)

  io.ttAddress := layout.tagBeatAddress(io.dataAddress, beatBytes)
  io.ttData := (io.tags << ttBit)(beatBits - 1, 0)
  io.ttMask := (io.tagMask << ttBit)(beatBits - 1, 0)

  io.map0Address :=
    layout.map0ByteAddress(io.dataAddress) & beatMask
  io.map0Mask := (1.U(beatBits.W) << map0Bit)(beatBits - 1, 0)

  io.map1Address :=
    layout.map1ByteAddress(io.dataAddress) & beatMask
  io.map1Mask := (1.U(beatBits.W) << map1Bit)(beatBits - 1, 0)

  io.map0Data :=
  Mux(io.ttHasAnyTag, io.map0Mask, 0.U(beatBits.W))

  io.map1Data :=
    Mux(
        io.ttHasAnyTag || io.map0HasOtherTag,
        io.map1Mask,
        0.U(beatBits.W)
    )
}
