<div align="center">

# CERBERUS

### PC gaming, unleashed on Android.

**Discover. Download. Install. Play.**

[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-red?style=for-the-badge)](GameNative/LICENSE)
![Platform](https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white)
![Architecture](https://img.shields.io/badge/Architecture-ARM64-202020?style=for-the-badge)
![Open Source](https://img.shields.io/badge/Open%20Source-100%25%20Free-red?style=for-the-badge)

**One launcher. Your library. Your device.**

[Features](#features) · [How it works](#how-it-works) · [Technology](#technology) · [Credits](#standing-on-the-shoulders-of-giants)

</div>

---

## Beyond the boundaries of PC gaming

What if your Android device could be more than a companion to your gaming PC?

**Cerberus is a free and open-source Android launcher designed to bring the complete Windows gaming workflow to your pocket.** From discovering your next game to downloading, installing and launching it, Cerberus brings the entire experience together in a single application.

No remote gaming PC required. No Cerberus account. No mandatory store login. No telemetry.

Games run locally on your device through a Windows compatibility runtime inherited from [GameNative](https://github.com/utkarshdalal/GameNative), combined with a new discovery, library, download and installation experience inspired by [Hydra](https://github.com/hydralauncher/hydra).

Cerberus is not another storefront. It is a gateway to your own PC game library on Android.

## Features

| | Capability |
| --- | --- |
| **Discover** | Explore a game catalogue and discover your next adventure. |
| **Collect** | Build and manage your personal game library in one place. |
| **Connect** | Import user-configured JSON download sources compatible with the Hydra source format. |
| **Download** | Download files directly to your device through the integrated BitTorrent engine. |
| **Install** | Prepare portable games, extract archives and process supported Inno Setup installers directly on Android. |
| **Play** | Launch Windows games locally using the integrated compatibility runtime. |
| **Customize** | Access container settings, graphics drivers, performance options and virtual controls. |
| **Own your experience** | No Cerberus account, mandatory store authentication or telemetry. |

## How it works

```mermaid
flowchart LR
    A[Discover] --> B[Download]
    B --> C[Install]
    C --> D[Play]
    style A fill:#291619,stroke:#ef4444,color:#ffffff
    style B fill:#291619,stroke:#ef4444,color:#ffffff
    style C fill:#291619,stroke:#ef4444,color:#ffffff
    style D fill:#291619,stroke:#ef4444,color:#ffffff
```

### 01 — Discover

Find games through the catalogue, explore available entries from your configured sources and organize your personal library.

### 02 — Download

An integrated BitTorrent engine handles downloads on the device. Sources are configured by the user and processed locally, without linking Hydra's backend services into Cerberus.

### 03 — Install

Installation should not require a desktop computer or manual file management for every game.

Cerberus prepares portable distributions and extracts supported archives. Supported Inno Setup installers, including those commonly used by GOG, can be extracted natively on ARM64 using innoextract instead of running the Windows setup program through Wine.

Not every installer can be handled through extraction alone; some require additional setup or dependencies.

### 04 — Play

Launch the installed Windows executable inside a local compatibility container. Wine, Proton, CPU translation and graphics compatibility technologies work together to bring PC software to Android.

Your device does the work. No game streaming is required.

## Technology

Cerberus combines established open-source technologies with an integrated Android gaming experience.

| Layer | Technology |
| --- | --- |
| Android application | Kotlin / Android |
| Download engine | jlibtorrent / libtorrent |
| Native installer extraction | innoextract / innoextract-android |
| Windows compatibility | Wine / Proton |
| CPU translation | Box64 / FEX |
| Graphics compatibility | DXVK / VKD3D / Mesa |
| Audio | PulseAudio |
| Runtime and containers | GameNative |
| Target architecture | ARM64 (`arm64-v8a`) |

## Built around freedom

Cerberus is free and open source. Its goal is to give users control over their gaming experience, not to create another closed ecosystem.

- No Cerberus account or mandatory store login.
- No telemetry.
- User-configured sources and a locally managed library.
- Freedom to study, modify and contribute to the project under its applicable licenses.

Cerberus does not distribute games or grant licenses to third-party content. Users are responsible for obtaining and using content they are authorized to access.

## Project status

Cerberus is under active development. Compatibility varies by game, installer, device, graphics driver and runtime configuration. Not every Windows game or installer will work, and successful installation does not guarantee successful execution.

The current target is the `modern` Android build flavor for ARM64 devices.

## Standing on the shoulders of giants

Cerberus would not exist without the extraordinary work of the open-source community.

| Project | Contribution |
| --- | --- |
| [**GameNative**](https://github.com/utkarshdalal/GameNative) | The foundation of Cerberus. Its Windows runtime, containers and native compatibility stack make this project possible. Created by Utkarsh Dalal and contributors. |
| [**Hydra**](https://github.com/hydralauncher/hydra) | The visual and functional inspiration for discovery, library management and downloads, as well as the source JSON format. Created by Los Broxas and contributors. Hydra code and services are not linked into Cerberus. |
| [**innoextract**](https://github.com/dscharrer/innoextract) | Native extraction of supported Inno Setup installers. Created by Daniel Scharrer. |
| [**innoextract-android**](https://github.com/alanwoolley/innoextract-android) | The Android port of innoextract used on device. Created by Alan Woolley. |
| [**jlibtorrent**](https://github.com/frostwire/frostwire-jlibtorrent) / [**libtorrent**](https://github.com/arvidn/libtorrent) | The BitTorrent download engine, by FrostWire and Arvid Norberg, respectively. |
| [**arc-unpacker**](https://github.com/JoeyKhd/arc-unpacker) | Installs FitGirl-style Inno+FreeArc repacks under Wine (script + post-install) without the interactive ISDone UI. MIT/Apache-2.0. |

Special thanks to the developers and contributors behind Wine, Proton, Box64, FEX, DXVK, VKD3D, Mesa and PulseAudio.

Cerberus is an independent evolutionary fork of GameNative. Steam, Epic, GOG and Amazon account integrations from the upstream application are not included in this fork.

## Contributing

Bug reports, compatibility findings, documentation improvements and code contributions are welcome. When reporting a compatibility issue, include your device, Android version, runtime configuration and relevant logs whenever possible.

## License

The Cerberus application source code is licensed under the **GNU General Public License v3.0**, inherited from GameNative. See [`GameNative/LICENSE`](GameNative/LICENSE).

Third-party components remain subject to their respective licenses and redistribution terms. The application license does not supersede those terms.

---

<div align="center">

### Three heads. One mission.

**Discover the game. Bring it to your device. Make it yours to play.**

*CERBERUS — PC gaming, unleashed.*

</div>
