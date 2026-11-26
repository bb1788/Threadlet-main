package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TCTagXactTracker(
  nSets: Int,
  nWays: Int,
  addressBits: Int,
  blockBytes: Int,
  beatBytes: Int,
  maxDataBytes: Int,
  idBits: Int
) extends Module {
  require(nSets > 1 && (nSets & (nSets - 1)) == 0)
  require(nWays > 1 && (nWays & (nWays - 1)) == 0)
  require(blockBytes > beatBytes && blockBytes % beatBytes == 0)
  require(beatBytes > 0 && (beatBytes & (beatBytes - 1)) == 0)
  require(maxDataBytes >= blockBytes)
  require(idBits > 0)

  private val setBits = log2Ceil(nSets)
  private val wayBits = log2Ceil(nWays)
  private val blockOffsetBits = log2Ceil(blockBytes)
  private val rowOffsetBits = log2Ceil(beatBytes)
  private val rowsPerBlock = blockBytes / beatBytes
  private val tagAddressBits = addressBits - blockOffsetBits - setBits
  private val countBits = log2Ceil(rowsPerBlock + 1)

  require(tagAddressBits > 0)

  val io = IO(new Bundle {
    val xact = Flipped(new TCTagXactIO(
      idBits, addressBits, beatBytes, maxDataBytes
    ))
    val meta = Flipped(new TCMetaIO(
      nSets, nWays, tagAddressBits, countBits, idBits
    ))
    val data = Flipped(new TCDataIO(
      nSets, nWays, rowsPerBlock, beatBytes, idBits
    ))
    val wb = new TCWBIO(
      nSets, nWays, rowsPerBlock, idBits, tagAddressBits)
    val refill = new TCRefillIO(
      addressBits, rowsPerBlock, beatBytes)
  })

  val sIdle :: sMetaReq :: sMetaWait :: sMetaWrite :: sDataReq :: sDataWait :: sDataWrite :: sWbReq :: sWbWait :: sRefillReq :: sRefillWait :: sRefillWrite :: sReply :: Nil = Enum(13)
  val state = RegInit(sIdle)

  val request = Reg(new TCTagRequest(idBits, addressBits, beatBytes))
  val isFetch = request.op === TCTagOp.F || request.op === TCTagOp.FL
  val isCreate = request.op === TCTagOp.C || request.op === TCTagOp.CL
  val selectedWay = Reg(UInt(wayBits.W))
  val victimTag = Reg(UInt(tagAddressBits.W))
  val refillRow = RegInit(0.U(log2Ceil(rowsPerBlock).W))
  val resultHit = RegInit(false.B)
  val resultCount = RegInit(0.U(countBits.W))
  val resultData = RegInit(0.U((beatBytes * 8).W))
  val mergedData = Reg(UInt((beatBytes * 8).W))

  // Split the requested address into cache set, address tag, and row.
  val set = request.addr(
    blockOffsetBits + setBits - 1, blockOffsetBits
  )
  val addressTag = request.addr(
    addressBits - 1, blockOffsetBits + setBits
  )
  val row = request.addr(
    blockOffsetBits - 1, rowOffsetBits
  )

    // Support read, invalidate, write, fetch, and create operations.
  io.xact.req.ready :=
  state === sIdle &&
    (io.xact.req.bits.op === TCTagOp.R ||
     io.xact.req.bits.op === TCTagOp.I ||
     io.xact.req.bits.op === TCTagOp.W ||
     io.xact.req.bits.op === TCTagOp.F ||
     io.xact.req.bits.op === TCTagOp.C ||
     io.xact.req.bits.op === TCTagOp.FL||
     io.xact.req.bits.op === TCTagOp.CL||
     io.xact.req.bits.op === TCTagOp.U)

  when(io.xact.req.fire) {
    request := io.xact.req.bits
    resultHit := false.B
    resultCount := 0.U
    resultData := 0.U
    state := Mux(io.xact.req.bits.op === TCTagOp.U, sReply, sMetaReq)
  }

  io.meta.read.valid := state === sMetaReq
  io.meta.read.bits.id := request.id
  io.meta.read.bits.set := set
  io.meta.read.bits.tag := addressTag

  io.meta.write.valid := state === sMetaWrite
  io.meta.write.bits.set := set
  io.meta.write.bits.way := selectedWay
  io.meta.write.bits.meta.tag := addressTag
  io.meta.write.bits.meta.tcnt := resultCount
  io.meta.write.bits.meta.state := Mux(
    request.op === TCTagOp.W || isCreate,
    TCMetadata.Dirty,
   Mux(isFetch, TCMetadata.Clean, TCMetadata.Invalid)
  )

  when(state === sMetaWrite && io.meta.write.fire) {
    state := sReply
  }

  when(state === sMetaReq && io.meta.read.fire) {
    state := sMetaWait
  }

  when(state === sMetaWait && io.meta.resp.valid) {
    assert(io.meta.resp.bits.id === request.id)
    selectedWay := io.meta.resp.bits.way
    victimTag := io.meta.resp.bits.meta.tag

    when(request.op === TCTagOp.I) {
      resultHit := true.B
      resultCount := 0.U
      resultData := 0.U

      when(io.meta.resp.bits.hit) {
        state := sMetaWrite
      }.otherwise {
        state := sReply
      }
    }.otherwise {
      resultHit := io.meta.resp.bits.hit
      resultCount := Mux(
        io.meta.resp.bits.hit,
        io.meta.resp.bits.meta.tcnt,
        0.U
      )

  when(isCreate) {
    when(io.meta.resp.bits.hit) {
      state := sDataReq
    }.otherwise {
      refillRow := 0.U
      resultCount := 0.U

      when(io.meta.resp.bits.meta.state === TCMetadata.Dirty) {
        state := sWbReq
      }.otherwise {
        state := sRefillWrite
      }
    }
  }.elsewhen(request.op === TCTagOp.W || isFetch) {
    when(io.meta.resp.bits.hit) {
      when(isFetch &&
        io.meta.resp.bits.meta.tcnt === 0.U) {
        state := sReply
      }.otherwise {
        state := sDataReq
      }
    }.elsewhen(io.meta.resp.bits.meta.state === TCMetadata.Dirty) {
      state := sWbReq
    }.otherwise {
      state := sRefillReq
    }
  }.elsewhen(!io.meta.resp.bits.hit ||
    io.meta.resp.bits.meta.tcnt === 0.U) {
    state := sReply
  }.otherwise {
    state := sDataReq
  }
    }
  }

  io.data.read.valid := state === sDataReq
  io.data.read.bits.id := request.id
  io.data.read.bits.set := set
  io.data.read.bits.way := selectedWay
  io.data.read.bits.row := row



  io.wb.req.valid := state === sWbReq
  io.wb.req.bits.id := request.id
  io.wb.req.bits.set := set
  io.wb.req.bits.way := selectedWay
  io.wb.req.bits.row := 0.U
  io.wb.req.bits.tag := victimTag

  when(state === sWbReq && io.wb.req.fire) {
    state := sWbWait
  }

  when(state === sWbWait && io.wb.resp.valid) {
    assert(io.wb.resp.bits.id === request.id)
    state := Mux(isCreate, sRefillWrite, sRefillReq)
  }

  io.refill.req.valid := state === sRefillReq
  io.refill.req.bits := Cat(
    addressTag,
    set,
    0.U(blockOffsetBits.W)
  )

  when(state === sRefillReq && io.refill.req.fire) {
    state := sRefillWait
  }

  when(state === sRefillWait && io.refill.done) {
    refillRow := 0.U
    resultCount := 0.U
    state := sRefillWrite
  }

  when(state === sDataReq && io.data.read.fire) {
    state := sDataWait
  }

  when(state === sDataWait && io.data.resp.valid) {
  assert(io.data.resp.bits.id === request.id)

  when(request.op === TCTagOp.W) {
    val oldData = io.data.resp.bits.data
    val newData =
      (oldData & ~request.mask) | (request.data & request.mask)

    mergedData := newData
    when(oldData === 0.U && newData =/= 0.U) {
      resultCount := resultCount + 1.U
    }.elsewhen(oldData =/= 0.U && newData === 0.U) {
      resultCount := resultCount - 1.U
    }
    state := sDataWrite
  }.otherwise {
    resultData := io.data.resp.bits.data
    state := sReply
  }
}

  val oldRefillBeat = io.refill.beats(refillRow)
  val newRefillBeat = Mux(
    isCreate,
    0.U((beatBytes * 8).W),
    Mux(
      request.op === TCTagOp.W && refillRow === row,
      (oldRefillBeat & ~request.mask) | (request.data & request.mask),
      oldRefillBeat
    )
  )

  io.data.write.valid :=
    state === sDataWrite || state === sRefillWrite
  io.data.write.bits.id := request.id
  io.data.write.bits.set := set
  io.data.write.bits.way := selectedWay
  io.data.write.bits.row :=
    Mux(state === sRefillWrite, refillRow, row)
  io.data.write.bits.data :=
    Mux(state === sRefillWrite, newRefillBeat, mergedData)
  io.data.write.bits.mask := Fill(beatBytes, 1.U(1.W))

  when(state === sDataWrite && io.data.write.fire) {
    state := sMetaWrite
  }

  when(state === sRefillWrite && io.data.write.fire) {
    when(refillRow === row) {
      resultData := newRefillBeat
    }
    when(newRefillBeat =/= 0.U) {
      resultCount := resultCount + 1.U
    }

    when(refillRow === (rowsPerBlock - 1).U) {
      resultHit := true.B
      state := sMetaWrite
    }.otherwise {
      refillRow := refillRow + 1.U
    }
  }

  io.xact.resp.valid := state === sReply
  io.xact.resp.bits.id := request.id
  io.xact.resp.bits.hit := resultHit
  io.xact.resp.bits.data := resultData
  io.xact.resp.bits.tcnt := resultCount

  when(state === sReply) {
    state := sIdle
  }
  }
