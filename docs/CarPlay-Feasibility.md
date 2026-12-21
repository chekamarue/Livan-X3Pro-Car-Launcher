# CarPlay feasibility on CarbitLink units

Status: **not feasible as a code feature without new hardware/protocol evidence**.

## What is known

- X3Pro talks to Livan/CarbitLink-class units by pretending to be the EasyConnection/CarbitLink head-unit side over Android Open Accessory + ADB streams.
- The confirmed CarbitLink services are PXC control (`tcp:10922`), mirror control (`tcp:10921`), mirror data (`tcp:10920`), and wireless discovery (`CarHello` / mDNS 10930).
- The unit does **not** expose a native Android Auto or CarPlay transport to X3Pro. X3Pro already implements its own Android Auto receiver on the phone side, then bridges the result into the CarbitLink mirror video path.
- Public CarPlay-on-host projects such as open-headunit/LIVI are a different class of system: they implement a CarPlay/AA head unit directly, usually with user-provided identity material and native USB/Wi-Fi transports.

## Why X3Pro should not implement CarPlay now

1. **Wrong peer protocol.** The Livan/CarbitLink unit expects CarbitLink/EasyConnection framing from the phone, not CarPlay framing.
2. **No confirmed CarPlay bridge.** There is no capture or decompile evidence that CarbitLink accepts iAP/CarPlay payloads inside its Android mirror streams.
3. **Certificate/identity problem.** Real CarPlay requires Apple-controlled identity material. X3Pro has no legitimate bundled CarPlay identity and should not ship one.
4. **Product fit.** X3Pro's value is Android phone → CarbitLink unit. Adding a CarPlay receiver would mostly serve iPhone/device-hosting scenarios outside the current architecture.

## Feasible alternatives

- Keep Android Auto receiver work inside X3Pro.
- Keep Apple CarPlay as **research only** unless a real capture shows CarbitLink transporting CarPlay data or the target head unit exposes a native CarPlay endpoint.
- If someone wants a generic CarPlay/AA host, evaluate open-headunit/LIVI as separate software, not as a drop-in X3Pro feature.

## Evidence needed to reopen

Reopen only with at least one of:

- A real Livan/CarbitLink capture showing CarPlay/iAP negotiation on a confirmed port/channel.
- Decompile evidence from the target head-unit app showing a CarPlay transport bridge usable by third-party Android apps.
- Hardware documentation that the specific unit exposes a native CarPlay endpoint independent of CarbitLink.

Until then: **UNKNOWN on wire, not on roadmap for implementation**.
