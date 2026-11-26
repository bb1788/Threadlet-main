package freechips.rocketchip.tilelink

import chisel3._

object TCTagOp {
  val nBits = 3

  val R  = "b000".U(nBits.W) // Read if present.
  val U  = "b010".U(nBits.W) // Unlock.
  val F  = "b001".U(nBits.W) // Fetch if absent.
  val FL = "b011".U(nBits.W) // Fetch and lock.
  val W  = "b100".U(nBits.W) // Write.
  val C  = "b101".U(nBits.W) // Create an empty entry.
  val CL = "b111".U(nBits.W) // Create and lock.
  val I  = "b110".U(nBits.W) // Invalidate.

  def isWrite(op: UInt): Bool = op(2)
  def isCreate(op: UInt): Bool = op(2) && op(0)
  def isLock(op: UInt): Bool = op(1) && op(0)
}
