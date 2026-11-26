package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TCDataArray(
  nSets: Int,
  nWays: Int,
  blockBytes: Int,
  beatBytes: Int,
  idBits: Int
) extends Module {
  require(nSets > 1 && (nSets & (nSets - 1)) == 0)
  require(nWays > 1 && (nWays & (nWays - 1)) == 0)
  require(blockBytes > beatBytes && blockBytes % beatBytes == 0)
  require(beatBytes > 0 && (beatBytes & (beatBytes - 1)) == 0)
  require(idBits > 0)

  private val rowsPerBlock = blockBytes / beatBytes
  require((rowsPerBlock & (rowsPerBlock - 1)) == 0)


  private val depth = nSets * nWays * rowsPerBlock

  val io = IO(new TCDataIO( nSets, nWays, rowsPerBlock, beatBytes, idBits))

  private val array = SyncReadMem(depth, Vec(beatBytes, UInt(8.W)))

  private val readAddress =
    Cat(io.read.bits.way, io.read.bits.set, io.read.bits.row)
  private val writeAddress =
    Cat(io.write.bits.way, io.write.bits.set, io.write.bits.row)

  io.write.ready := true.B
  io.read.ready := !io.write.valid

  when(io.write.fire) {
    val bytes = VecInit((0 until beatBytes).map { i =>
      io.write.bits.data(8 * i + 7, 8 * i)
    })
    array.write(writeAddress, bytes, io.write.bits.mask.asBools)
  }

  val readFire = io.read.fire
  val readBytes = array.read(readAddress, readFire)
  val s1Valid = RegNext(readFire, false.B)
  val s1Id = RegEnable(io.read.bits.id, readFire)

  io.resp.valid := RegNext(s1Valid, false.B)
  io.resp.bits.id := RegEnable(s1Id, s1Valid)
  io.resp.bits.data := RegEnable(readBytes.asUInt, s1Valid)
}
