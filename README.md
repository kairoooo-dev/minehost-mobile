# MineHost Mobile

MineHost Mobile runs Minecraft: Java Edition servers on an ARM64 Android phone or
tablet. It bundles Android OpenJDK runtimes, embeds the JVM in a dedicated
foreground service, and provides a Material 3 interface for creating, starting,
monitoring, and administering servers from the device.

> **Status:** the project compiles and produces an installable debug APK, but it
> has not yet been validated on physical ARM64 hardware in this workspace.
> Treat first-device runs as beta testing.

## Features

- Server software providers: Paper, Spigot, Purpur, Vanilla, Fabric, Forge,
  NeoForge, Folia, Pufferfish, and Leaf.
- Live version/build lookup from official or project APIs. Unsupported versions
  are never invented; unavailable builds produce an explicit error.
- Java 8 / 17 / 21 / 25 runtime selection with automatic requirement checks,
  download verification, and an on-device runtime installer.
- Multiple independent server folders, each with its own port, memory limit,
  EULA state, and properties.
- Creation wizard, dashboard, live console, plugin manager, settings, and runtime
  manager.
- Real process state, CPU, RAM, temperature, uptime, network counters, online
  players, and TPS where the server exposes it.
- START / STOP / RESTART / KILL controls backed by a separate `:server` process.
- Console commands over stdin, with a loopback WebSocket bridge for local tools.
- Plugin install/import, enable/disable, delete, update checks, and metadata from
  Modrinth, Hangar, and local JAR uploads.
- Public IPv4 detection, carrier-grade-NAT detection, and optional UPnP port
  mapping for internet play.

## Architecture

```
app/
  src/main/
    cpp/jvm_launcher.c        JNI launcher: dlopen + JNI_CreateJavaVM
    jniLibs/arm64-v8a/        libjvm8/17/21/25.so + libc++_shared.so
    assets/runtimes/          Android OpenJDK tar.xz archives
    java/com/minehost/mobile/
      core/db/                Room entities, DAOs, database
      core/server/            ServerFiles, repository, controller, console
      core/provider/          Live server-software version providers
      core/installer/         Artifact download, checksum, install planning
      core/jvm/               NativeJvm bridge, RuntimeManager
      core/net/               HTTP, public IP, UPnP, loopback WebSocket
      core/plugins/           Plugin discovery, install, metadata, updates
      service/                ServerHostService (:server process)
      ui/                     Compose screens and view models
```

### Process model

Android 10+ blocks executing binaries from writable app data, so a desktop-style
`java -jar` launch is not possible. MineHost instead:

1. Extracts an Android ARM64 OpenJDK runtime into app-private storage.
2. Loads the packaged `libjvm<major>.so` with a small native launcher.
3. Creates the JVM in-process via JNI and invokes the server main class.
4. Hosts that JVM inside the `:server` process (`ServerHostService`).

HotSpot cannot be created twice in one process. Starting a different server, or
running an installer after a server, kills and recreates the `:server` process.
The UI reconnects automatically through a `Messenger` binding.

Server stdout/stderr are redirected through pipes so the service can stream the
console, detect joins/leaves, parse TPS, and forward stdin commands. The service
holds a partial wake lock and high-performance Wi-Fi lock while a server runs.

## Requirements

- Android 10 (API 29) or newer, ARM64 device.
- Roughly 1 GB of free storage for the app plus unpacked runtimes and worlds.
- Internet access for downloading server software and plugins.
- An ARM64 build of the app; x86/x86_64 emulators are not supported by the
  bundled runtimes.

## Building

The project targets compileSdk 35 and requires JDK 17.

```powershell
# From the repository root
.\gradlew.bat :app:assembleDebug
```

In this workspace the Gradle wrapper download is unreliable, so the verified
command uses the local Gradle 8.11.1 installation:

```powershell
& "C:\Users\Admin\ghost-tools\gradle-8.11.1\bin\gradle.bat" :app:assembleDebug --console=plain
```

The debug APK is written to:

```
app\build\outputs\apk\debug\app-debug.apk
```

`prepareRuntimes` runs automatically before the build and verifies the four
runtime archives. Build tools and NDK paths are read from `local.properties`.

## Runtimes and licensing

The bundled runtimes are Android/bionic builds of OpenJDK from
[AngelAuraMC/angelauramc-openjdk-build](https://github.com/AngelAuraMC/angelauramc-openjdk-build),
not desktop JDK distributions. OpenJDK is licensed under GPL v2 with the Classpath
Exception; the runtime archives and `libjvm*.so` files remain under their upstream
licenses and attribution. Server software JARs (Paper, Purpur, Fabric, Forge,
etc.) are downloaded from their respective projects and are not redistributed in
this repository.

Do not publish an APK containing the runtime binaries without complying with the
upstream licenses and providing the corresponding source or written offer as
required.

## Public access and networking

MineHost detects the public IPv4 address through public echo services and shows
the join address on the dashboard. Detection does not imply reachability:

- **Public IPv4 with port forwarding:** forward TCP `<server port>` on the router
  to the phone's LAN address. The optional UPnP button asks the router to create
  that mapping automatically.
- **Carrier-grade NAT (`100.64.0.0/10`):** the carrier shares one public address
  among many customers. Inbound forwarding cannot work. Use a tunnel such as
  playit.gg, Tailscale, or another mesh/VPN, or ask the carrier for a public IPv4
  add-on.
- **Private address:** the connection has no public address; use a tunnel or
  change networks.
- **UPnP disabled:** forward the port manually in the router's administration
  page.

The UI reports these states honestly instead of promising that the phone is
directly reachable.

## Known limitations

- Not yet runtime-tested on a physical ARM64 device in this workspace.
- Forge/NeoForge installers may spawn `java` subprocesses, which Android can
  block; those installation paths remain experimental.
- Spigot has no official versioned API. Availability is checked against the
  GetBukkit mirror rather than a first-party endpoint.
- UPnP cannot traverse carrier-grade NAT, and many routers do not expose IGD.
- Console and plugin commands require a running server; some server software
  reports TPS differently or not at all.
- The debug build is large (~200 MB) because it contains four compressed runtimes
  and their JVM libraries. Release shrinking reduces code size but not runtime
  assets.
- Runtime extraction progress depends on the packaged archive size; if a future
  asset is compressed by the packager, progress falls back to the final
  installation step.

## Usage notes

1. Open **Runtimes** and install the Java version required by the server software.
2. Create a server, choose software and a live version/build, then accept the
   Minecraft EULA.
3. Start the server and watch the dashboard or console.
4. Add plugins from Modrinth/Hangar or import a local JAR, then restart.
5. For internet play, check the public-access card and configure forwarding, UPnP,
   or a tunnel.

## Diagnostics

- Server logs are written under the server directory (`logs/latest.log` plus the
  MineHost console log).
- The app keeps a bounded in-memory console buffer and broadcasts state changes to
  connected UI clients.
- If the `:server` process dies unexpectedly, the service reports the exit code
  and the dashboard returns to a stopped/error state.
