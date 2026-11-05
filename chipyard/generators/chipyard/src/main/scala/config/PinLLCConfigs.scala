package chipyard

import org.chipsalliance.cde.config.Config

// Simulation configuration: protect a 4 KiB physical range in the inclusive LLC.
// The end address 0x80011000 is exclusive.
class PinLLCRocketConfig extends Config(
  new freechips.rocketchip.subsystem.WithInclusiveCache(
    pinEnable = true,
    pinBase = BigInt("80010000", 16),
    pinSize = BigInt("1000", 16)) ++
  new RocketConfig)
