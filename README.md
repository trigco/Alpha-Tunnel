# Alpha Tunnel

Bring-your-own-server VPN client for Android. Any user connects with **their own
server credentials**, exports profiles, and shares them — openly or **locked**
(connect-only, no credential view/edit/re-export, optional expiry).

- Design & architecture: see the project roadmap document (ROADMAP-ARCHITECTURE.md
  in the goal workspace).
- Stack: Kotlin + Jetpack Compose, Material 3 Expressive, Lucide icons,
  AMOLED matte default theme + seed presets + dynamic colour.
- Protocols (Phase 1): VLESS (incl. VLESS-TCP), VMess, Trojan, Shadowsocks,
  SOCKS5, SSH (with custom payload), DNSTT — full advanced stream matrix
  (WS/TCP/TLS/REALITY, SNI, Host header), per-app filter, MTU, logs system.

## Build

CI builds the debug APK on every push (`.github/workflows/android-ci.yml`,
artifact `alpha-tunnel-debug-apk`). Locally: JDK 17 + Gradle 8.13,
`gradle :app:assembleDebug`.
