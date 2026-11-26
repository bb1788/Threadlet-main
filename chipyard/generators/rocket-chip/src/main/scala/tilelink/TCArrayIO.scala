package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TCMetaReadReq(
  setBits: Int,
  tagAddressBits: Int,
  idBits: Int
) extends Bundle {
  val set = UInt(setBits.W)
  val tag = UInt(tagAddressBits.W)
  val id = UInt(idBits.W)
}

class TCMetaWriteReq(
  setBits: Int,
  wayBits: Int,
  tagAddressBits: Int,
  countBits: Int
) extends Bundle {
  val set = UInt(setBits.W)
  val way = UInt(wayBits.W)
  val meta = new TCMetadata(tagAddressBits, countBits)
}

class TCMetaReadResp(
  wayBits: Int,
  tagAddressBits: Int,
  countBits: Int,
  idBits: Int
) extends Bundle {
  val id = UInt(idBits.W)
  val hit = Bool()
  val way = UInt(wayBits.W)
  val meta = new TCMetadata(tagAddressBits, countBits)
}

class TCMetaIO(
  nSets: Int,
  nWays: Int,
  tagAddressBits: Int,
  countBits: Int,
  idBits: Int
) extends Bundle {
  private val setBits = log2Ceil(nSets)
  private val wayBits = log2Ceil(nWays)

  val read = Flipped(Decoupled(
    new TCMetaReadReq(setBits, tagAddressBits, idBits)
  ))
  val write = Flipped(Decoupled(
    new TCMetaWriteReq(setBits, wayBits, tagAddressBits, countBits)
  ))
  val resp = Valid(
    new TCMetaReadResp(wayBits, tagAddressBits, countBits, idBits)
  )
}

class TCDataReadReq(
  setBits: Int,
  wayBits: Int,
  rowBits: Int,
  idBits: Int
) extends Bundle {
  val id = UInt(idBits.W)
  val set = UInt(setBits.W)
  val way = UInt(wayBits.W)
  val row = UInt(rowBits.W)
}

class TCDataWriteReq(
  setBits: Int,
  wayBits: Int,
  rowBits: Int,
  idBits: Int,
  beatBytes: Int
) extends TCDataReadReq(setBits, wayBits, rowBits, idBits) {
  val data = UInt((beatBytes * 8).W)
  val mask = UInt(beatBytes.W)
}

class TCDataReadResp(
  idBits: Int,
  beatBytes: Int
) extends Bundle {
  val id = UInt(idBits.W)
  val data = UInt((beatBytes * 8).W)
}

class TCDataIO(
  nSets: Int,
  nWays: Int,
  rowsPerBlock: Int,
  beatBytes: Int,
  idBits: Int
) extends Bundle {
  private val setBits = log2Ceil(nSets)
  private val wayBits = log2Ceil(nWays)
  private val rowBits = log2Ceil(rowsPerBlock)

  val read = Flipped(Decoupled(
    new TCDataReadReq(setBits, wayBits, rowBits, idBits)
  ))
  val write = Flipped(Decoupled(
    new TCDataWriteReq(setBits, wayBits, rowBits, idBits, beatBytes)
  ))
  val resp = Valid(new TCDataReadResp(idBits, beatBytes))
}

class TCWBReq(
  setBits: Int,
  wayBits: Int,
  rowBits: Int,
  idBits: Int,
  tagAddressBits: Int
) extends TCDataReadReq(setBits, wayBits, rowBits, idBits) {
  val tag = UInt(tagAddressBits.W)
}

class TCWBResp(idBits: Int) extends Bundle {
  val id = UInt(idBits.W)
}

class TCWBIO(
  nSets: Int,
  nWays: Int,
  rowsPerBlock: Int,
  idBits: Int,
  tagAddressBits: Int
) extends Bundle {
  private val setBits = log2Ceil(nSets)
  private val wayBits = log2Ceil(nWays)
  private val rowBits = log2Ceil(rowsPerBlock)

  val req = Decoupled(new TCWBReq(
    setBits, wayBits, rowBits, idBits, tagAddressBits
  ))
  val resp = Flipped(Valid(new TCWBResp(idBits)))
}

class TCRefillIO(
  addressBits: Int,
  rowsPerBlock: Int,
  beatBytes: Int
) extends Bundle {
  val req = Decoupled(UInt(addressBits.W))
  val beats = Input(Vec(
    rowsPerBlock, UInt((beatBytes * 8).W)
  ))
  val done = Input(Bool())
}
