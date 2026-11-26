package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TagMemoryReadEngine(
  addressBits: Int,
  maxDataBytes: Int,
  beatBytes: Int,
  tagBits: Int,
  layout: TagMemoryLayout
) extends Module {
  require(maxDataBytes >= beatBytes)
  require(maxDataBytes % beatBytes == 0)

  private val lgSizeWidth = log2Ceil(log2Ceil(maxDataBytes) + 1)
  private val dataIndexWidth = log2Ceil(maxDataBytes / beatBytes)
  private val tagWidth = (beatBytes / 8) * tagBits

  val io = IO(new Bundle {
    val start = Flipped(Decoupled(new Bundle {
      val address = UInt(addressBits.W)
      val lgSize = UInt(lgSizeWidth.W)
    }))
    val tagGetAddress = Decoupled(UInt(addressBits.W))
    val tagResponse = Flipped(Decoupled(UInt((beatBytes * 8).W)))
    val dataBeatIndex = Input(UInt(dataIndexWidth.W))
    val tagOut = Output(UInt(tagWidth.W))
    val tagValid = Output(Bool())
    val done = Output(Bool())
  })

  val sequencer = Module(new TagMemoryReadSequencer(
    addressBits, maxDataBytes, beatBytes, tagBits, layout
  ))
  val buffer = Module(new TagMemoryReadBuffer(
    maxDataBytes, beatBytes, tagBits
  ))

  sequencer.io.start.valid := io.start.valid
  sequencer.io.start.bits.address := io.start.bits.address
  sequencer.io.start.bits.lgSize := io.start.bits.lgSize
  io.start.ready := sequencer.io.start.ready

  io.tagGetAddress.valid := sequencer.io.tagGetAddress.valid
  io.tagGetAddress.bits := sequencer.io.tagGetAddress.bits
  sequencer.io.tagGetAddress.ready := io.tagGetAddress.ready

  sequencer.io.tagResponse.valid := io.tagResponse.valid
  sequencer.io.tagResponse.bits := io.tagResponse.bits
  io.tagResponse.ready := sequencer.io.tagResponse.ready

  buffer.io.clear := io.start.fire
  buffer.io.tagIn <> sequencer.io.tagBeat
  buffer.io.startBit := sequencer.io.startBit
  buffer.io.dataBeatIndex := io.dataBeatIndex

  io.tagOut := buffer.io.tagOut
  io.tagValid := buffer.io.tagValid
  io.done := sequencer.io.done
}
