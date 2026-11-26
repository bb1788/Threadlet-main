package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TCTagRequest(
  idBits: Int,
  addressBits: Int,
  beatBytes: Int
) extends Bundle {
  require(idBits > 0 && addressBits > 0 && beatBytes > 0)

  val id = UInt(idBits.W)
  val data = UInt((beatBytes * 8).W)
  val mask = UInt((beatBytes * 8).W)
  val addr = UInt(addressBits.W)
  val op = UInt(TCTagOp.nBits.W)
}

class TCTagResp(
  idBits: Int,
  beatBytes: Int,
  maxDataBytes: Int
) extends Bundle {
  require(idBits > 0 && beatBytes > 0)
  require(maxDataBytes >= beatBytes && maxDataBytes % beatBytes == 0)

  val id = UInt(idBits.W)
  val hit = Bool()
  val data = UInt((beatBytes * 8).W)
  val tcnt = UInt(log2Ceil(maxDataBytes / beatBytes + 1).W)
}

class TCTagXactIO(
  idBits: Int,
  addressBits: Int,
  beatBytes: Int,
  maxDataBytes: Int
) extends Bundle {
  val req = Decoupled(new TCTagRequest(idBits, addressBits, beatBytes))
  val resp = Flipped(Valid(
    new TCTagResp(idBits, beatBytes, maxDataBytes)
  ))
}
