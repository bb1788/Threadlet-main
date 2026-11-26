package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util.log2Ceil

object TagMemoryBeatCodec {
  def extract(
    beat: UInt,
    bitOffset: UInt,
    fieldBits: Int,
    beatBytes: Int
  ): UInt = {
    val beatBits = beatBytes * 8
    require(beatBytes > 0 && fieldBits > 0 && fieldBits <= beatBits)

    val shiftWidth = log2Ceil(beatBits)
    val shift = bitOffset.pad(shiftWidth)(shiftWidth - 1, 0)
    (beat >> shift)(fieldBits - 1, 0)
  }

  def replace(
    oldBeat: UInt,
    newValue: UInt,
    bitOffset: UInt,
    fieldBits: Int,
    beatBytes: Int
  ): UInt = {
    val beatBits = beatBytes * 8
    require(beatBytes > 0 && fieldBits > 0 && fieldBits <= beatBits)

    val shiftWidth = log2Ceil(beatBits)
    val shift = bitOffset.pad(shiftWidth)(shiftWidth - 1, 0)
    val fieldMask = ((BigInt(1) << fieldBits) - 1).U(beatBits.W)
    val shiftedMask = (fieldMask << shift)(beatBits - 1, 0)
    val shiftedValue = (newValue << shift)(beatBits - 1, 0)

    (oldBeat & ~shiftedMask) | (shiftedValue & shiftedMask)
  }
}
