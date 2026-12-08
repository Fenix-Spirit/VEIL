# VEIL

*Veil Encrypts In Layers.* A privacy-focused chat app (Android, Desktop, Web) with a "blind relay" server, written in Kotlin Multiplatform.

## Modules

| Module | Kind | Purpose |
|---|---|---|
| `protocol` | KMP (android, jvm, wasmJs) | Wire format shared by server and clients (kotlinx.serialization): frames, payload, protocol and message-format versions |
| `crypto` | KMP | Handshake, hash ratchet, key bundles, safety numbers, padding, cipher-suite interfaces. Wraps `cryptography-kotlin` |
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

## Cryptographic agility

Every algorithm VEIL uses must be replaceable without redesigning the app, and data written under an old algorithm must stay readable or be migrated. Design (not all built yet):

- **Suite id.** Message payloads, key bundles and vault entries name their algorithms with a suite id. It is separate from the protocol version: the version tracks the format, the suite tracks the algorithms.
- **Interfaces.** `crypto` exposes `KeyAgreement`, `KeyEncapsulation`, `Signer`, `Aead` and `Kdf`, bundled in a `CipherSuite`. `client` and `storage` only see a `CipherSuite`, never a concrete algorithm. ML-KEM is a KEM, not Diffie-Hellman, which is why `KeyEncapsulation` is its own interface.
- **Registry and negotiation.** A small registry maps suite ids to suites. The advertised suite list is bound into the handshake, so a malicious server that strips the strong suite is detected (downgrade protection), and a minimum acceptable suite retires old ones. The server never depends on `crypto`: it treats suite ids and key fields as opaque data.
- **Migration.** Old data is read by its suite id and rewritten under the new suite. Vault KDF parameters are stored with the vault.

| Suite | Contents | Status |
|---|---|---|
| 1 classic | X25519, Ed25519, AES-256-GCM, HKDF-SHA256 | Spikes pass on JVM, Wasm and Android; to be put behind the interfaces in M1 |
| 2 hybrid-pq | suite 1 plus ML-KEM-768 in the handshake (Ed25519 signatures) | Designed; spike planned. Default post-quantum suite |
| 3 pure-pq | ML-KEM-768 + ML-DSA-65, no classical algorithms | Designed only (stretch): needs a KEM-based authenticated handshake |

**Post-quantum.** X25519 and Ed25519 are not quantum-safe (recorded handshakes could be decrypted later); AES-256-GCM, HKDF-SHA256, SHA-256 and PBKDF2 are not the concern. Hybrid is the default because the handshake gets its authentication from Diffie-Hellman, ML-KEM cannot replace that directly, and the algorithms are young: a hybrid needs both to be broken. `cryptography-kotlin` 0.6.0 has no ML-KEM or ML-DSA; a development branch adds both (JDK, BouncyCastle, OpenSSL3, WebCrypto, CryptoKit providers) but it is not released. The plan is to use it once released (fallback: KyberKotlin; Kodium only as a cross-check). The spike must pass NIST known-answer vectors on JVM, Android and Wasm; on Web, a post-quantum suite is offered only if the browser's WebCrypto supports it, and the classic suite remains the fallback. Limits: young unaudited libraries, and no constant-time guarantee everywhere.

## Status

Built: crypto and vault spikes (with tests), repo structure, and the `protocol` module (WebSocket frames, payload, REST DTOs, pinned JSON wire format, suite id in payload headers and key bundles). Next: M1, the server, accounts and the first end-to-end message, starting with the cipher-suite interfaces in `crypto`. Planning and decisions live in the project notes.

## Tests

Spike tests from the early prototype live on in `crypto/` (known-answer tests, interop, ratchet) and `storage/` (vault tests). Each module has `commonTest`; `crypto` and `storage` also have `androidDeviceTest` copies that run on a device.

```
./gradlew :crypto:jvmTest :storage:jvmTest :protocol:jvmTest   # protocol includes the pinned wire-format tests
./gradlew :crypto:wasmJsBrowserTest :storage:wasmJsBrowserTest      # needs Firefox
./gradlew :crypto:connectedAndroidDeviceTest :storage:connectedAndroidDeviceTest   # needs a device
```