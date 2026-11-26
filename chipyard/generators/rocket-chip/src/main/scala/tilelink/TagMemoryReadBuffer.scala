package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TagMemoryReadBuffer(
  maxDataBytes: Int,
  beatBytes: Int,
  tagBits: Int
) extends Module {
  require(beatBytes >= 8 && (beatBytes & (beatBytes - 1)) == 0)
  require(maxDataBytes > 0 && maxDataBytes % beatBytes == 0)
  require(tagBits > 0 && 8 % tagBits == 0)

  private val beatBits = beatBytes * 8
  private val tagsPerDataBeat = (beatBytes / 8) * tagBits
  private val maxDataBeats = maxDataBytes / beatBytes

  // In the worst case, tags begin near the end of a tag beat.
  private val maxTagBeats =
    (beatBits - 1 + maxDataBeats * tagsPerDataBeat +
      beatBits - 1) / beatBits

  val io = IO(new Bundle {
    val clear = Input(Bool())
    val tagIn = Flipped(Decoupled(UInt(beatBits.W)))
    val startBit = Input(UInt(log2Ceil(beatBits).W))
    val dataBeatIndex = Input(UInt(log2Ceil(maxDataBeats).W))
    val tagOut = Output(UInt(tagsPerDataBeat.W))
    val tagValid = Output(Bool())
  })

  private val stored = RegInit(VecInit(
    Seq.fill(maxTagBeats)(0.U(beatBits.W))
  ))
  private val storedCount =
    RegInit(0.U(log2Ceil(maxTagBeats + 1).W))

  io.tagIn.ready := !io.clear && (storedCount < maxTagBeats.U)

  when(io.clear) {
    storedCount := 0.U
  }.elsewhen(io.tagIn.fire) {
    stored(storedCount) := io.tagIn.bits
    storedCount := storedCount + 1.U
  }

  val tagPosition =
    io.startBit + io.dataBeatIndex * tagsPerDataBeat.U
  val tagBeatIndex = tagPosition >> log2Ceil(beatBits)
  val bitWithinBeat = tagPosition(log2Ceil(beatBits) - 1, 0)

  io.tagValid :=
    (io.dataBeatIndex < maxDataBeats.U) &&
    (tagBeatIndex < storedCount)

  io.tagOut := TagMemoryBeatCodec.extract(
    stored(tagBeatIndex),
    bitWithinBeat,
    tagsPerDataBeat,
    beatBytes
  )
}
