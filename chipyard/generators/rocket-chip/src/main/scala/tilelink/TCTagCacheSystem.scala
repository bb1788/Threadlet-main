package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TCTagCacheSystem(
  nSets: Int,
  nWays: Int,
  addressBits: Int,
  blockBytes: Int,
  beatBytes: Int,
  maxDataBytes: Int,
  idBits: Int,
  bundle: TLBundleParameters
) extends Module {
  require(bundle.addressBits == addressBits)
  require(bundle.sourceBits >= 1)

  private val tagAddressBits =
    addressBits - log2Ceil(blockBytes) - log2Ceil(nSets)

  val io = IO(new Bundle {
    val xact = Flipped(new TCTagXactIO(
      idBits, addressBits, beatBytes, maxDataBytes
    ))
    val a = Decoupled(new TLBundleA(bundle))
    val d = Flipped(Decoupled(new TLBundleD(bundle)))
  })

  val core = Module(new TCTagCacheCore(
    nSets, nWays, addressBits,
    blockBytes, beatBytes, maxDataBytes, idBits
  ))
  val writeback = Module(new TCWritebackUnit(
    nSets, nWays, blockBytes, beatBytes,
    idBits, tagAddressBits, bundle
  ))
  val refill = Module(new TCRefillRead(
    blockBytes, beatBytes, bundle
  ))

  core.io.xact.req <> io.xact.req
  io.xact.resp := core.io.xact.resp

  writeback.io.xact.req <> core.io.wb.req
  core.io.wb.resp := writeback.io.xact.resp

  writeback.io.data.read <> core.io.wbData.read
  writeback.io.data.write <> core.io.wbData.write
  writeback.io.data.resp := core.io.wbData.resp

  refill.io.start.valid := core.io.refill.req.valid
  refill.io.start.bits := core.io.refill.req.bits
  core.io.refill.req.ready := refill.io.start.ready
  core.io.refill.beats := refill.io.beats
  core.io.refill.done := refill.io.done

  writeback.io.source := 0.U
  refill.io.source := 1.U

  val aArbiter = Module(new Arbiter(new TLBundleA(bundle), 2))
  aArbiter.io.in(0) <> writeback.io.a
  aArbiter.io.in(1) <> refill.io.a
  io.a <> aArbiter.io.out

  writeback.io.d.valid :=
    io.d.valid && io.d.bits.source === 0.U
  writeback.io.d.bits := io.d.bits

  refill.io.d.valid :=
    io.d.valid && io.d.bits.source === 1.U
  refill.io.d.bits := io.d.bits

  io.d.ready := Mux(
    io.d.bits.source === 0.U,
    writeback.io.d.ready,
    refill.io.d.ready
  )

  when(io.d.valid) {
    assert(
      io.d.bits.source === 0.U || io.d.bits.source === 1.U,
      "Unexpected tag cache TileLink source"
    )
  }
}
