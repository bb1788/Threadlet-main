package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TCMemReadSystem(
  nSets: Int,
  nWays: Int,
  addressBits: Int,
  blockBytes: Int,
  beatBytes: Int,
  maxDataBytes: Int,
  idBits: Int,
  bundle: TLBundleParameters,
  layout: TagMemoryLayout
) extends Module {
  private val tagWidth = (beatBytes / 8) * layout.tagBits

  val io = IO(new Bundle {
    val start = Flipped(Decoupled(UInt(addressBits.W)))
    val result = Valid(UInt(tagWidth.W))
    val write = Flipped(new TCTagXactIO(idBits, addressBits, beatBytes, maxDataBytes))
    val a = Decoupled(new TLBundleA(bundle))
    val d = Flipped(Decoupled(new TLBundleD(bundle)))
  })

  val lookup = Module(new TCMemReadLookup(
    addressBits, beatBytes, idBits, maxDataBytes, layout
  ))

  val cache = Module(new TCTagCacheSystem(
    nSets, nWays, addressBits, blockBytes,
    beatBytes, maxDataBytes, idBits, bundle
  ))

  lookup.io.start.valid := io.start.valid
  lookup.io.start.bits := io.start.bits
  io.start.ready := lookup.io.start.ready

  // Both readers and writers use the same tag cache.
    val requestArbiter =
    Module(new Arbiter(new TCTagRequest(
        idBits, addressBits, beatBytes
    ), 2))

    requestArbiter.io.in(0).valid := lookup.io.tc.req.valid
    requestArbiter.io.in(0).bits := lookup.io.tc.req.bits
    lookup.io.tc.req.ready := requestArbiter.io.in(0).ready

    requestArbiter.io.in(1).valid := io.write.req.valid
    requestArbiter.io.in(1).bits := io.write.req.bits
    requestArbiter.io.in(1).bits.id := 1.U
    io.write.req.ready := requestArbiter.io.in(1).ready

    cache.io.xact.req.valid := requestArbiter.io.out.valid
    cache.io.xact.req.bits := requestArbiter.io.out.bits
    requestArbiter.io.out.ready := cache.io.xact.req.ready

    lookup.io.tc.resp.valid :=
    cache.io.xact.resp.valid &&
        cache.io.xact.resp.bits.id === 0.U
    lookup.io.tc.resp.bits := cache.io.xact.resp.bits

    io.write.resp.valid :=
    cache.io.xact.resp.valid &&
        cache.io.xact.resp.bits.id === 1.U
    io.write.resp.bits := cache.io.xact.resp.bits

  io.result.valid := lookup.io.result.valid
  io.result.bits := lookup.io.result.bits

  io.a.valid := cache.io.a.valid
  io.a.bits := cache.io.a.bits
  cache.io.a.ready := io.a.ready

  cache.io.d.valid := io.d.valid
  cache.io.d.bits := io.d.bits
  io.d.ready := cache.io.d.ready
}
