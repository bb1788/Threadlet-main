package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TagMemoryReadSequencer(
  addressBits: Int,
  maxDataBytes: Int,
  beatBytes: Int,
  tagBits: Int,
  layout: TagMemoryLayout
) extends Module {
  require(addressBits > 0)
  require(beatBytes >= 8 && (beatBytes & (beatBytes - 1)) == 0)
  require(maxDataBytes >= beatBytes && maxDataBytes % beatBytes == 0)
  require(tagBits > 0 && 8 % tagBits == 0)

  private val beatBits = beatBytes * 8
  private val maxDataBeats = maxDataBytes / beatBytes
  private val maxTagBeats =
    (beatBits - 1 + maxDataBeats * (beatBytes / 8) * tagBits +
      beatBits - 1) / beatBits
  private val lgSizeWidth = log2Ceil(log2Ceil(maxDataBytes) + 1)
  private val countWidth = log2Ceil(maxTagBeats + 1)

  val io = IO(new Bundle {
    val start = Flipped(Decoupled(new Bundle {
      val address = UInt(addressBits.W)
      val lgSize = UInt(lgSizeWidth.W)
    }))
    val tagGetAddress = Decoupled(UInt(addressBits.W))
    val tagResponse = Flipped(Decoupled(UInt(beatBits.W)))
    val tagBeat = Decoupled(UInt(beatBits.W))
    val startBit = Output(UInt(log2Ceil(beatBits).W))
    val done = Output(Bool())
  })

  val sIdle :: sSend :: sWait :: sDone :: Nil = Enum(4)
  val state = RegInit(sIdle)

  val firstAddress = Reg(UInt(addressBits.W))
  val firstBit = Reg(UInt(log2Ceil(beatBits).W))
  val needed = Reg(UInt(countWidth.W))
  val current = RegInit(0.U(countWidth.W))

  io.start.ready := state === sIdle
  io.tagGetAddress.valid := state === sSend
  io.tagGetAddress.bits :=
    firstAddress + (current << log2Ceil(beatBytes))

  io.tagBeat.valid :=
    (state === sWait) && io.tagResponse.valid
  io.tagBeat.bits := io.tagResponse.bits
  io.tagResponse.ready :=
    (state === sWait) && io.tagBeat.ready

  io.startBit := firstBit
  io.done := state === sDone

  when(io.start.fire) {
    val requestBytes = 1.U << io.start.bits.lgSize
    val words = (requestBytes + 7.U) >> 3
    val tagBitsNeeded = words * tagBits.U
    val bitOffset =
      layout.tagBitOffsetInBeat(io.start.bits.address, beatBytes)
    val tagBeatsNeeded =
      (bitOffset + tagBitsNeeded + (beatBits - 1).U) >>
        log2Ceil(beatBits)

    assert(io.start.bits.lgSize <= log2Ceil(maxDataBytes).U)
    assert((io.start.bits.address & (requestBytes - 1.U)) === 0.U,"Tag read address must align to the request size")
    assert(io.start.bits.address >= layout.memBase.U)
    assert(io.start.bits.address + requestBytes <= layout.tagBase.U)
    assert(tagBeatsNeeded > 0.U)
    assert(tagBeatsNeeded <= maxTagBeats.U)

    firstAddress :=
      layout.tagBeatAddress(io.start.bits.address, beatBytes)
    firstBit := bitOffset
    needed := tagBeatsNeeded
    current := 0.U
    state := sSend
  }

  when(state === sSend && io.tagGetAddress.fire) {
    state := sWait
  }

  when(state === sWait && io.tagResponse.fire) {
    when(current === needed - 1.U) {
      state := sDone
    }.otherwise {
      current := current + 1.U
      state := sSend
    }
  }

  when(state === sDone) {
    state := sIdle
  }
}
