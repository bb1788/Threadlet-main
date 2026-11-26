package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TCWritebackUnit(
  nSets: Int,
  nWays: Int,
  blockBytes: Int,
  beatBytes: Int,
  idBits: Int,
  tagAddressBits: Int,
  bundle: TLBundleParameters
) extends Module {
  private val rowsPerBlock = blockBytes / beatBytes

  val io = IO(new Bundle {
    val xact = Flipped(new TCWBIO(
      nSets, nWays, rowsPerBlock, idBits, tagAddressBits
    ))
    val data = Flipped(new TCDataIO(
      nSets, nWays, rowsPerBlock, beatBytes, idBits
    ))
    val source = Input(UInt(bundle.sourceBits.W))
    val a = Decoupled(new TLBundleA(bundle))
    val d = Flipped(Decoupled(new TLBundleD(bundle)))
  })

  val reader = Module(new TCWritebackRead(
    nSets, nWays, blockBytes, beatBytes, idBits, tagAddressBits
  ))
  val sender = Module(new TCWritebackSend(
    blockBytes, beatBytes, bundle
  ))

  reader.io.xact.req <> io.xact.req
  io.xact.resp := reader.io.xact.resp

  reader.io.data.read <> io.data.read
  reader.io.data.write <> io.data.write
  reader.io.data.resp := io.data.resp

  sender.io.collected := reader.io.collected
  sender.io.blockAddress := reader.io.blockAddress
  sender.io.beats := reader.io.beats
  sender.io.source := io.source

  io.a <> sender.io.a
  sender.io.d <> io.d
  reader.io.writeAck := sender.io.done
}
