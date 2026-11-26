package freechips.rocketchip.tilelink

import chisel3._

class TCMetadata(
  tagAddressBits: Int,
  countBits: Int
) extends Bundle {
  require(tagAddressBits > 0 && countBits > 0)

  val tag = UInt(tagAddressBits.W)
  val tcnt = UInt(countBits.W)
  val state = UInt(2.W)

  def isValid: Bool = state =/= TCMetadata.Invalid
}

object TCMetadata {
  val Invalid = "b00".U(2.W)
  val Clean = "b01".U(2.W)
  val Dirty = "b11".U(2.W)
}
