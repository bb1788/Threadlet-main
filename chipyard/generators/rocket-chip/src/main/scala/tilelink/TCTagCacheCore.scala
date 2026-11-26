package freechips.rocketchip.tilelink

import chisel3._

class TCTagCacheCore(
  nSets: Int,
  nWays: Int,
  addressBits: Int,
  blockBytes: Int,
  beatBytes: Int,
  maxDataBytes: Int,
  idBits: Int
) extends Module {
  val io = IO(new Bundle {
    val xact = Flipped(new TCTagXactIO(
      idBits, addressBits, beatBytes, maxDataBytes
    ))
    val wb = new TCWBIO(
      nSets,nWays, blockBytes / beatBytes, idBits, addressBits - chisel3.util.log2Ceil(blockBytes) -
      chisel3.util.log2Ceil(nSets))
    val refill = new TCRefillIO(
    addressBits, blockBytes / beatBytes, beatBytes)
    val wbData = new TCDataIO(
      nSets, nWays, blockBytes / beatBytes, beatBytes, idBits
    )
  })

  val metadata = Module(new TCMetadataArray(
    nSets,
    nWays,
    addressBits -
      chisel3.util.log2Ceil(blockBytes) -
      chisel3.util.log2Ceil(nSets),
    chisel3.util.log2Ceil(blockBytes / beatBytes + 1),
    idBits
  ))

  val data = Module(new TCDataArray(
    nSets, nWays, blockBytes, beatBytes, idBits
  ))

  val tracker = Module(new TCTagXactTracker(
    nSets, nWays, addressBits,
    blockBytes, beatBytes, maxDataBytes, idBits
  ))

  val wbActive = RegInit(false.B)

  when(io.wb.req.fire) {
    wbActive := true.B
  }
  when(io.wb.resp.valid) {
    wbActive := false.B
  }

  tracker.io.xact.req <> io.xact.req
  io.xact.resp := tracker.io.xact.resp

  tracker.io.meta.read <> metadata.io.read
  tracker.io.meta.write <> metadata.io.write
  tracker.io.meta.resp := metadata.io.resp

  data.io.read.valid :=
    Mux(wbActive, io.wbData.read.valid, tracker.io.data.read.valid)
  data.io.read.bits :=
    Mux(wbActive, io.wbData.read.bits, tracker.io.data.read.bits)

  io.wbData.read.ready := wbActive && data.io.read.ready
  tracker.io.data.read.ready := !wbActive && data.io.read.ready

  tracker.io.data.write <> data.io.write
  io.wbData.write.ready := false.B

  tracker.io.data.resp := data.io.resp
  io.wbData.resp := data.io.resp

  io.wb.req <> tracker.io.wb.req
  tracker.io.wb.resp := io.wb.resp

  io.refill.req <> tracker.io.refill.req
  tracker.io.refill.beats := io.refill.beats
  tracker.io.refill.done := io.refill.done
}
