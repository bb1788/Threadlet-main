package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TCMemWriteTracker(
  addressBits: Int,
  beatBytes: Int,
  idBits: Int,
  maxDataBytes: Int,
  layout: TagMemoryLayout
) extends Module {
  require(idBits >= 2)
  require(beatBytes >= 8 && isPow2(beatBytes))

  private val tagWidth = (beatBytes / 8) * layout.tagBits

  val io = IO(new Bundle {
    val start = Flipped(Decoupled(new Bundle {
      val address = UInt(addressBits.W)
      val tags = UInt(tagWidth.W)
      val mask = UInt(tagWidth.W)
    }))
    val tc = new TCTagXactIO(
      idBits, addressBits, beatBytes, maxDataBytes
    )
    val done = Output(Bool())
  })

  val fields = Module(new TCMemWriteFields(
    addressBits, beatBytes, layout
  ))

  val address = Reg(UInt(addressBits.W))
  val tags = Reg(UInt(tagWidth.W))
  val tagMask = Reg(UInt(tagWidth.W))

  val map1OldBit = RegInit(false.B)
  val map0OldBit = RegInit(false.B)
  val map0HasOtherTag = RegInit(false.B)
  val ttHasAnyTag = RegInit(false.B)

  fields.io.dataAddress := address
  fields.io.tags := tags
  fields.io.tagMask := tagMask
  fields.io.ttHasAnyTag := ttHasAnyTag
  fields.io.map0HasOtherTag := map0HasOtherTag

  val sIdle :: sSend :: sWait :: sDone :: Nil = Enum(4)
  val state = RegInit(sIdle)

  val pMap1Prepare :: pMap0Prepare :: pTTPrepare :: pTTUpdate :: pMap0Update :: pMap1Update :: Nil = Enum(6)
  val phase = RegInit(pMap1Prepare)

  io.start.ready := state === sIdle

  when(io.start.fire) {
    assert(io.start.bits.address >= layout.memBase.U)
    assert(io.start.bits.address + beatBytes.U <= layout.tagBase.U)
    assert(
      (io.start.bits.address & (beatBytes - 1).U) === 0.U,
      "Tag write address must be beat aligned"
    )

    address := io.start.bits.address
    tags := io.start.bits.tags
    tagMask := io.start.bits.mask

    map1OldBit := false.B
    map0OldBit := false.B
    map0HasOtherTag := false.B
    ttHasAnyTag := false.B

    phase := pMap1Prepare
    state := Mux(io.start.bits.mask.orR, sSend, sDone)
  }

  val map0WillBePresent =
    ttHasAnyTag || map0HasOtherTag

  io.tc.req.valid := state === sSend
  io.tc.req.bits.id := 1.U
  io.tc.req.bits.addr := MuxLookup(phase, fields.io.ttAddress)(
    Seq(
      pMap1Prepare -> fields.io.map1Address,
      pMap0Prepare -> fields.io.map0Address,
      pTTPrepare -> fields.io.ttAddress,
      pTTUpdate -> fields.io.ttAddress,
      pMap0Update -> fields.io.map0Address,
      pMap1Update -> fields.io.map1Address
    )
  )

  io.tc.req.bits.op := MuxLookup(phase, TCTagOp.R)(
    Seq(
      pMap1Prepare -> TCTagOp.FL,
      pMap0Prepare ->
        Mux(map1OldBit, TCTagOp.FL, TCTagOp.CL),
      pTTPrepare ->
        Mux(map0OldBit, TCTagOp.F, TCTagOp.C),
      pTTUpdate -> TCTagOp.W,
      pMap0Update ->
        Mux(
          map0OldBit === ttHasAnyTag,
          TCTagOp.U,
          TCTagOp.W
        ),
      pMap1Update ->
        Mux(map1OldBit === map0WillBePresent, TCTagOp.U, TCTagOp.W)
    )
  )

  io.tc.req.bits.data := MuxLookup(phase, 0.U)(
    Seq(
      pTTUpdate -> fields.io.ttData,
      pMap0Update -> fields.io.map0Data,
      pMap1Update -> fields.io.map1Data
    )
  )

  io.tc.req.bits.mask := MuxLookup(phase, 0.U)(
    Seq(
      pTTUpdate -> fields.io.ttMask,
      pMap0Update -> fields.io.map0Mask,
      pMap1Update -> fields.io.map1Mask
    )
  )

  when(io.tc.req.fire) {
    state := sWait
  }

  when(state === sWait && io.tc.resp.valid) {
    assert(io.tc.resp.bits.id === 1.U)

    switch(phase) {
      is(pMap1Prepare) {
        map1OldBit :=
          (io.tc.resp.bits.data & fields.io.map1Mask).orR
        phase := pMap0Prepare
        state := sSend
      }

      is(pMap0Prepare) {
        val oldRow = io.tc.resp.bits.data
        val otherRows =
          io.tc.resp.bits.tcnt >
            Mux(oldRow.orR, 1.U, 0.U)

        map0OldBit :=
          (oldRow & fields.io.map0Mask).orR
        map0HasOtherTag :=
          otherRows || (oldRow & ~fields.io.map0Mask).orR

        phase := pTTPrepare
        state := sSend
      }

      is(pTTPrepare) {
        val oldRow = io.tc.resp.bits.data
        val newRow =
          (oldRow & ~fields.io.ttMask) |
            (fields.io.ttData & fields.io.ttMask)
        val otherRows =
          io.tc.resp.bits.tcnt >
            Mux(oldRow.orR, 1.U, 0.U)

        ttHasAnyTag := otherRows || newRow.orR
        phase := pTTUpdate
        state := sSend
      }

      is(pTTUpdate) {
        phase := pMap0Update
        state := sSend
      }

      is(pMap0Update) {
        phase := pMap1Update
        state := sSend
      }

      is(pMap1Update) {
        state := sDone
      }
    }
  }

  io.done := state === sDone

  when(state === sDone) {
    state := sIdle
  }
}
