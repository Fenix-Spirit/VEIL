# VEIL

*Veil Encrypts In Layers.* A privacy-focused chat app (Android, Desktop, Web) with a "blind relay" server, written in Kotlin Multiplatform.

Final project (PAP) 2026/2027. Experimental and not audited.

## Modules

| Module | Kind | Purpose |
|---|---|---|
| `protocol` | KMP (android, jvm, wasmJs) | Wire format shared by server and clients: envelope, frames, DTOs, protocol version |
| `crypto` | KMP | Handshake, hash ratchet, key bundles, safety numbers, padding. Wraps `cryptography-kotlin` |
| `storage` | KMP | Key vault (Android Keystore / passphrase), blob storage, expiring storage, local database |
| `client` | KMP | Client logic: repositories, network client, ViewModels (MVVM + MVI) |
| `ui` | KMP + Compose | Screens, theme, visibility panel |
| `androidApp` | Android app | Thin entry point |
| `desktopApp` | JVM app | Thin entry point |
| `webApp` | Wasm app | Thin entry point |
| `server` | JVM (Ktor) | Blind relay: accounts, key directory, message relay, retention jobs |
| `integration-tests` | JVM | Real server plus in-process clients, end to end |
| `deploy/` | not a Gradle module | Docker Compose, Dockerfile, TURN config |

## Dependency rules

```
protocol ──────────────┐
crypto ──► storage ──┐ │
   │                 ▼ ▼
   └─────────────► client ──► ui ──► androidApp / desktopApp / webApp

protocol ──► server            (the server must never depend on crypto, storage or client)
server + client ──► integration-tests
```

- `server` depends only on `protocol`. That is the architectural form of "the server cannot read messages".
- Apps stay thin: no logic outside `ui`, `client`, `storage`, `crypto`.
- Dependencies only point one way; no cycles.

## Tests

Spike tests from the early prototype live on in `crypto/` (known-answer tests, interop, ratchet) and `storage/` (vault tests). Each module has `commonTest`; `crypto` and `storage` also have `androidDeviceTest` copies that run on a device.

```
./gradlew :crypto:jvmTest :storage:jvmTest :protocol:jvmTest
./gradlew :crypto:wasmJsBrowserTest :storage:wasmJsBrowserTest      # needs Firefox
./gradlew :crypto:connectedAndroidDeviceTest :storage:connectedAndroidDeviceTest   # needs a device
```
