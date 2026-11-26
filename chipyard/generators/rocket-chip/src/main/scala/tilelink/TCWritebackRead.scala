package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TCWritebackRead(
  nSets: Int,
  nWays: Int,
  blockBytes: Int,
  beatBytes: Int,
  idBits: Int,
  tagAddressBits: Int
) extends Module {
  require(blockBytes > beatBytes && blockBytes % beatBytes == 0)
  private val rowsPerBlock = blockBytes / beatBytes
  require(rowsPerBlock > 1 && (rowsPerBlock & (rowsPerBlock - 1)) == 0)

  private val rowBits = log2Ceil(rowsPerBlock)
  private val countBits = log2Ceil(rowsPerBlock + 1)

  val io = IO(new Bundle {
    val xact = Flipped(new TCWBIO(
      nSets, nWays, rowsPerBlock, idBits, tagAddressBits
    ))
    val data = Flipped(new TCDataIO(
      nSets, nWays, rowsPerBlock, beatBytes, idBits
    ))
    val blockAddress = Output(UInt(
      (tagAddressBits + log2Ceil(nSets) + log2Ceil(blockBytes)).W
    ))
    val writeAck = Input(Bool())
    val collected = Output(Bool())
    val beats = Output(Vec(
      rowsPerBlock, UInt((beatBytes * 8).W)
    ))
  })

  val sIdle :: sRead :: sWait :: sWaitWriteAck :: Nil = Enum(4)
  val state = RegInit(sIdle)

  val request = Reg(new TCWBReq(
    log2Ceil(nSets),
    log2Ceil(nWays),
    rowBits,
    idBits,
    tagAddressBits
  ))
  val issued = RegInit(0.U(countBits.W))
  val received = RegInit(0.U(countBits.W))
  val buffer = Reg(Vec(
    rowsPerBlock, UInt((beatBytes * 8).W)
  ))

  io.xact.req.ready := state === sIdle

  when(io.xact.req.fire) {
    request := io.xact.req.bits
    issued := 0.U
    received := 0.U
    state := sRead
  }

  // Request each row of the old cache line.
  io.data.read.valid := state === sRead
  io.data.read.bits.id := request.id
  io.data.read.bits.set := request.set
  io.data.read.bits.way := request.way
  io.data.read.bits.row := issued(rowBits - 1, 0)

  io.data.write.valid := false.B
  io.data.write.bits := 0.U.asTypeOf(io.data.write.bits)

  when(state === sRead && io.data.read.fire) {
    issued := issued + 1.U
    when(issued === (rowsPerBlock - 1).U) {
      state := sWait
    }
  }

  // Responses can arrive while later row requests are still being sent.
  when((state === sRead || state === sWait) &&
    io.data.resp.valid) {
    assert(received < rowsPerBlock.U)
    assert(io.data.resp.bits.id === request.id)
    buffer(received(rowBits - 1, 0)) :=
      io.data.resp.bits.data
    received := received + 1.U
  }

  when(state === sWait && received === rowsPerBlock.U) {
    state := sWaitWriteAck
  }

  io.collected := state === sWaitWriteAck
  io.beats := buffer
  io.blockAddress := Cat(
    request.tag,
    request.set,
    0.U(log2Ceil(blockBytes).W)
  )

  io.xact.resp.valid :=
    state === sWaitWriteAck && io.writeAck
  io.xact.resp.bits.id := request.id

  when(state === sWaitWriteAck && io.writeAck) {
    state := sIdle
  }
}
