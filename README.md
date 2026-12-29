# DNS Control

Private DNS and a per-app firewall for Android. Your DNS goes to the resolver you
pick, and you decide which apps can get online.

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.jpg" alt="DNS Control home screen" width="280">
</p>

## What it does

- Encrypted DNS: DoH, DoT, ODoH and DNSCrypt
- Plain DNS on port 53
- Optional blocklists
- Per-app firewall, plus custom domain and IP rules
- Proxies: SOCKS5, HTTP, Orbot, WireGuard and built-in Tor
- Built-in Tor works with vanilla, obfs4 and webtunnel bridges
- Built-in Tor needs DNS + firewall mode and the VPN on. It can't be turned on under lockdown.
- Xray: VLESS, Trojan, Shadowsocks 2022 and SOCKS5 outbound profiles
- Lockdown: DNS only goes through a proxy you pick, and is blocked if there's none
- Four themes: Blue, Sand, Olive and Pure Black

If your encrypted resolver fails, DNS doesn't quietly fall back to system DNS.

You add your own DNSCrypt and ODoH servers in the app, as `sdns://` stamps or
`https://` URLs. Server lists are at
[dnscrypt-resolvers](https://github.com/DNSCrypt/dnscrypt-resolvers).

Blocklists are built from public lists (StevenBlack, HaGeZi, OISD and others). See
the [rules-old README](https://github.com/hidefbi/rules-old#readme) for sources.

## Requirements

- Android 6.0 (API 23) or later
- Android Studio, or a JDK and the Android SDK
- Go 1.26 for Xray-core
- Go 1.27.4 for firestack
- Android NDK 28.2.13676358. Set `ANDROID_NDK_HOME` or `ndk.dir` in `local.properties`.
  The firestack and tor scripts stop if the version doesn't match.
- `make`, for tor

## Building

The first build needs network. It downloads firestack and tor sources, plus zlib,
OpenSSL and libevent, and checks them against the sha256 values in the `SOURCES`
files.

```
./gradlew :app:assembleFdroidFullDebug
```

To build only tor, run `tor/build-tor.sh` with `ANDROID_NDK_HOME` set.

obfs4 and webtunnel bridges need their binaries. Run `pt/build-pt.sh` first (Go 1.18
or newer).

Unit tests:

```
./gradlew :app:testFdroidFullDebugUnitTest
```

## Releasing

Releases are signed locally. The keystore and its passwords are never committed.
Bump `VERSION_CODE` in `gradle.properties`, then:

```
./gradlew :app:assembleFdroidFullRelease
```

Write the release notes on the GitHub release page.

## Privacy

- DNS queries only go to the resolver you pick.
- Blocklists are downloaded from `hidefbi.github.io`.
- Update checks go to `api.github.com`, only when you tap check. They send the app
  version and no device ID.
- Blocklist downloads and update checks go through built-in Tor while Tor is on.
- Connection and DNS logs aren't stored or uploaded.

## License

Apache License 2.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
