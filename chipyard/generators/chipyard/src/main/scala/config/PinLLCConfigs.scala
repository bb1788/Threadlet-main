package chipyard

import org.chipsalliance.cde.config.Config

// Simulation configuration: protect a 4 KiB physical range in the inclusive LLC.
// The end address 0x80011000 is exclusive.
class PinLLCRocketConfig extends Config(
  new Config((site, here, up) => {
  case freechips.rocketchip.rocket.UseTagMem => true
  case freechips.rocketchip.rocket.TagBits   => 4
  case freechips.rocketchip.rocket.TagMapRatio => 16

  case freechips.rocketchip.tilelink.TagMemoryLayoutKey =>
    site(freechips.rocketchip.subsystem.ExtMem).map { port =>
      freechips.rocketchip.tilelink.TagMemoryLayout(
        memBase = port.master.base,
        memBytes = port.master.size,
        tagBits = site(freechips.rocketchip.rocket.TagBits),
        mapRatio = site(freechips.rocketchip.rocket.TagMapRatio)
      )
    }
}) ++
  new freechips.rocketchip.rocket.WithL1DCacheNonblocking(2) ++
  new freechips.rocketchip.subsystem.WithInclusiveCache(
    pinEnable = true,
    pinBase = BigInt("80010000", 16),
    pinSize = BigInt("1000", 16)) ++
  new RocketConfig)
